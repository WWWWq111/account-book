package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.GoalDisplayMode
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.GoalPeriodType
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.util.Formatters
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * 目标进度汇总（UI 与提醒共用，避免两边各算一套口径）。
 *
 * @param current 当前值（分）：储蓄=已存、消费上限=本周期已花；文本目标为 null
 * @param target 目标金额（分）；文本目标为 null
 * @param overAmount 消费上限超支金额（>0 表示超支）
 * @param percent 当前 / 目标 的百分比（0 起，封顶 999；无金额目标为 null）
 * @param accountsMissing 储蓄目标的关联账户已全部删除（界面据此提示，不静默显示 0）
 * @param periodStart / periodEnd 当前周期（含）起止日期，文本目标或未设周期为 null
 */
data class GoalSummary(
    val current: Long? = null,
    val target: Long? = null,
    val overAmount: Long = 0L,
    val percent: Int? = null,
    val accountsMissing: Boolean = false,
    val periodStart: LocalDate? = null,
    val periodEnd: LocalDate? = null
)

/**
 * 攒钱目标的达成趋势（2026-11-27 批次 37 / A4）。
 *
 * 口径：**只看关联账户在过去 [GoalCalculator.TREND_WINDOW_DAYS] 天里的账单收支净额**，
 * 再除以窗口天数得到日均。手动「设置余额」不产生账单，因此不计入趋势——界面上必须写明是
 * 「按过去 N 天账单估算」，不许把它说成「余额增长」。
 *
 * @param windowDays 统计窗口天数（文案里要写出来）
 * @param netAmount 窗口内关联账户的收支净额（分，可为负）
 * @param dailyAverage 日均（分/天，向下取整；netAmount 除以窗口天数）
 * @param projectedDate 预计达成日期；null = 按当前速度无法达成（或已达成 / 数据不足）
 * @param reached 当前进度是否已经达成
 */
data class GoalTrend(
    val windowDays: Int,
    val netAmount: Long,
    val dailyAverage: Long,
    val projectedDate: LocalDate?,
    val reached: Boolean
)

/**
 * 目标口径（2026-09-16 需求 2）：窗口 / 进度 / 提醒文案，**全是纯函数**——
 * 不碰数据库、不读时钟（今天由调用方传入），便于单测锁定边界。
 */
object GoalCalculator {

    /** 自定义周期天数上限（一年以内），同时兜住 mod 除零 */
    const val MAX_CUSTOM_PERIOD_DAYS = 366

    /** 单个目标可关联的账户数上限（防首页卡与开屏概览被淹没） */
    const val MAX_GOAL_ACCOUNTS = 20

    /** 提醒频率上限（天） */
    const val MAX_REMIND_EVERY_DAYS = 30

    /**
     * 目标当前周期窗口（左闭右开）。仅 [GoalPeriodType.NONE] 返回 null（纯文本目标没有周期）。
     *
     * - DAY / WEEK / MONTH / YEAR 复用自然窗口：月窗口走 [SummaryCalculator.monthRange]，
     *   与首页「本月支出 / 本月结余」保持同一口径；
     * - CUSTOM 以 [Goal.startDate] 起每 [Goal.periodDays] 天一个周期，今天落在哪一段就取哪一段。
     */
    fun window(goal: Goal, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): DateRange? =
        when (goal.periodType) {
            GoalPeriodType.NONE -> null
            GoalPeriodType.DAY -> range(today, today.plusDays(1), zone)
            GoalPeriodType.WEEK -> {
                val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                range(monday, monday.plusDays(7), zone)
            }

            GoalPeriodType.MONTH -> SummaryCalculator.monthRange(YearMonth.from(today), zone)
            GoalPeriodType.YEAR -> {
                val start = today.withDayOfYear(1)
                range(start, start.plusYears(1), zone)
            }

            GoalPeriodType.CUSTOM -> {
                val days = goal.periodDays.coerceIn(1, MAX_CUSTOM_PERIOD_DAYS)
                val anchor = goal.startDate ?: today
                val elapsed = ChronoUnit.DAYS.between(anchor, today)
                // 第几个周期 × 周期长度：不能用 elapsed % days（整周期当天会退回上一个窗口的起点）；
                // 今天早于 startDate 时统一落在第一个周期里
                val offset = if (elapsed < 0L) 0L else Math.floorDiv(elapsed, days.toLong()) * days
                range(anchor.plusDays(offset), anchor.plusDays(offset + days), zone)
            }
        }

