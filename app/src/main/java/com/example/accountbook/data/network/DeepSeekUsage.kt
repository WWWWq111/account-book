package com.example.accountbook.data.network

import com.example.accountbook.util.Formatters
import org.json.JSONArray
import org.json.JSONObject

/** 一次余额查询的快照（**本机观测值**，不进备份、不是账目数据） */
data class DeepSeekBalanceSnapshot(
    val atMillis: Long,
    val currency: String,
    /** 总余额（分） */
    val totalFen: Long
)

/**
 * 余额差值估算结果（**估算，不是账单**）。
 *
 * @param snapshotCount 已保存的快照条数
 * @param sinceLastFen 距上次查询的余额下降（分，≥0）；null = 快照不足 2 条或币种不一致
 * @param sinceLastRiseFen 距上次查询的**余额上升量**（分，>0 = 充值 / 赠金到账）——上升不计入消耗，
 *   展示层必须读它并给出「余额上升 ¥X，未计入消耗」，**不得把上升显示成「消耗 ¥0」**（批次 18 R5）
 * @param windowFen 窗口内累计的余额下降（分）——**只统计下降**，上升（充值 / 赠金到账）不计入
 * @param spanDays 窗口内实际跨越的自然天数（≥1，且不超过窗口天数）
 * @param dailyAverageFen 窗口内日均下降（分）；窗口内没有观测到下降时为 null
 * @param windowDays 本次估算使用的窗口天数——界面文案必须读它，
 *   不要在 UI 里再写死「近 7 天」（那是同一条决策的第二个副本）
 */
data class DeepSeekConsumption(
    val snapshotCount: Int,
    val sinceLastFen: Long?,
    val sinceLastRiseFen: Long,
    val windowFen: Long,
    val spanDays: Int,
    val dailyAverageFen: Long?,
    val windowDays: Int
)

/**
 * DeepSeek 余额快照与「消耗」估算（2026-09-18 批次 12，D4）。
 *
 * 为什么是估算：官方**没有**用量 / 账单接口，token 数也只能从每次模型调用的响应 `usage` 里取；
 * 本应用不发模型调用，因此只能用**余额的下降**近似「消耗」。口径见 [summarize]。
 *
 * 存储：由 `UserPreferences` 以一个 JSON 字符串持有（本机 DataStore），
 * **不动 Room、不进备份**；保留策略 = 最多 [MAX_SNAPSHOTS] 条且只留最近 [RETENTION_DAYS] 天。
 */
object DeepSeekUsage {

    const val MAX_SNAPSHOTS = 60
    const val RETENTION_DAYS = 90L
    const val DEFAULT_WINDOW_DAYS = 7

    private const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000

    /** 从一次成功的余额查询构造快照；拿不到币种或金额无法解析时返回 null（**不猜值、不写 0**） */
    fun snapshotFrom(balance: DeepSeekBalance, nowMillis: Long): DeepSeekBalanceSnapshot? {
        val info = balance.balanceInfos.firstOrNull { it.currency.equals("CNY", ignoreCase = true) }
            ?: balance.balanceInfos.firstOrNull()
            ?: return null
        if (info.currency.isBlank()) return null
        val totalFen = Formatters.parseAmountToFen(info.totalBalance) ?: return null
        return DeepSeekBalanceSnapshot(atMillis = nowMillis, currency = info.currency, totalFen = totalFen)
    }

