package com.example.accountbook.domain.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条「排除特征」（2026-10-17 批次 29 / R1）。
 *
 * 语义：**同一来源 + 同一归一化模板**的通知不再被识别成账单。特征刻意**不保存整条通知原文**——
 * [sampleText] 只是给用户认领这条规则的截断证据（≤ [NotificationExclusion.SAMPLE_MAX_CHARS] 字），
 * 与根 AGENTS「通知原文与解析结果只存本机」的口径一致。
 *
 * @param sourcePackage 来源包名（特征的一部分；**单独按包名排除会把该来源的真实账单一起干掉**，故必须与模板同时命中）
 * @param template 归一化模板（数字一律替换为 # 后压缩空白），由 [NotificationExclusion.normalizeTemplate] 生成
 * @param sampleText 截断后的证据片段，仅用于管理弹窗里让用户认出这条规则
 * @param enabled 是否启用；关闭的规则不参与过滤，但保留在清单里（不删数据）
 * @param createdAtMillis 创建时间（管理弹窗排序用）
 * @param origin 规则来源：[NotificationExclusion.ORIGIN_MANUAL]（用户手动排除）或
 *   [NotificationExclusion.ORIGIN_LEARNED]（学习产出）。旧数据缺字段按手动处理，零迁移成本。
 * @param learnedAtMillis 学习产出的时间（手动规则为 0）；界面用来说明「什么时候学到的」
 */
data class NotificationExclusionRule(
    val id: Long,
    val sourcePackage: String,
    val template: String,
    val sampleText: String,
    val enabled: Boolean = true,
    val createdAtMillis: Long,
    val origin: String = NotificationExclusion.ORIGIN_MANUAL,
    val learnedAtMillis: Long = 0L
)

/**
 * 排除清单的存储与归一化（2026-10-17 批次 29 / R1）：**纯逻辑**，无 Android 依赖。
 *
 * 存储（2026-12-06 重构）：**独立 Room 库 `exclusion_rules.db`**
 * （[com.example.accountbook.data.repository.ExclusionRuleRepository]）。
 * 为什么不再用 DataStore：监听服务**每条通知**都要判定，DataStore 要整段 JSON 解码，且任何一次写入都会
 * 重写整个偏好文件、唤醒全应用 preferences 流；规则一旦上千条，通知链路就会明显变慢。
 * 为什么不并进主库：主库在 Android 自动备份白名单里（`backup_rules.xml` 只含 `account_book.db`），
 * 而规则由通知内容推导（含 ≤40 字证据）；并进去会让这些文本随云备份 / 设备迁移离开本机，
 * 扩大既有的 D9 隐私偏差。独立库与 DataStore 时代的边界一致。
 * 本文件只保留**纯逻辑**：归一化、以及旧 DataStore JSON 的编解码（仅供一次性搬运）。
 *
 * **刻意不记录命中次数 / 最近命中时间**：那需要在每条被排除的通知上写一次 DataStore，正是上面要避免的模式。
 */
object NotificationExclusion {

    /**
     * 旧 DataStore JSON 一次性搬运时的防御上限（2026-12-06 重构）。
     *
     * **不是用户上限**：搬进独立 Room 库后规则条数不再设限——监听服务每条通知只查本包名的行，
     * 成本与总条数无关。这里只用来兜住异常大的脏文件，避免启动时被一份损坏 JSON 拖死。
     */
    const val LEGACY_IMPORT_LIMIT = 20_000

    /** 证据片段最大长度（字符） */
    const val SAMPLE_MAX_CHARS = 40

    /** 归一化模板最大长度（字符） */
    const val TEMPLATE_MAX_CHARS = 120

    /** DataStore 缺 key 时的初值 */
    const val DEFAULT_RULES_JSON = "[]"

    /** 规则来源：用户手动排除（在「待确认账单」点排除 / 手动勾选保存） */
    const val ORIGIN_MANUAL = "MANUAL"

    /** 规则来源：学习产出（手动点「学习」或每天自动补跑） */
    const val ORIGIN_LEARNED = "LEARNED"

    /**
     * 归一化模板（**纯函数**）：把连续数字（含全角）替换为单个 `#`、压缩空白并限长。
     *
     * 只做「数字无关化」这一件事：营销文案与真实动账的差异在**用词**上（「立减 / 优惠 / 活动」 vs
     * 「消费 / 支出 / 入账」），归一化后仍是不同模板 —— 这正是我们想要的（宁可少排除，不可误排）。
     */
    fun normalizeTemplate(raw: String): String =
        raw.replace(Regex("[0-9０-９]+"), "#")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(TEMPLATE_MAX_CHARS)

    /** 生成一条规则（证据片段截断；模板为空则返回 null —— 空模板会命中一切，绝不允许入库） */
    fun makeRule(
        id: Long,
        sourcePackage: String,
        rawText: String,
        nowMillis: Long
    ): NotificationExclusionRule? {
        val template = normalizeTemplate(rawText)
        if (template.isEmpty()) return null
        return NotificationExclusionRule(
            id = id,
            sourcePackage = sourcePackage,
            template = template,
            sampleText = rawText.trim().take(SAMPLE_MAX_CHARS),
            enabled = true,
            createdAtMillis = nowMillis,
            origin = ORIGIN_MANUAL
        )
    }

    /** 序列化为 DataStore 里的 JSON 数组（按创建时间正序） */
    fun encodeRules(rules: List<NotificationExclusionRule>): String {
        val array = JSONArray()
        rules.sortedBy { it.id }.forEach { rule ->
            array.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("sourcePackage", rule.sourcePackage)
                    put("template", rule.template)
                    put("sampleText", rule.sampleText)
                    put("enabled", rule.enabled)
                    put("createdAt", rule.createdAtMillis)
                    put("origin", rule.origin)
                    put("learnedAt", rule.learnedAtMillis)
                }
            )
        }
        return array.toString()
    }

    /**
     * 解析存储里的规则列表（**纯函数**）：逐条容错——缺字段 / 类型不对 / 模板为空的行直接丢弃
     * （脏数据不该让整份清单解析失败），条数按 [LEGACY_IMPORT_LIMIT] 收敛（只用于旧数据搬运，不是用户上限）。
     */
    fun decodeRules(raw: String?): List<NotificationExclusionRule> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val sourcePackage = item.optString("sourcePackage").trim()
            val template = item.optString("template").trim()
            if (sourcePackage.isEmpty() || template.isEmpty()) return@mapNotNull null
            // 2026-10-17 批次 32 修：缺 id / id<=0 的行直接丢弃。原先是 optLong("id", 0L)，
            // 所有缺 id 的脏行都变成 0，被下面的 distinctBy 合并成一条（静默吞行）。
            val ruleId = item.optLong("id", -1L)
            if (ruleId <= 0L) return@mapNotNull null
            NotificationExclusionRule(
                id = ruleId,
                sourcePackage = sourcePackage,
                template = template,
                sampleText = item.optString("sampleText"),
                enabled = item.optBoolean("enabled", true),
                createdAtMillis = item.optLong("createdAt", 0L),
                origin = item.optString("origin").takeIf { it == ORIGIN_LEARNED } ?: ORIGIN_MANUAL,
                learnedAtMillis = item.optLong("learnedAt", 0L)
            )
        }.distinctBy { it.id }.take(LEGACY_IMPORT_LIMIT)
    }
}