    /**
     * 目标关联的**有效**账户：仍存在、已激活、且是资产 / 储蓄性质。
     *
     * 信用账户是负债（待还），不能算作储蓄进度，因此即使被写进关联也一律忽略。
     */
    fun linkedAccounts(goal: Goal, accounts: List<Account>): List<Account> =
        accounts.filter { it.id in goal.accountIds && it.isActivated && it.isBalanceLinked }

    /**
     * 储蓄目标进度（分）：
     * - [Goal.includeExistingAmount] = true → 关联账户余额之和（已有金额计入目标）；
     * - false → 余额之和 − [Goal.baselineAmount]（创建时快照），下限 0，即只算「新攒下的增量」。
     */
    fun savingsProgress(goal: Goal, accounts: List<Account>): Long {
        val current = linkedAccounts(goal, accounts).sumOf { it.balance ?: 0L }
        return if (goal.includeExistingAmount) current else (current - goal.baselineAmount).coerceAtLeast(0L)
    }

    /**
     * 消费上限当前周期已花（分）。
     *
     * 口径**与首页「本月支出」一致**：`type = EXPENSE` 之和（含分期消费本金），
     * 因此天然包含信用账户支出；`includeCreditExpense = false` 时才排除信用账户。
     * 转账（含还款）与收入不是消费，一律不计入；分期利息在 installments.feeAmount 里、也不计入。
     */
    fun spent(
        goal: Goal,
        records: List<Record>,
        accounts: List<Account>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        val range = window(goal, today, zone) ?: return 0L
        return spentInRange(goal, records, accounts, range)
    }

    /** 已算好窗口时直接用（summary 里避免重复计算 window） */
    private fun spentInRange(
        goal: Goal,
        records: List<Record>,
        accounts: List<Account>,
        range: DateRange
    ): Long {
        val scope = goal.accountIds.toSet()
        val creditIds = accounts.filter { it.isCredit }.map { it.id }.toSet()
        // 分类范围（2026-10-17 批次 29 / R2 二期）：空 = 不限分类（与改动前逐字一致）。
        // 这就是「分类预算」的口径落点——把范围设成「餐饮」，这个预算只统计餐饮支出。
        val categoryScope = goal.categoryIds.toSet()
        return records.filter { record ->
            record.type == RecordType.EXPENSE &&
                range.contains(record.recordTime) &&
                (scope.isEmpty() || (record.accountId != null && record.accountId in scope)) &&
                (categoryScope.isEmpty() || record.categoryId in categoryScope) &&
                (goal.includeCreditExpense || record.accountId == null || record.accountId !in creditIds)
        }.sumOf { it.amount }
    }

    /** 汇总目标进度（UI / 提醒共用） */
    fun summary(
        goal: Goal,
        accounts: List<Account>,
        records: List<Record>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): GoalSummary {
        // 窗口只算一次：进度 / 已花 / 起止日期共用，避免同一次汇总里重复做日期运算
        val range = window(goal, today, zone)
        val periodStart = range?.start?.atZone(zone)?.toLocalDate()
        val periodEnd = range?.endExclusive?.atZone(zone)?.toLocalDate()?.minusDays(1)
        return when (goal.kind) {
            GoalKind.TEXT -> GoalSummary()
            GoalKind.SAVINGS -> {
                val current = savingsProgress(goal, accounts)
                GoalSummary(
                    current = current,
                    target = goal.targetAmount,
                    percent = percent(current, goal.targetAmount),
                    accountsMissing = goal.accountIds.isNotEmpty() && linkedAccounts(goal, accounts).isEmpty(),
                    periodStart = periodStart,
                    periodEnd = periodEnd
                )
            }

            GoalKind.SPEND_CAP -> {
                val spent = if (range == null) 0L else spentInRange(goal, records, accounts, range)
                val target = goal.targetAmount
                GoalSummary(
                    current = spent,
                    target = target,
                    overAmount = target?.let { (spent - it).coerceAtLeast(0L) } ?: 0L,
                    percent = percent(spent, target),
                    periodStart = periodStart,
                    periodEnd = periodEnd
                )
            }
        }
    }