    /** 解析存储里的 JSON；非法条目直接丢弃（**不静默补 0**），整体损坏时返回空列表 */
    fun parse(json: String): List<DeepSeekBalanceSnapshot> = runCatching {
        val array = JSONArray(json)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val at = item.optLong("at", 0L)
                val total = item.optLong("total", -1L)
                val currency = item.optString("currency", "")
                if (at <= 0L || total < 0L || currency.isEmpty()) continue
                add(DeepSeekBalanceSnapshot(atMillis = at, currency = currency, totalFen = total))
            }
        }.sortedBy { it.atMillis }
    }.getOrDefault(emptyList())

    fun encode(snapshots: List<DeepSeekBalanceSnapshot>): String {
        val array = JSONArray()
        snapshots.forEach { snapshot ->
            array.put(
                JSONObject().apply {
                    put("at", snapshot.atMillis)
                    put("currency", snapshot.currency)
                    put("total", snapshot.totalFen)
                }
            )
        }
        return array.toString()
    }

    /** 追加一条并裁剪：先按保留天数过滤，再只留最近 [MAX_SNAPSHOTS] 条 */
    fun append(
        existing: List<DeepSeekBalanceSnapshot>,
        snapshot: DeepSeekBalanceSnapshot,
        nowMillis: Long
    ): List<DeepSeekBalanceSnapshot> =
        (existing + snapshot)
            .filter { nowMillis - it.atMillis <= RETENTION_DAYS * MILLIS_PER_DAY }
            .sortedBy { it.atMillis }
            .takeLast(MAX_SNAPSHOTS)

    /**
     * 汇总消耗估算（**纯函数**）：
     *
     * - 相邻两次：`下降 = max(0, 上次总额 − 本次总额)`——**上升视为充值 / 赠金到账，不计入消耗**；
     * - 窗口内（默认近 7 天）：只累计**两次都在窗口内**的相邻下降量；
     * - 日均 = 窗口内下降合计 ÷ 窗口内实际跨越的自然天数（不足 1 天按 1 天，且不超过窗口天数）；
     * - 币种不一致的相邻两条一律跳过（不做跨币种差值）。
     */
    fun summarize(
        snapshots: List<DeepSeekBalanceSnapshot>,
        nowMillis: Long,
        windowDays: Int = DEFAULT_WINDOW_DAYS
    ): DeepSeekConsumption {
        val ordered = snapshots.sortedBy { it.atMillis }
        // 距上次查询的**带符号**差值（正 = 下降 = 消耗近似；负 = 上升 = 充值 / 赠金到账）。
        // null = 快照不足 2 条或相邻两条币种不一致（不做跨币种差值）。
        val sinceLastDelta: Long? = if (ordered.size >= 2) {
            val previous = ordered[ordered.size - 2]
            val last = ordered.last()
            if (previous.currency == last.currency) previous.totalFen - last.totalFen else null
        } else {
            null
        }
        val sinceLast = sinceLastDelta?.coerceAtLeast(0L)
        // 上升量单独暴露：界面据此改文案，而不是把上升静默显示成「消耗 ¥0」（批次 18 R5 / D7）
        val sinceLastRise = sinceLastDelta?.let { (-it).coerceAtLeast(0L) } ?: 0L

        val windowStart = nowMillis - windowDays.toLong() * MILLIS_PER_DAY
        val inWindow = ordered.filter { it.atMillis >= windowStart }
        var windowFen = 0L
        for (index in 1 until inWindow.size) {
            val previous = inWindow[index - 1]
            val current = inWindow[index]
            if (previous.currency != current.currency) continue
            windowFen += (previous.totalFen - current.totalFen).coerceAtLeast(0L)
        }

        val spanDays = if (inWindow.isEmpty()) {
            windowDays
        } else {
            val span = nowMillis - inWindow.first().atMillis
            (((span + MILLIS_PER_DAY - 1) / MILLIS_PER_DAY).coerceAtLeast(1L))
                .coerceAtMost(windowDays.toLong())
                .toInt()
        }

        return DeepSeekConsumption(
            snapshotCount = ordered.size,
            sinceLastFen = sinceLast,
            sinceLastRiseFen = sinceLastRise,
            windowFen = windowFen,
            spanDays = spanDays,
            dailyAverageFen = if (windowFen > 0L) windowFen / spanDays else null,
            windowDays = windowDays
        )
    }

    /**
     * 「距上次查询」的展示状态（批次 18 R5 / D7，**纯逻辑**）：
     * 把「快照不足 / 币种变化 / 余额上升 / 余额下降」四种成因分开，
     * 从类型上杜绝「余额上升被显示成消耗 ¥0」这类静默错误数字（金额硬规则④）。
     */
    fun sinceLastQuery(consumption: DeepSeekConsumption?): SinceLastQuery {
        if (consumption == null || consumption.snapshotCount == 0) return SinceLastQuery.NoBaseline
        if (consumption.snapshotCount == 1) return SinceLastQuery.BaselineOnly
        // ≥2 条却算不出差值 → 只可能是相邻两条币种不一致（summarize 的唯一 null 成因）
        val consumed = consumption.sinceLastFen ?: return SinceLastQuery.CurrencyChanged
        // 上升优先于下降：上升时 sinceLastFen 恒为 0，必须先判上升再判 0
        if (consumption.sinceLastRiseFen > 0L) return SinceLastQuery.Rose(consumption.sinceLastRiseFen)
        return SinceLastQuery.Consumed(consumed)
    }

    /**
     * 「距上次查询消耗」的展示文案（批次 18 R5 / D7，**纯逻辑、唯一来源**）：
     * 详情弹窗与设置页卡片共用同一句，避免两处口径分叉；上升 / 快照不足 / 币种变化各有明确文案。
     *
     * 已算出 [SinceLastQuery] 的展示层请用下面的重载：本便捷重载会在内部再判一次类型
     * （只给「手上只有 consumption」的调用点用；界面两处都应传已算出的 status，避免重复判定）。
     */
    fun sinceLastText(consumption: DeepSeekConsumption?): String =
        sinceLastText(sinceLastQuery(consumption))

    /**
     * 直接按**已算出的状态**取文案（展示层唯一入口）：与 [sinceLastQuery] 配对，
     * 展示层不需要再在 when 里自己判类型（重复判定会在两处各写一份口径）。
     */
    fun sinceLastText(status: SinceLastQuery): String =
        when (status) {
            SinceLastQuery.NoBaseline ->
                "还没有余额记录：点一次「刷新余额」就会记下第一条基线"
            SinceLastQuery.BaselineOnly ->
                "已记录 1 条基线，再查一次余额就能看到消耗估算"
            SinceLastQuery.CurrencyChanged ->
                "距上次查询：币种已变化，未估算"
            is SinceLastQuery.Rose ->
                "距上次查询：余额上升 ¥" + DeepSeekPricing.formatYuan(status.fen) + "，未计入消耗"
            is SinceLastQuery.Consumed ->
                "距上次查询消耗 ¥" + DeepSeekPricing.formatYuan(status.fen)
        }
}

