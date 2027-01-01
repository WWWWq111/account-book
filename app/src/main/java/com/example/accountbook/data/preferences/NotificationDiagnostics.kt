package com.example.accountbook.data.preferences

import org.json.JSONArray
import org.json.JSONObject

/**
 * 通知诊断的「结论」（2026-10-06 批次 24 追加，本机诊断用）。
 *
 * 只用于把「为什么没有生成待确认账单」变成可观察的事实；不参与任何金额口径。
 */
object NotificationDropReason {
    const val SWITCH_OFF = "SWITCH_OFF"
    const val ONGOING = "ONGOING"
    const val GROUP_SUMMARY = "GROUP_SUMMARY"
    const val PARSE_FAILED = "PARSE_FAILED"
    const val PARSED = "PARSED"

    // 排除清单（2026-10-17 批次 29 / R1）：同来源 + 同归一化模板，用户已把它标记为「不是账单」。
    const val EXCLUDED = "EXCLUDED"
    const val DEDUPED = "DEDUPED"

    // 监听服务自身的连接事件（2026-10-06 追加）：用来回答「服务到底有没有被系统接上」。
    // 若诊断里连 LISTENER_CONNECTED 都没有，就说明系统根本没把回调交给本 App。
    const val LISTENER_CONNECTED = "LISTENER_CONNECTED"
    const val LISTENER_DISCONNECTED = "LISTENER_DISCONNECTED"

    // 诊断自检与补救（2026-10-06 追加）：
    // APP_STARTED 证明「诊断读写的管线本身可用」；REBIND_REQUESTED 记录一次主动请求系统重绑。
    const val APP_STARTED = "APP_STARTED"
    const val REBIND_REQUESTED = "REBIND_REQUESTED"
    /** 用户手动读取「当前通知栏」的一次操作（2026-10-06 追加）；只记条数与包名，不记内容 */
    const val SHADE_SCANNED = "SHADE_SCANNED"

    // 待确认账单的自动清理（2026-10-06 批次 25）：保留期 7 天 / 上限 50 条（溢出丢最旧）。
    // **不许静默丢弃**——每次清理都要留一条可读记录，并在确认弹窗里显式告知用户。
    const val PENDING_EXPIRED = "PENDING_EXPIRED"
    const val PENDING_OVERFLOW = "PENDING_OVERFLOW"

    // 跨来源同笔合并（2026-10-10 批次 28 / R1）：两条通知被判为同一笔付款，后到的一条挂成既有草稿的子行。
    // 同样是**不许静默**：合并要留一条可读记录。
    const val PENDING_DUPLICATE_MERGED = "PENDING_DUPLICATE_MERGED"

    // 来源准入（2026-10-10 批次 28 / R3）：来源还没被识别，只登记观察、不建草稿。
    const val SOURCE_UNTRUSTED = "SOURCE_UNTRUSTED"

    /** 展示文案（纯函数，UI 与单测共用） */
    fun label(reason: String): String = when (reason) {
        SWITCH_OFF -> "开关关闭，已丢弃"
        ONGOING -> "常驻通知，已丢弃"
        GROUP_SUMMARY -> "群汇总，已丢弃"
        PARSE_FAILED -> "解析不出金额 / 不像账单，已丢弃"
        PARSED -> "已加入待确认"
        EXCLUDED -> "命中排除清单，已丢弃"
        DEDUPED -> "重复通知，已忽略"
        LISTENER_CONNECTED -> "监听服务已连接"
        LISTENER_DISCONNECTED -> "监听服务已断开（被系统解绑）"
        APP_STARTED -> "App 已启动（诊断管线自检）"
        REBIND_REQUESTED -> "已请求系统重新连接监听服务"
        SHADE_SCANNED -> "手动读取了当前通知栏"
        PENDING_EXPIRED -> "自动清理：草稿超过保留期"
        PENDING_OVERFLOW -> "自动清理：草稿超过条数上限（丢最旧）"
        PENDING_DUPLICATE_MERGED -> "同一笔付款的另一来源通知，已并入既有草稿"
        SOURCE_UNTRUSTED -> "来源尚未识别，只登记观察（连续识别到账单通知后自动纳入）"
        else -> reason
    }
}

/**
 * 一条诊断记录：**只存本机、不进备份、不上传**。
 *
 * 原文（[title] / [text]）只在「来源在白名单内」时记录；不在白名单的来源只登记包名与次数
 * （见 [UnknownBillSource]），避免把私信 / 群消息原文留在设备里。
 */
data class NotificationDiagnosticEntry(
    val occurredAt: Long,
    val packageName: String,
    val label: String,
    val reason: String,
    val title: String? = null,
    val text: String? = null,
    val amountFen: Long? = null,
    val type: String? = null
)

/** 「发过像账单的通知、但不在白名单」的来源包（只记包名 + 次数 + 最后时间，不记内容） */
data class UnknownBillSource(
    val packageName: String,
    val count: Int,
    val lastSeen: Long
)