    /**
     * 到期提醒条里的一行进度文案（金额类目标）；文本目标返回 null（只提醒标题）。
     * 文案是**唯一来源**：ViewModel 与单测都调它，不在别处各写一套。
     */
    fun reminderDetail(goal: Goal, summary: GoalSummary): String? = when (goal.kind) {
        GoalKind.TEXT -> null
        GoalKind.SAVINGS -> {
            val target = summary.target ?: return null
            if (summary.accountsMissing) {
                "关联账户已删除"
            } else {
                "已存 ¥" + Formatters.formatAmount(summary.current ?: 0L) +
                    " / ¥" + Formatters.formatAmount(target)
            }
        }

        GoalKind.SPEND_CAP -> {
            val target = summary.target ?: return null
            val spent = summary.current ?: 0L
            val base = "已花 ¥" + Formatters.formatAmount(spent) + " / ¥" + Formatters.formatAmount(target)
            if (summary.overAmount > 0L) {
                base + "（已超支 ¥" + Formatters.formatAmount(summary.overAmount) + "）"
            } else {
                base
            }
        }
    }

    /** 消费上限是否超支（UI 用警示色的判据） */
    fun isOver(goal: Goal, summary: GoalSummary): Boolean =
        goal.kind == GoalKind.SPEND_CAP && summary.overAmount > 0L

    /** 储蓄目标是否已达成 */
    fun isAchieved(goal: Goal, summary: GoalSummary): Boolean =
        goal.kind == GoalKind.SAVINGS && summary.target != null && (summary.current ?: 0L) >= summary.target

    /** 趋势窗口天数（A4）：过去 30 天，窗口含今天 */
    const val TREND_WINDOW_DAYS = 30

    /**
     * 一次遍历算多个目标的趋势（2026-12-06 性能整改）。
     *
     * 之前 [buildGoalRows] 对每个目标各调一次 [trend]：每个目标都要过滤一遍全部账单，
     * 「目标数 × 全表」随记录增长而放大。这里先把窗口内**每个账户**的净额各算一次（单次遍历），
     * 再让每个目标只按关联账户求和；[summary] 对攒钱目标只读账户余额、不扫账单，因此不再放大。
     */
    fun trends(
        goals: List<Goal>,
        accounts: List<Account>,
        records: List<Record>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): Map<Long, GoalTrend> {
        val savings = goals.filter { it.kind == GoalKind.SAVINGS && it.targetAmount != null }
        if (savings.isEmpty()) return emptyMap()
        val days = TREND_WINDOW_DAYS
        val start = today.minusDays((days - 1).toLong()).atStartOfDay(zone).toInstant()
        val endExclusive = today.plusDays(1).atStartOfDay(zone).toInstant()
        // 一次遍历：按账户累计窗口净额（支出 / 转出记负，收入 / 转入记正）
        val netByAccount = HashMap<Long, Long>()
        records.forEach { record ->
            if (record.recordTime < start || record.recordTime >= endExclusive) return@forEach
            when (record.type) {
                RecordType.EXPENSE -> record.accountId?.let { netByAccount.merge(it, -record.amount, Long::plus) }
                RecordType.INCOME -> record.accountId?.let { netByAccount.merge(it, record.amount, Long::plus) }
                RecordType.TRANSFER -> {
                    record.accountId?.let { netByAccount.merge(it, -record.amount, Long::plus) }
                    record.toAccountId?.let { netByAccount.merge(it, record.amount, Long::plus) }
                }
            }
        }
        val result = LinkedHashMap<Long, GoalTrend>(savings.size)
        savings.forEach { goal ->
            // 编译期无法把 filter 里的非空判断传进来；这里取一次，避免 !!。
            val target = goal.targetAmount ?: return@forEach
            val linked = linkedAccounts(goal, accounts)
            if (linked.isEmpty()) return@forEach
            val net = linked.sumOf { netByAccount[it.id] ?: 0L }
            val summary = summary(goal, accounts, records, today, zone)
            result[goal.id] = buildTrend(net, days, today, summary.current, target)
        }
        return result
    }