/**
 * 「距上次查询」的展示状态（批次 18 R5 / D7）——四种成因互斥且穷尽，
 * 展示层必须 [DeepSeekUsage.sinceLastQuery] 后按类型取文案，**不要自己判 null**。
 *
 * 2026-09-24 复核：原先「没有消耗数字」的弱化色判断在设置页卡片与详情弹窗各复制了一份
 * （`status is NoBaseline || BaselineOnly || CurrencyChanged`），两处容易漏改。现在收敛为
 * [isMuted]，展示层只读它。
 */
sealed interface SinceLastQuery {
    /**
     * 是否属于「没有可展示的消耗数字」的说明态（无基线 / 只有基线 / 币种变化）。
     * true 时展示层用弱化色（`onSurfaceVariant`）；[Consumed] / [Rose] 都是真实数字，用主色。
     */
    val isMuted: Boolean

    /** 快照 0 条：还没有任何基线 */
    data object NoBaseline : SinceLastQuery {
        override val isMuted: Boolean = true
    }

    /** 快照 1 条：只有基线，再查一次才能算消耗 */
    data object BaselineOnly : SinceLastQuery {
        override val isMuted: Boolean = true
    }

    /** 相邻两条币种不一致：不做跨币种差值，也不猜 */
    data object CurrencyChanged : SinceLastQuery {
        override val isMuted: Boolean = true
    }

    /** 余额下降 = 消耗估算（含持平 0） */
    data class Consumed(val fen: Long) : SinceLastQuery {
        override val isMuted: Boolean = false
    }

    /** 余额上升（充值 / 赠金到账）：不计入消耗 */
    data class Rose(val fen: Long) : SinceLastQuery {
        override val isMuted: Boolean = false
    }
}
