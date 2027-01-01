package com.example.accountbook.data.repository

import androidx.room.withTransaction
import com.example.accountbook.data.local.ExclusionRuleDao
import com.example.accountbook.data.local.ExclusionRuleDatabase
import com.example.accountbook.data.local.entities.ExclusionRuleEntity
import com.example.accountbook.domain.model.NotificationExclusion
import com.example.accountbook.domain.model.NotificationExclusionRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 排除清单的存储与一次性搬运（2026-12-06 重构）。
 *
 * 存储 = 独立 Room 库（[ExclusionRuleDatabase]），**不设条数上限**：
 * - 读：监听服务每条通知只查本包名且启用的行（索引查询），成本与总条数无关；
 * - 写：学习 / 手动排除 / 勾选只更新真正变化的行，不再重写整个偏好文件。
 *
 * 为什么不留在 DataStore：每条通知解码整段 JSON，且任何一次写入都会重写偏好文件并唤醒全应用
 * preferences 流；规则一旦上千条，通知链路就会明显变慢。
 * 为什么不并进主库：主库在 Android 自动备份白名单里，规则含通知推导出的证据片段，必须留在本机
 * （理由写在 [ExclusionRuleDatabase] 的 KDoc）。
 */
class ExclusionRuleRepository(
    private val database: ExclusionRuleDatabase,
    private val dao: ExclusionRuleDao = database.exclusionRuleDao()
) {

    /**
     * 写路径串行化（2026-12-06 审查 high）：[applyDiff] 是「读全量 → 算 diff → 写」，可被
     * AppRoot 自动学习、待确认弹窗、设置弹窗同时调用；不串行时两个调用会基于同一份旧快照各算一遍，
     * 后写的 insert 撞唯一索引被 IGNORE 掉，数据库与调用方手里的 desired 清单分叉。
     */
    private val writeMutex = Mutex()

    fun observeAll(): Flow<List<NotificationExclusionRule>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun getAll(): List<NotificationExclusionRule> = dao.getAll().map { it.toDomain() }

    /** 监听服务专用：只取本包名且启用的行 */
    suspend fun getEnabledByPackage(sourcePackage: String): List<NotificationExclusionRule> =
        dao.getEnabledByPackage(sourcePackage).map { it.toDomain() }

    suspend fun count(): Int = dao.count()

    /**
     * 用一份「完整清单」对齐数据库（学习 / 手动排除 / 勾选都走这里）。
     *
     * - 新增：交给 SQLite 生成 id（`AUTOINCREMENT`），不沿用调用方临时算出的 id；
     * - 已有：按 `(包名, 模板)` 对齐，只更新会变的字段（勾选 / 证据 / 来源 / 学习时间）；
     * - 清单里没有的行：删除（调用方传的必须是**完整清单**）。
     */
    suspend fun applyDiff(desired: List<NotificationExclusionRule>) = writeMutex.withLock {
        database.withTransaction {
            val current = dao.getAll()
            val currentByKey = current.associateBy { it.sourcePackage to it.template }
            val desiredKeys = desired.mapTo(HashSet(desired.size)) { it.sourcePackage to it.template }
            val staleIds = current
                .filter { (it.sourcePackage to it.template) !in desiredKeys }
                .map { it.id }
            if (staleIds.isNotEmpty()) dao.deleteByIds(staleIds)

            val updates = ArrayList<ExclusionRuleEntity>()
            val inserts = ArrayList<ExclusionRuleEntity>()
            desired.forEach { rule ->
                val existing = currentByKey[rule.sourcePackage to rule.template]
                if (existing == null) {
                    inserts += rule.toEntity(id = 0L)
                } else if (existing.enabled != rule.enabled ||
                    existing.sampleText != rule.sampleText ||
                    existing.origin != rule.origin ||
                    existing.learnedAtMillis != rule.learnedAtMillis
                ) {
                    updates += rule.toEntity(id = existing.id, createdAtMillis = existing.createdAtMillis)
                }
            }
            updates.forEach { dao.update(it) }
            if (inserts.isNotEmpty()) dao.insertAll(inserts)
        }
    }

    /**
     * 把旧 DataStore JSON（批次 29 时代）一次性搬进独立库。
     *
     * 幂等：库里已有行、或旧数据为空 / 解析不出规则时返回 false（不重复搬）。
     * 返回 true 后调用方才能删旧 key——**搬成功才删**，失败下次启动再试（与通知诊断的搬运同一口径）。
     */
    suspend fun importLegacy(raw: String?): Boolean = writeMutex.withLock {
        if (dao.count() > 0) return@withLock false
        val rules = NotificationExclusion.decodeRules(raw)
            // 唯一索引 (包名, 模板)：旧数据若已有重复对，只留先出现的一条（语义完全相同）。
            .distinctBy { it.sourcePackage to it.template }
        if (rules.isEmpty()) return@withLock false
        val ids = dao.insertAll(rules.map { it.toEntity(id = it.id) })
        // insertAll 走 IGNORE：任一行被唯一索引 / 主键拒掉都会返回 -1（2026-12-06 审查 medium）。
        // 这时不能告诉调用方「搬成功」——否则旧 key 被删，被拒的那条就永久丢了。
        if (ids.any { it <= 0L }) return@withLock false
        true
    }
}

private fun ExclusionRuleEntity.toDomain(): NotificationExclusionRule = NotificationExclusionRule(
    id = id,
    sourcePackage = sourcePackage,
    template = template,
    sampleText = sampleText,
    enabled = enabled,
    createdAtMillis = createdAtMillis,
    origin = origin,
    learnedAtMillis = learnedAtMillis
)

private fun NotificationExclusionRule.toEntity(
    id: Long,
    createdAtMillis: Long = this.createdAtMillis
): ExclusionRuleEntity = ExclusionRuleEntity(
    id = id,
    sourcePackage = sourcePackage,
    template = template,
    sampleText = sampleText,
    enabled = enabled,
    createdAtMillis = createdAtMillis,
    origin = origin,
    learnedAtMillis = learnedAtMillis
)