    private fun buildTrend(
        net: Long,
        days: Int,
        today: LocalDate,
        current: Long?,
        target: Long
    ): GoalTrend {
        val daily = Math.floorDiv(net, days.toLong())
        val currentAmount = current ?: 0L
        val reached = currentAmount >= target
        val remaining = (target - currentAmount).coerceAtLeast(0L)
        val projected = when {
            reached -> today
            daily <= 0L -> null
            else -> today.plusDays((remaining + daily - 1) / daily)
        }
        return GoalTrend(
            windowDays = days,
            netAmount = net,
            dailyAverage = daily,
            projectedDate = projected,
            reached = reached
        )
    }

    /**
     * 单个目标的达成趋势（A4，纯函数）：[trends] 的单目标重载。
     *
     * 实现口径与 [trends] 完全一致（窗口 [TREND_WINDOW_DAYS] 天、收入 − 支出 + 转入 − 转出、
     * 日均 floorDiv、预计日期 ceil）；**不要在这里再算一套**。
     *
     * 非攒钱目标 / 没有目标金额 / 账户已全部删除 → null（调用方不渲染趋势行）。
     */
    fun trend(
        goal: Goal,
        accounts: List<Account>,
        records: List<Record>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): GoalTrend? = trends(listOf(goal), accounts, records, today, zone)[goal.id]

    /**
     * 趋势行文案（A4 唯一来源，GoalCard 只调用它）。
     *
     * - 已达成：null（卡片上已有「已达成」，不重复）；
     * - 日均 > 0：`按过去 30 天日均 ¥X 估算，预计 YYYY-MM-DD 达成`；
     * - 净增为正但日均不足 ¥0.01：说明真实净增额，再明说「暂无法估算」；
     * - 净增为 0 / 为负：明说「按当前速度无法达成」，负数再给出日均减少额。
     *
     * 文案里一定带「过去 N 天」——这是**估算口径**，不写就会被当成承诺。
     */
    fun trendLabel(trend: GoalTrend?): String? {
        if (trend == null || trend.reached) return null
        val days = trend.windowDays
        val projected = trend.projectedDate
        return when {
            trend.dailyAverage > 0L && projected != null ->
                "按过去 " + days + " 天日均 ¥" + Formatters.formatAmount(trend.dailyAverage) +
                    " 估算，预计 " + Formatters.formatDate(projected) + " 达成"

            trend.netAmount > 0L ->
                "过去 " + days + " 天净增 ¥" + Formatters.formatAmount(trend.netAmount) +
                    "，日均不足 ¥0.01，暂无法估算达成日期"

            trend.netAmount < 0L ->
                "过去 " + days + " 天日均减少 ¥" + Formatters.formatAmount(-trend.dailyAverage) +
                    "，按当前速度无法达成"

            else -> "过去 " + days + " 天关联账户没有净增，按当前速度无法达成"
        }
    }

    /**
     * 目标的**有效**展示方式：自由目标没有目标金额，进度条无意义，一律回落 [GoalDisplayMode.VALUE]。
     *
     * 这是「回落规则」的**唯一来源**：编辑弹窗（禁用控件）、保存路径、首页渲染三处都调它，
     * 不要在界面里再写一遍 `if (kind == TEXT)`。
     */
    fun displayMode(goal: Goal): GoalDisplayMode =
        if (goal.kind == GoalKind.TEXT) GoalDisplayMode.VALUE else goal.displayMode

