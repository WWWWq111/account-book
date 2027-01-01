package com.example.accountbook.domain.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 首页汇总卡上的**预设**金额统计项（2026-10-17 批次 29 / R4 轻档；批次 30 补每个项的**计算规则**）。
 *
 * [rule] 是这项金额到底怎么算出来的（用户要求「数据透明化」）：设置页勾选项旁边的叹号、
 * 首页该统计项详情弹窗标题旁的叹号都用它，**单一来源**，避免两处口径写歪。
 *
 * 2026-10-17 批次 32 备注：中文文案（含 `**重点**` 标记）放在 `domain/model`，是因为
 * 它同时被设置页与首页消费，放 ui 任一侧都会逼另一侧反向依赖；代价是文案改动要与
 * `InfoHint.highlightHintLine` 的标记语法保持同步。
 *
 * 2026-11-27 批次 37 / B7：**只剩这 5 个预设**，自由编辑器（自定义项）整体退役；
 * 老配置里的自定义项在 [HomeSummaryConfig.parse] 里映射到最接近的预设并一次性提示。
 */
enum class HomeSummaryStat(val defaultLabel: String, val rule: List<String>) {
    MONTH_EXPENSE(
        defaultLabel = "本月支出",
        rule = listOf(
            "本月 1 日 00:00 至现在的**全部支出账单**金额合计",
            "不含收入与转账；含信用账户的支出（记支出即累加待还）",
            "与统计页「总支出」同一口径"
        )
    ),
    TODAY_EXPENSE(
        defaultLabel = "今日支出",
        rule = listOf(
            "今天 00:00 至现在的**全部支出账单**金额合计",
            "与「本月支出」同一口径，只把时间窗换成今天"
        )
    ),
    MONTH_BALANCE(
        defaultLabel = "本月结余",
        rule = listOf(
            "本月收入合计 − 本月支出合计",
            "为负时卡片改显示「本月超支」并标红，数值取绝对值的负数形式"
        )
    ),
    MONTH_INCOME(
        defaultLabel = "本月收入",
        rule = listOf(
            "本月 1 日 00:00 至现在的**全部收入账单**金额合计",
            "不含转账（转账只调余额，不计收支）"
        )
    ),
    CREDIT_DUE(
        defaultLabel = "待还合计（全部欠款）",
        rule = listOf(
            "全部**已激活信用账户**的剩余待还之和",
            "单账户待还下限为 0（已还清显示 0，不会出现负数抵消别的账户）",
            "未激活的信用账户不计入"
        )
    );

    companion object {
        /** 按持久化 id 查统计项；不认识（旧版本删掉的项 / 手改 DataStore）返回 null */
        fun fromId(id: String): HomeSummaryStat? = entries.firstOrNull { it.name == id }
    }
}

/**
 * 首页汇总卡上的一条金额统计（2026-10-17 批次 29；2026-11-27 批次 37 / B7 起只有预设项）。
 *
 * [stat] 决定口径；[label] 可被用户改名（缺省 = [HomeSummaryStat.defaultLabel]）。
 * [id] 恒等于 [stat].name —— 持久化、去重、排序 key 全用它，改名不影响。
 */
data class HomeSummaryItem(
    val stat: HomeSummaryStat,
    val label: String = stat.defaultLabel
) {
    val id: String get() = stat.name

    /** 这项金额的计算规则（详情与设置里的叹号都用它） */
    fun ruleLines(): List<String> = stat.rule
}

/** 勾选/取消预设项的结果；错误非空时调用方必须就地提示（不许静默丢弃）。 */
data class HomeSummaryToggleResult(
    val items: List<HomeSummaryItem>,
    val error: String? = null
)

/**
 * [HomeSummaryConfig.parse] 的结果：解析后的配置 + 是否发生过「旧自定义项 → 预设」迁移。
 *
 * 迁移必须让用户知道（硬规则④：不许静默丢弃），所以由读取方把 [migratedFromCustom] 落到
 * `UserPreferences.homeSummaryMigrationPending`，设置页跳一次提示后置位标记。
 */
data class HomeSummaryParseResult(
    val items: List<HomeSummaryItem>,
    val migratedFromCustom: Boolean,
    /**
     * 迁移时映射到**同一个预设**因而被合并掉的旧自定义项条数（去重数量）。
     *
     * 汇总卡里同一预设只能出现一次，两条旧项映射到同一预设时必然合并掉一条；提示文案必须把
     * 这个条数说出来，否则用户少看一项却被告知「已映射到最接近的一项」（硬规则④：不许静默丢弃）。
     */
    val mergedCount: Int = 0
)