data class NotificationDiagnostics(
    val recent: List<NotificationDiagnosticEntry> = emptyList(),
    val unknownSources: List<UnknownBillSource> = emptyList()
)

/**
 * 诊断数据的编解码与裁剪（纯逻辑，供 JVM 单测）。
 *
 * 存储放在 DataStore（不是 Room）：安卓自动备份只放行 `account_book.db`（见 res/xml/backup_rules.xml），
 * DataStore 不在白名单里，因此诊断原文不会被系统云备份带走。损坏 / 脏数据一律回落空值，绝不让
 * 一条坏记录把设置页打崩。
 */
object NotificationDiagnosticsCodec {

    /** 最近记录上限（防止无限增长） */
    const val MAX_RECENT = 20

    /** 未在白名单的来源包上限 */
    const val MAX_UNKNOWN = 30

    fun parse(raw: String?): NotificationDiagnostics {
        if (raw.isNullOrBlank()) return NotificationDiagnostics()
        return runCatching {
            val root = JSONObject(raw)
            val recent = root.optJSONArray("recent")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    val item = array.optJSONObject(index) ?: return@mapNotNull null
                    NotificationDiagnosticEntry(
                        occurredAt = item.optLong("occurredAt", 0L),
                        packageName = item.optString("packageName", ""),
                        label = item.optString("label", ""),
                        reason = item.optString("reason", ""),
                        title = item.optString("title", "").ifBlank { null },
                        text = item.optString("text", "").ifBlank { null },
                        amountFen = if (item.has("amountFen")) item.optLong("amountFen") else null,
                        type = item.optString("type", "").ifBlank { null }
                    )
                }
            }.orEmpty()
            val unknown = root.optJSONArray("unknown")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    val item = array.optJSONObject(index) ?: return@mapNotNull null
                    UnknownBillSource(
                        packageName = item.optString("packageName", ""),
                        count = item.optInt("count", 0),
                        lastSeen = item.optLong("lastSeen", 0L)
                    )
                }
            }.orEmpty()
            NotificationDiagnostics(
                // 2026-10-06 sweep（Critical）：这里原来只保留 packageName 非空的记录，而**全部自检记录
                // （App 启动 / 重绑结果 / 监听服务已连接）都是以 packageName = "" 写入的**——
                // 于是「有没有 LISTENER_CONNECTED」这条最关键的证据永远看不到，且下一次 append 会把它抹掉。
                // 现在只挡真正空白的记录（reason / label / packageName 全空），自检记录一律保留。
                recent = recent
                    .filter { it.packageName.isNotEmpty() || it.label.isNotEmpty() || it.reason.isNotEmpty() }
                    .take(MAX_RECENT),
                unknownSources = unknown.filter { it.packageName.isNotEmpty() }
                    .sortedByDescending { it.lastSeen }
                    .take(MAX_UNKNOWN)
            )
        }.getOrElse { NotificationDiagnostics() }
    }

    fun encode(value: NotificationDiagnostics): String {
        val recentArray = JSONArray()
        value.recent.forEach { entry ->
            recentArray.put(
                JSONObject().apply {
                    put("occurredAt", entry.occurredAt)
                    put("packageName", entry.packageName)
                    put("label", entry.label)
                    put("reason", entry.reason)
                    put("title", entry.title ?: "")
                    put("text", entry.text ?: "")
                    entry.amountFen?.let { put("amountFen", it) }
                    put("type", entry.type ?: "")
                }
            )
        }
        val unknownArray = JSONArray()
        value.unknownSources.forEach { source ->
            unknownArray.put(
                JSONObject().apply {
                    put("packageName", source.packageName)
                    put("count", source.count)
                    put("lastSeen", source.lastSeen)
                }
            )
        }
        return JSONObject().apply {
            put("recent", recentArray)
            put("unknown", unknownArray)
        }.toString()
    }

    /** 追加一条最近记录（新的在最前，超出上限丢最旧） */
    fun withEntry(
        value: NotificationDiagnostics,
        entry: NotificationDiagnosticEntry
    ): NotificationDiagnostics = value.copy(recent = (listOf(entry) + value.recent).take(MAX_RECENT))

    /** 登记 / 累加一个「发过账单通知但不在白名单」的来源包 */
    fun withUnknownSource(
        value: NotificationDiagnostics,
        packageName: String,
        nowMillis: Long
    ): NotificationDiagnostics {
        val existing = value.unknownSources.firstOrNull { it.packageName == packageName }
        val updated = if (existing == null) {
            value.unknownSources + UnknownBillSource(packageName = packageName, count = 1, lastSeen = nowMillis)
        } else {
            value.unknownSources.map { source ->
                if (source.packageName == packageName) {
                    source.copy(count = source.count + 1, lastSeen = nowMillis)
                } else {
                    source
                }
            }
        }
        return value.copy(
            unknownSources = updated.sortedByDescending { it.lastSeen }.take(MAX_UNKNOWN)
        )
    }
}