    /**
     * 距离目标 / 上限还剩多少（分）= `(target − current).coerceAtLeast(0)`。
     *
     * 超限时返回 0（超出的部分由 [GoalSummary.overAmount] 表达）；没有金额目标返回 null。
     */
    fun remaining(summary: GoalSummary): Long? {
        val target = summary.target ?: return null
        return (target - (summary.current ?: 0L)).coerceAtLeast(0L)
    }

    /** 剩余百分比（0..100 取整）：超限或没有金额目标返回 null。 */
    fun remainingPercent(summary: GoalSummary): Int? {
        val percent = summary.percent ?: return null
        return (100 - percent).coerceIn(0, 100)
    }

    /**
     * 进度条填充比例（0f..1f）。
     *
     * [GoalSummary.percent] 已封顶 999（超限时远大于 100），这里**必须再收敛一次**，
     * 否则超支的消费预算会把填充条画到卡片外。
     */
    fun barFraction(summary: GoalSummary): Float =
        ((summary.percent ?: 0) / 100f).coerceIn(0f, 1f)

    /**
     * 进度条下方那一行文案（**唯一来源**，首页进度条模式与目标页共用）：
     * - 攒钱目标：`还差 ¥X（剩 N%）`；已达成 → `已达成`；
     * - 消费预算：`还可花 ¥X（剩 N%）`；超限 → `已超 ¥X`（不静默截断）；
     * - 自由目标 / 没有金额目标 → null（调用方不渲染这一行）。
     */
    fun remainingLabel(goal: Goal, summary: GoalSummary): String? {
        if (goal.kind == GoalKind.TEXT || summary.target == null) return null
        if (goal.kind == GoalKind.SAVINGS && isAchieved(goal, summary)) return "已达成"
        if (summary.overAmount > 0L) return "已超 ¥" + Formatters.formatAmount(summary.overAmount)
        val left = remaining(summary) ?: return null
        val percentText = remainingPercent(summary)?.let { "（剩 " + it + "%）" } ?: ""
        val word = if (goal.kind == GoalKind.SAVINGS) "还差 " else "还可花 "
        return word + "¥" + Formatters.formatAmount(left) + percentText
    }

    /**
     * 首页目标卡**数值模式**下那一行的合并文案（2026-09-24 批次 18 R1 / D1）。
     *
     * **版式差异（2026-09-24 复核澄清）**：首页把「金额 / 目标额」与「剩余」**合并成一行**，
     * 目标管理页 `GoalCard` 则**拆成两行**（`已存 / 本期已花 ¥X / ¥Y` 一行 + 剩余文案一行），
     * 因此**管理页并不调用本函数**。两页共用的不是这个函数，而是同一套**金额来源**：
     * 进度都来自 GoalSummary（`current` / `target`）、剩余口径都走 [remainingLabel]、
     * 金额格式都走 [Formatters.formatAmount]。改口径改这三处即可；
     * **不要为了「让管理页也叫这个函数」去改管理页版式**。
     *
     * - 攒钱未达成：`¥{已存} / ¥{目标} · 还差 ¥{剩余}（剩 {N}%）`；
     * - 消费上限未超支：`¥{已花} / ¥{目标} · 还可花 ¥{剩余}（剩 {N}%）`；
     * - 消费上限已超支：`¥{已花} / ¥{目标} · 已超 ¥{超支额}`（**超支额只出现一次**）；
     * - 攒钱已达成：`¥{已存} / ¥{目标} · 已达成`；
     * - 关联账户已删除：沿用 [reminderDetail] 的「关联账户已删除」，**不与前面的金额行硬拼**；
     * - 自由目标 / 没有目标金额：返回 null（调用方回落备注或「进行中」，不拼金额行）。
     *
     * 「还差 / 还可花 / 已超 / 已达成」复用 [remainingLabel]，百分比复用 [remainingPercent]，
     * 金额一律走 [Formatters.formatAmount]。该行仍是单行、超出用省略号——用户 2026-09-24 明确接受
     * 这种**显式**截断（与「列表条数不静默截断」不是一回事）。
     */
    fun valueSummaryLabel(goal: Goal, summary: GoalSummary): String? {
        if (goal.kind == GoalKind.TEXT) return null
        val target = summary.target ?: return null
        if (goal.kind == GoalKind.SAVINGS && summary.accountsMissing) return "关联账户已删除"
        val tail = remainingLabel(goal, summary) ?: return null
        return "¥" + Formatters.formatAmount(summary.current ?: 0L) +
            " / ¥" + Formatters.formatAmount(target) + " · " + tail
    }