/**
 * 首页「金额统计」配置（2026-10-17 批次 29 / R4；2026-11-27 批次 37 / B7 收缩为预设项）。
 *
 * **总数上限 [MAX_ITEMS] = 预设项总数（5）**：用户只能在 5 个预设里选、排序、改名、删除，
 * 不能再自由新增。汇总卡内部是 2 列栅格，宽度与数量无关（行数随数量增加，用户明确接受）。
 *
 * 存储：DataStore 偏好（`home_summary_stats`），**不进备份、不进 Android 自动备份**。
 */
object HomeSummaryConfig {

    /** 上限 = 预设项总数（5）。用户路径上的超限**拒绝并就地提示**，不静默截断。 */
    const val MAX_ITEMS = 5

    /** 展示名最大长度 */
    const val MAX_LABEL_CHARS = 12

    /** 默认项 = 现状 4 项、顺序与改前逐项一致（老用户升级后行为不变） */
    val DEFAULT_ITEMS: List<HomeSummaryItem> = listOf(
        HomeSummaryItem(HomeSummaryStat.MONTH_EXPENSE),
        HomeSummaryItem(HomeSummaryStat.TODAY_EXPENSE),
        HomeSummaryItem(HomeSummaryStat.MONTH_BALANCE),
        HomeSummaryItem(HomeSummaryStat.CREDIT_DUE)
    )

    /** DataStore 缺 key 时的初值 */
    val DEFAULT_JSON: String = encodeItems(DEFAULT_ITEMS)

    /**
     * 收敛（**纯函数**）：按预设去重 + 裁掉超长名 + 上限收敛；结果为空时**复位默认**
     * （汇总卡不能空着）。
     */
    fun normalize(items: List<HomeSummaryItem>): List<HomeSummaryItem> =
        items.distinctBy { it.stat }
            .map { item -> item.copy(label = sanitizeLabel(item.label, item.stat.defaultLabel)) }
            // 兜底收敛：正常用户路径（勾选）在 [toggle] 里已经**拒绝**超限并给出文案；
            // 走不到这里，只有手改 DataStore 或旧脏数据才会被截到上限。
            .take(MAX_ITEMS)

    private fun sanitizeLabel(label: String, fallback: String): String {
        val trimmed = label.trim()
        return when {
            trimmed.isEmpty() -> fallback
            trimmed.length > MAX_LABEL_CHARS -> fallback
            else -> trimmed
        }
    }

