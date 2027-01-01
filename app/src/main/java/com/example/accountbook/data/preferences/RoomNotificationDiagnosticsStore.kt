package com.example.accountbook.data.preferences

import com.example.accountbook.data.local.NotificationDiagnosticDao
import com.example.accountbook.data.local.entities.NotificationDiagnosticEntity
import com.example.accountbook.data.local.entities.NotificationUnknownSourceEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant

/**
 * Room 实现（2026-10-09 批次 27 / 用户拍板方案乙）。
 *
 * 为什么换掉 DataStore 实现：原先每次追加都要 `parse → 改 → encode` **整段 JSON**，而且诊断与用户偏好
 * **共用同一个 DataStore 文件** —— 通知密集时（每条通知一次写入）会重写偏好文件并触发**全应用
 * preferences 流**（首页 / 账单 / 统计 / 记录页重算）。现在按行增删：一次写入只影响一行。
 *
 * 上限语义与旧版一致（最近 [NotificationDiagnosticDao.LIMIT_RECENT] 条 / 未知来源
 * [NotificationDiagnosticDao.LIMIT_UNKNOWN] 个），由 SQL 的 LIMIT 与裁剪语句承担。
 */
class RoomNotificationDiagnosticsStore(
    private val dao: NotificationDiagnosticDao
) : NotificationDiagnosticsStore {

    override fun observe(): Flow<NotificationDiagnostics> = combine(
        dao.observeRecent(NotificationDiagnosticDao.LIMIT_RECENT),
        dao.observeUnknownSources(NotificationDiagnosticDao.LIMIT_UNKNOWN)
    ) { recent, unknown ->
        NotificationDiagnostics(
            recent = recent.map { it.toDomain() },
            unknownSources = unknown.map { it.toDomain() }
        )
    }

    override suspend fun append(entry: NotificationDiagnosticEntry) {
        dao.insert(entry.toEntity())
        dao.trimRecent(NotificationDiagnosticDao.LIMIT_RECENT)
    }

    override suspend fun recordUnknownSource(
        packageName: String,
        nowMillis: Long,
        parsed: Boolean,
        strongSignal: Boolean
    ) {
        // 累加交给单条 SQL（2026-10-10 发布前 sweep / W2）：旧写法在 Kotlin 里读-改-写，
        // 通知密集时同一包名的并发会丢掉一次计数。
        dao.recordUnknownSource(
            packageName = packageName,
            lastSeen = nowMillis,
            parsedInc = if (parsed) 1 else 0,
            signal = if (strongSignal) 1 else 0
        )
        dao.trimUnknownSources(NotificationDiagnosticDao.LIMIT_UNKNOWN)
    }

    override suspend fun unknownSource(packageName: String): UnknownSourceStat? =
        dao.getUnknownSource(packageName)?.toStat()

    override suspend fun unknownSources(limit: Int): List<UnknownSourceStat> =
        dao.getUnknownSources(limit).map { it.toStat() }

    override suspend fun clear() {
        dao.clearRecent()
        dao.clearUnknownSources()
    }

    /**
     * 一次性把旧 DataStore 里的诊断 JSON 搬进 Room（**不许静默丢弃**：搬不动就不动旧 key）。
     *
     * 只在 Room 两张表都为空时执行（幂等：升级后第一次启动搬一次）；搬运量本身有界（旧格式最多
     * 20 条最近记录 + 30 个来源）。返回是否真的搬了东西，供调用方决定是否清理旧 key。
     */
    suspend fun importLegacy(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        if (dao.getRecent(NotificationDiagnosticDao.LIMIT_RECENT).isNotEmpty()) return false
        if (dao.getUnknownSources(NotificationDiagnosticDao.LIMIT_UNKNOWN).isNotEmpty()) return false
        val legacy = NotificationDiagnosticsCodec.parse(raw)
        if (legacy.recent.isEmpty() && legacy.unknownSources.isEmpty()) return false
        legacy.recent.forEach { dao.insert(it.toEntity()) }
        legacy.unknownSources.forEach { source ->
            dao.upsertUnknownSource(
                NotificationUnknownSourceEntity(
                    packageName = source.packageName,
                    count = source.count,
                    lastSeen = Instant.ofEpochMilli(source.lastSeen)
                )
            )
        }
        dao.trimRecent(NotificationDiagnosticDao.LIMIT_RECENT)
        dao.trimUnknownSources(NotificationDiagnosticDao.LIMIT_UNKNOWN)
        return true
    }
}

internal fun NotificationDiagnosticEntity.toDomain(): NotificationDiagnosticEntry = NotificationDiagnosticEntry(
    occurredAt = occurredAt.toEpochMilli(),
    packageName = packageName,
    label = label,
    reason = reason,
    title = title,
    text = text,
    amountFen = amountFen,
    type = type
)

internal fun NotificationDiagnosticEntry.toEntity(): NotificationDiagnosticEntity = NotificationDiagnosticEntity(
    occurredAt = Instant.ofEpochMilli(occurredAt),
    packageName = packageName,
    label = label,
    reason = reason,
    title = title,
    text = text,
    amountFen = amountFen,
    type = type
)

internal fun NotificationUnknownSourceEntity.toStat(): UnknownSourceStat = UnknownSourceStat(
    packageName = packageName,
    count = count,
    parsedCount = parsedCount,
    strongSignal = strongSignal != 0,
    lastSeenMillis = lastSeen.toEpochMilli()
)

internal fun NotificationUnknownSourceEntity.toDomain(): UnknownBillSource = UnknownBillSource(
    packageName = packageName,
    count = count,
    lastSeen = lastSeen.toEpochMilli()
)