    /** 某个月的超支天数统计（消费上限专用；口径见 [dailyCap]） */
    data class OverCapStat(
        /** 当日有效上限（分）；null = 该目标不参与按天统计 */
        val cap: Long?,
        /** 超出的日期（升序） */
        val days: List<LocalDate>,
        /** 日期 → 当天支出（分） */
        val amounts: Map<LocalDate, Long>,
        /** 最长连续超出天数 */
        val longestStreak: Int
    ) {
        val count: Int get() = days.size
    }

    /**
     * 消费上限的**当日有效上限**（分）= 周期上限 ÷ 周期天数，向下取整到分。
     *
     * 「一天超出了预算」对月上限没有天然含义，因此统一折算成日均：每日 = 原上限（唯一等价的周期）、
     * 每周 = 上限/7、每月 = 上限/当月天数、每年 = 上限/当年天数、自定义 = 上限/periodDays。
     * **界面上必须写明这是日均口径**（统计页「消费上限」分区的说明行 + 每行的「日均上限 ¥X」）。
     *
     * 仅 [GoalKind.SPEND_CAP] 且上限 > 0 且周期确定时返回非 null；自由目标 / 攒钱目标 / 未设周期返回 null。
     */
    fun dailyCap(goal: Goal, month: YearMonth): Long? {
        if (goal.kind != GoalKind.SPEND_CAP) return null
        val target = goal.targetAmount ?: return null
        if (target <= 0L) return null
        val days = when (goal.periodType) {
            GoalPeriodType.NONE -> return null
            GoalPeriodType.DAY -> 1
            GoalPeriodType.WEEK -> 7
            GoalPeriodType.MONTH -> month.lengthOfMonth()
            GoalPeriodType.YEAR -> LocalDate.of(month.year, 1, 1).lengthOfYear()
            GoalPeriodType.CUSTOM -> goal.periodDays.coerceIn(1, MAX_CUSTOM_PERIOD_DAYS)
        }
        return target / days
    }

    /**
     * 统计某个月里「当天支出 > [dailyCap]」的天数。
     *
     * 当天支出与 [spent] **完全同源**（`EXPENSE` 之和、排除转账 / 收入 / 分期利息，遵守目标的账户范围
     * 与「含信用支出」开关）；日期按本地自然日 `[00:00, 24:00)`；**恰好等于上限不算超出**。
     */
    fun overCapDays(
        goal: Goal,
        records: List<Record>,
        accounts: List<Account>,
        month: YearMonth,
        zone: ZoneId = ZoneId.systemDefault()
    ): OverCapStat {
        val cap = dailyCap(goal, month) ?: return OverCapStat(null, emptyList(), emptyMap(), 0)
        val days = mutableListOf<LocalDate>()
        val amounts = linkedMapOf<LocalDate, Long>()
        var streak = 0
        var best = 0
        for (dayNumber in 1..month.lengthOfMonth()) {
            val date = month.atDay(dayNumber)
            val spent = spentInRange(goal, records, accounts, range(date, date.plusDays(1), zone))
            if (spent > cap) {
                days += date
                amounts[date] = spent
                streak += 1
                if (streak > best) best = streak
            } else {
                streak = 0
            }
        }
        return OverCapStat(cap, days, amounts, best)
    }

    private fun percent(current: Long, target: Long?): Int? {
        if (target == null || target <= 0L) return null
        return ((current * 100) / target).coerceIn(0L, 999L).toInt()
    }

    private fun range(start: LocalDate, endExclusive: LocalDate, zone: ZoneId): DateRange = DateRange(
        start.atStartOfDay(zone).toInstant(),
        endExclusive.atStartOfDay(zone).toInstant()
    )
}