    /** 序列化为 DataStore 里的 JSON 数组（顺序 = 卡片上的显示顺序） */
    fun encodeItems(items: List<HomeSummaryItem>): String {
        val array = JSONArray()
        normalize(items).forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.stat.name)
                    put("label", item.label)
                }
            )
        }
        return array.toString()
    }

    /**
     * 解析（**纯函数**）：逐条容错，未知项一律丢弃；空结果复位默认。
     *
     * 旧版本（批次 30–36）的自定义项带 `custom` 子对象：这里按 [migrateLegacyCustom]
     * 映射到最接近的预设，并置 [HomeSummaryParseResult.migratedFromCustom]（由设置页提示一次）。
     */
    fun parse(raw: String?): HomeSummaryParseResult {
        if (raw.isNullOrBlank()) return HomeSummaryParseResult(DEFAULT_ITEMS, false)
        val array = runCatching { JSONArray(raw) }.getOrNull()
            ?: return HomeSummaryParseResult(DEFAULT_ITEMS, false)
        var migrated = false
        val parsed = (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val label = item.optString("label")
            val legacyCustom = item.optJSONObject("custom")
            val stat = if (legacyCustom != null) {
                migrated = true
                migrateLegacyCustom(
                    metric = legacyCustom.optString("metric"),
                    period = legacyCustom.optString("period")
                )
            } else {
                HomeSummaryStat.fromId(item.optString("id")) ?: return@mapNotNull null
            }
            // 旧自定义项一律换成预设自带的名称：旧名（如「上月支出」）描述的是另一个时间窗，
            // 直接留着会和映射后的口径打架（硬规则③：同一笔钱不许一处一个口径）。
            HomeSummaryItem(
                stat = stat,
                label = if (legacyCustom != null) stat.defaultLabel else label.ifBlank { stat.defaultLabel }
            )
        }
        val unique = parsed.distinctBy { it.stat }
        val items = normalize(parsed).ifEmpty { DEFAULT_ITEMS }
        return HomeSummaryParseResult(
            items = items,
            migratedFromCustom = migrated && parsed.isNotEmpty(),
            mergedCount = (parsed.size - unique.size).coerceAtLeast(0)
        )
    }

    /** 只要解析结果（不需要迁移标记时的便捷入口） */
    fun parseItems(raw: String?): List<HomeSummaryItem> = parse(raw).items

    /**
     * 旧自定义统计项 → 最接近的预设（2026-11-27 批次 37 / B7）。
     *
     * 映射规则（口径最接近者优先，写在这里也写进设置页的一次性提示）：
     * - 收入合计 → 本月收入；结余 → 本月结余；
     * - 支出合计 + 今日 → 今日支出；其余支出类（上月 / 本周 / 自定义时间 / 日均）→ 本月支出；
     * - 笔数（COUNT）没有对应预设，按「时间窗最接近」落到本月支出。
     * 不做静默丢弃：旧项至少映射成一条可见的预设，并由设置页提示一次。
     */
    private fun migrateLegacyCustom(metric: String, period: String): HomeSummaryStat = when (metric) {
        "INCOME" -> HomeSummaryStat.MONTH_INCOME
        "BALANCE" -> HomeSummaryStat.MONTH_BALANCE
        "SPEND" -> if (period == "TODAY") HomeSummaryStat.TODAY_EXPENSE else HomeSummaryStat.MONTH_EXPENSE
        else -> HomeSummaryStat.MONTH_EXPENSE
    }

    /**
     * 勾选 / 取消一个预设项（用户路径上的上限与「至少一项」都在这里拦）：
     * 取消最后一项、超过 [MAX_ITEMS] 都**拒绝并返回错误文案**（不许静默丢弃用户的勾选）。
     */
    fun toggle(items: List<HomeSummaryItem>, stat: HomeSummaryStat): HomeSummaryToggleResult {
        val current = normalize(items)
        val existing = current.firstOrNull { it.id == stat.name }
        return when {
            existing != null && current.size <= 1 ->
                HomeSummaryToggleResult(current, "至少要保留一项金额统计")
            existing != null ->
                HomeSummaryToggleResult(current - existing)
            current.size >= MAX_ITEMS ->
                HomeSummaryToggleResult(current, "统计项最多 " + MAX_ITEMS + " 项（就是全部预设）")
            else ->
                HomeSummaryToggleResult(current + HomeSummaryItem(stat))
        }
    }

    /** 删除一项；只剩一项时拒绝并提示 */
    fun remove(items: List<HomeSummaryItem>, id: String): Pair<List<HomeSummaryItem>, String?> {
        val current = normalize(items)
        if (current.size <= 1) return current to "至少要保留一项金额统计"
        if (current.none { it.id == id }) return current to "这个统计项已经不存在了"
        return current.filterNot { it.id == id } to null
    }

    /**
     * 改一项的展示名：返回（新配置，错误文案）。
     * 空名 / 纯空格 / 超长 / 重名一律**就地报错**并保持原值（硬规则④）。
     */
    fun rename(
        items: List<HomeSummaryItem>,
        id: String,
        label: String
    ): Pair<List<HomeSummaryItem>, String?> {
        val current = normalize(items)
        val error = labelError(current, label, selfId = id)
        if (error != null) return current to error
        val trimmed = label.trim()
        return current.map { item -> if (item.id == id) item.copy(label = trimmed) else item } to null
    }

    private fun labelError(items: List<HomeSummaryItem>, rawLabel: String, selfId: String?): String? {
        val trimmed = rawLabel.trim()
        return when {
            trimmed.isEmpty() -> "名称不能为空"
            trimmed.length > MAX_LABEL_CHARS -> "名称最多 " + MAX_LABEL_CHARS + " 个字"
            items.any { it.id != selfId && it.label == trimmed } -> "已有同名统计项：" + trimmed
            else -> null
        }
    }

    /** 恢复默认（顺序 + 名称都回到现状；自定义项已随 B7 退役） */
    fun reset(): List<HomeSummaryItem> = DEFAULT_ITEMS
}
