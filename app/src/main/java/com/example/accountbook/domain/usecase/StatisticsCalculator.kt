package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.StatisticsFilter
import com.example.accountbook.domain.model.Tag
import com.example.accountbook.domain.model.matches
import com.example.accountbook.util.Formatters
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/**
 * 统计页的状态与聚合（2026-10-22 重构：从 `ui/statistics/StatisticsViewModel.kt` 原样下沉）。
 *
 * 为什么在 domain：这些是**口径**（时间窗、转账排除、分类 / 标签 / 账户占比、环比基数、超支天数），
 * 不是界面状态。留在 UI 包里时，首页自定义统计与统计页的同一口径只能靠人记住「两处一起改」，
 * 同一个教训在批次 32 已经付过一次（`StatisticsFilter` 原先也在 ui 包，被抄了第二份）。
 *
 * 本文件只做位置迁移与命名（`StatisticsUiState` → `StatisticsState`），**计算逻辑逐字未改**。
 */

/**
 * 账户环图的一片（C1，2026-10-17 批次 30）：直接按**子账户**聚合（只含有支出的账户）。
 * [label] 用「父·子」，与记账页账户选择器同一读法；环图与图例共用它，
 * 不再有「父账户 + 展开子账户」这层交互。
 */
data class AccountDonutSlice(
    val account: Account,
    val label: String,
    val amount: Long,
    val ratio: Float
)

/** 分类金额切片（用于饼图与占比列表） */
data class CategorySlice(
    val category: Category,
    val amount: Long,
    val ratio: Float
)

/**
 * 标签金额切片（2026-10-17 批次 29 / R2 二期）。
 *
 * **口径提醒**：标签可以重叠（一笔账单可打多个标签），因此各标签金额之和**可能大于**总支出；
 * [ratio] 的分母仍是本月总支出（与分类占比同一分母，便于横向比较）。
 */
data class TagSlice(
    val tag: Tag,
    val amount: Long,
    val ratio: Float
)

data class StatisticsState(
    val month: YearMonth = YearMonth.now(),
    val allRecords: List<Record> = emptyList(),
    val categories: List<Category> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val totalExpense: Long = 0L,
    /** 本月收入合计（v5.1.0 起统计页收支双口径） */
    val totalIncome: Long = 0L,
    /** 支出分类占比切片 */
    val slices: List<CategorySlice> = emptyList(),
    /** 收入分类占比切片 */
    val incomeSlices: List<CategorySlice> = emptyList(),
    /** 标签支出切片（R2 二期）；无标签账单不进这个列表 */
    val tagSlices: List<TagSlice> = emptyList(),
    /** 标签全集（筛选候选与图例用） */
    val tags: List<Tag> = emptyList(),
    /** 账单 id → 标签 id：筛选的标签维度与标签切片都依赖它 */
    val recordTags: Map<Long, List<Long>> = emptyMap(),
    /** 账户环图（C1）：只含有支出的子账户，label = 「父·子」；为空时不渲染卡片 */
    val accountDonut: List<AccountDonutSlice> = emptyList(),
    /** 本周期当前类型未关联账户的金额（用于占比说明文案） */
    val unassignedAccountAmount: Long = 0L,
    val dailyTrend: List<Pair<LocalDate, Long>> = emptyList(),
    /** 本月逐日收入趋势 */
    val incomeDailyTrend: List<Pair<LocalDate, Long>> = emptyList(),
    val topCategory: CategorySlice? = null,
    val topIncomeCategory: CategorySlice? = null,
    val maxDay: Pair<LocalDate, Long>? = null,
    /** 本月支出笔数 */
    val recordCount: Int = 0,
    /** 本月收入笔数 */
    val incomeRecordCount: Int = 0,
    /** 本月日均支出（总支出 ÷ 当月自然天数，整除舍余） */
    val avgDailyExpense: Long = 0L,
    /** 本月日均收入 */
    val avgDailyIncome: Long = 0L,
    /** 上月支出总额（环比基数） */
    val lastMonthExpense: Long = 0L,
    /** 上月收入总额（收入环比基数） */
    val lastMonthIncome: Long = 0L,
    /** 上月支出笔数（2026-10-17 批次 29 / R2 二期：周期对比用；同样受全局筛选影响） */
    val lastMonthRecordCount: Int = 0,
    /** 上月收入笔数 */
    val lastMonthIncomeRecordCount: Int = 0,
    /** 较上月环比变化率（正=增加）；上月无支出时为 null */
    val momChangeRatio: Float? = null,
    /** 收入较上月环比变化率；上月无收入时为 null */
    val momIncomeChangeRatio: Float? = null,
    /** 目标（2026-09-16 需求 4）：只有消费预算参与「超支天数」分区 */
    val goals: List<Goal> = emptyList(),
    /** 「消费上限」分区：每个消费预算目标一行（无预算目标时为空，整块不渲染） */
    val budgetRows: List<BudgetOverCapRow> = emptyList(),
    /** 「本期大额支出 TOP5」（2026-10-17 批次 29 / R2）：按金额降序，点击可看详情 */
    val topExpenseRecords: List<Record> = emptyList(),
    /** 「本月洞察」（R2）：3–5 条；[StatisticsInsight.risk] 为真时用警示色 */
    val insights: List<StatisticsInsight> = emptyList(),
    /** 周粒度趋势（R2）：按「当月第 1 天起每 7 天」分桶，供趋势图日 / 周切换用 */
    val weeklyTrend: List<TrendBucket> = emptyList(),
    /** 周均支出（= 总支出 ÷ 当月周数），周粒度下的参考虚线 */
    val avgWeeklyExpense: Long = 0L,
    /** 全局筛选（R2）：账户 / 分类 / 金额区间；空 = 不限。**筛选后全页所有图表联动刷新** */
    val filter: StatisticsFilter = StatisticsFilter(),
    /**
     * 本期（展示月）**已应用全局筛选**的账单，按时间倒序（R2）。
     *
     * 供「下钻看某分类 / 某账户的账单」与「本期账单明细」两个入口共用——
     * 两者都必须在**同一份**筛选结果上取数，否则会出现「图表按筛选、明细不按」的口径分裂。
     */
    val filteredMonthRecords: List<Record> = emptyList(),
    /**
     * 选择列表图标显示三态（2026-09-24 批次 18 R4-1）：**只作用「分类占比」图例的分类图标**，
     * 只有「只文字」隐藏它；账户占比 / 趋势图的色点不受控（见 [showsCategoryLegendIcon]）。
     */
    val iconDisplayMode: IconDisplayMode = IconDisplayMode.DEFAULT
)

/**
 * 统计页「消费上限」分区的一行（2026-09-16 需求 4）。
 *
 * [cap] 是**日均上限**（周期上限 ÷ 周期天数，见 GoalCalculator.dailyCap）——月上限没有「哪天超了」的
 * 天然含义，因此统一折算成日均；界面必须把这行数字与口径说明一起给出。
 */
data class BudgetOverCapRow(
    val goal: Goal,
    val cap: Long,
    val days: List<LocalDate>,
    val amounts: Map<LocalDate, Long>,
    val longestStreak: Int,
    /**
     * 本周期已花（2026-10-17 批次 29 / R2）：口径与首页「本月支出」一致，
     * 由 [GoalCalculator.spent] 按目标自己的周期窗口算出（周期可能是日 / 周 / 月 / 年 / 自定义）。
     */
    val spent: Long = 0L,
    /** 本周期额度（目标目标额 [Goal.targetAmount]）；null / 0 = 该目标没设金额，不显示进度 */
    val limit: Long? = null
) {
    /** 进度条比例（0..1）；没有额度或额度为 0 时为 null（不画进度条） */
    val progress: Float?
        get() {
            val total = limit ?: return null
            if (total <= 0L) return null
            return (spent.toFloat() / total).coerceIn(0f, 1f)
        }

    /** 是否已超出本周期额度 */
    val overLimit: Boolean get() = (limit ?: 0L) > 0L && spent > (limit ?: 0L)
}

/**
 * 趋势图的一个分桶（2026-10-17 批次 29 / R2）：日粒度 = 某一天，周粒度 = 某一段 7 天。
 * [date] 是分桶的**起始日**（周粒度下是当周第 1 天）。
 */
data class TrendBucket(
    val date: LocalDate,
    val expense: Long,
    val income: Long
)

/**
 * 「本月洞察」的一条（2026-10-17 批次 29 / R2）。
 *
 * [risk] = true 表示**风险提示**（涨幅异常 / 大额消费），界面用红色 + 警示措辞；
 * false 是普通信息（最大分类 / 单日最高 / 收入最多）。
 */
data class StatisticsInsight(
    val text: String,
    val risk: Boolean = false
)

/** 「本期大额支出 TOP5」的条数（R2） */
private const val TOP_EXPENSE_COUNT = 5

/** 当月按「第 1 天起每 7 天」分桶的周数（R2）：用于周均参考虚线与周粒度趋势 */
internal fun monthWeekCount(month: YearMonth): Int =
    (month.lengthOfMonth() + 6) / 7

/**
 * 周粒度趋势（R2）：**纯函数**。分桶口径写死为「当月第 1 天起每 7 天」——
 * 与「自然周（周一为界）」不同，这样任何月份的桶都不会跨月，柱数稳定在 4–5 根。
 */
internal fun buildWeeklyTrend(
    records: List<Record>,
    month: YearMonth,
    zone: ZoneId
): List<TrendBucket> {
    val buckets = (0 until monthWeekCount(month)).map { index ->
        val start = month.atDay(1 + index * 7)
        val endExclusive = start.plusDays(7)
        TrendBucket(date = start, expense = 0L, income = 0L)
    }.toMutableList()
    records.forEach { record ->
        if (record.type != RecordType.EXPENSE && record.type != RecordType.INCOME) return@forEach
        val date = record.recordTime.atZone(zone).toLocalDate()
        val index = (date.dayOfMonth - 1) / 7
        val bucket = buckets.getOrNull(index) ?: return@forEach
        buckets[index] = if (record.type == RecordType.EXPENSE) {
            bucket.copy(expense = bucket.expense + record.amount)
        } else {
            bucket.copy(income = bucket.income + record.amount)
        }
    }
    return buckets
}

/** 洞察判据用的日均支出：与界面口径一致（总额 ÷ 当月自然天数） */
private fun avgDailyExpenseForThreshold(
    records: List<Record>,
    totalExpense: Long,
    month: YearMonth
): Long = if (records.any { it.type == RecordType.EXPENSE }) totalExpense / month.lengthOfMonth() else 0L

/**
 * 统计页纯计算：由 state + 数据源聚合出展示字段。
 *
 * **「今天」必须由参数传入**（2026-10-22）：[today] 只用于「消费预算本周期已用」这类与墙钟相关的字段。
 * 以前在函数体里直接 `LocalDate.now()`，同一份输入在不同时刻会算出不同结果——既无法在彩排里断言，
 * 也让「本周期已用」的口径依赖调用时机。先例：`GoalReachNotifier.onRecordSaved(today = …)`。
 */
internal fun computeStatisticsState(
    current: StatisticsState,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone)
): StatisticsState {
    val range = SummaryCalculator.monthRange(current.month, zone)
    // 全局筛选（R2）：在这里**一处**应用，下游所有模块（汇总 / 占比 / 趋势 / 预算 / 洞察 / TOP5）自动联动
    val monthRecords = current.allRecords
        .filter { range.contains(it.recordTime) }
        .filter { current.filter.matches(it, current.recordTags) }

    val totalExpense = SummaryCalculator.sumExpense(monthRecords)
    // v5.1.0 起收支双口径：支出与收入各自独立统计，分类占比分母各自为政（避免收入污染支出占比）
    val totalIncome = monthRecords
        .filter { it.type == RecordType.INCOME }
        .sumOf { it.amount }

    val byAccount = SummaryCalculator.byAccount(monthRecords, RecordType.EXPENSE)
    // C1（2026-10-17 批次 30）：账户占比按**子账户**呈现 —— 只列「本月有支出的账户」，
    // 与分类 / 标签环图一致；不再「父账户聚合 + 展开子账户」
    val rawAccountDonut = byAccount
        .filterValues { it > 0L }
        .mapNotNull { (accountId, amount) ->
            current.accounts.firstOrNull { it.id == accountId }?.let { account ->
                val parentName = account.parentId?.let { pid ->
                    current.accounts.firstOrNull { it.id == pid }?.name
                }
                AccountDonutSlice(
                    account = account,
                    label = if (parentName.isNullOrEmpty()) account.name else parentName + "·" + account.name,
                    amount = amount,
                    ratio = 0f
                )
            }
        }
        .sortedByDescending { it.amount }
    val accountDonutTotal = rawAccountDonut.sumOf { it.amount }
    val accountDonut = rawAccountDonut.map {
        it.copy(ratio = if (accountDonutTotal > 0L) it.amount.toFloat() / accountDonutTotal else 0f)
    }
    // 账户占比卡按**支出**统计，因此「未关联账户」的金额也必须限定支出
    // （原实现把无账户的收入也算进来，卡片会显示「另有 ¥5000 未关联账户」而占比里根本没有它）
    val unassignedAccountAmount = monthRecords
        .filter { it.accountId == null && it.type == RecordType.EXPENSE }
        .sumOf { it.amount }

    val byCategory = SummaryCalculator.byCategory(monthRecords, RecordType.EXPENSE)
    val slices = byCategory.mapNotNull { (categoryId, amount) ->
        current.categories.firstOrNull { it.id == categoryId }?.let { category ->
            CategorySlice(
                category = category,
                amount = amount,
                ratio = if (totalExpense > 0L) {
                    amount.toFloat() / totalExpense
                } else {
                    0f
                }
            )
        }
    }.sortedByDescending { it.amount }

    // 标签支出切片（R2 二期）：标签可重叠 —— 一笔打两个标签的账单会**整额**计入两个标签，
    // 因此各标签金额之和可能大于总支出；占比分母仍是总支出（见 TagSlice 的口径说明）。
    val tagAmounts = mutableMapOf<Long, Long>()
    monthRecords
        .filter { it.type == RecordType.EXPENSE }
        .forEach { record ->
            current.recordTags[record.id].orEmpty().forEach { tagId ->
                tagAmounts[tagId] = (tagAmounts[tagId] ?: 0L) + record.amount
            }
        }
    val tagSlices = tagAmounts.mapNotNull { (tagId, amount) ->
        current.tags.firstOrNull { it.id == tagId }?.let { tag ->
            TagSlice(
                tag = tag,
                amount = amount,
                ratio = if (totalExpense > 0L) amount.toFloat() / totalExpense else 0f
            )
        }
    }.sortedByDescending { it.amount }

    val incomeSlices = SummaryCalculator.byCategory(monthRecords, RecordType.INCOME)
        .mapNotNull { (categoryId, amount) ->
            current.categories.firstOrNull { it.id == categoryId }?.let { category ->
                CategorySlice(
                    category = category,
                    amount = amount,
                    ratio = if (totalIncome > 0L) amount.toFloat() / totalIncome else 0f
                )
            }
        }
        .sortedByDescending { it.amount }

    // 大额支出（R2）：判据 = 单笔 ≥ 日均支出 × 3 且 ≥ ¥100；日均支出未知（无记录）时用下限
    val largeThreshold = maxOf(
        LARGE_EXPENSE_MIN_FEN,
        if (totalExpense > 0L && monthRecords.isNotEmpty()) {
            avgDailyExpenseForThreshold(monthRecords, totalExpense, current.month) * LARGE_EXPENSE_DAILY_MULTIPLE
        } else {
            LARGE_EXPENSE_MIN_FEN
        }
    )
    val expenseRecords = monthRecords.filter { it.type == RecordType.EXPENSE }
    val largeRecords = expenseRecords.filter { it.amount >= largeThreshold }
    val topExpenseRecords = expenseRecords.sortedByDescending { it.amount }.take(TOP_EXPENSE_COUNT)

    val dailyTrend = SummaryCalculator.dailyTrendForMonth(monthRecords, RecordType.EXPENSE, current.month, zone)
    val incomeDailyTrend = SummaryCalculator.dailyTrendForMonth(monthRecords, RecordType.INCOME, current.month, zone)

    val recordCount = monthRecords.count { it.type == RecordType.EXPENSE }
    val incomeRecordCount = monthRecords.count { it.type == RecordType.INCOME }
    val avgDailyExpense = if (recordCount > 0) totalExpense / current.month.lengthOfMonth() else 0L
    val avgDailyIncome = if (incomeRecordCount > 0) totalIncome / current.month.lengthOfMonth() else 0L

    // 消费上限的「超支天数」：当天支出与 spentInRange **同源**（EXPENSE、遵守账户范围），
    // 只统计消费预算目标；日均上限见 GoalCalculator.dailyCap
    val budgetRows = current.goals
        .filter { it.kind == GoalKind.SPEND_CAP }
        .mapNotNull { goal ->
            val stat = GoalCalculator.overCapDays(goal, monthRecords, current.accounts, current.month, zone)
            val cap = stat.cap ?: return@mapNotNull null
            BudgetOverCapRow(
                goal = goal,
                cap = cap,
                days = stat.days,
                amounts = stat.amounts,
                longestStreak = stat.longestStreak,
                // 本周期已用 / 额度（R2）：按目标自己的周期窗口算，与目标页 / 首页同一口径
                spent = GoalCalculator.spent(goal, monthRecords, current.accounts, today, zone),
                limit = goal.targetAmount?.takeIf { it > 0L }
            )
        }

    val lastMonthRange = SummaryCalculator.monthRange(current.month.minusMonths(1), zone)
    // 环比基数同样受筛选（R2）：否则会出现「本期按筛选、上期全量」的口径分裂
    val lastMonthExpense = current.allRecords
        .filter {
            it.type == RecordType.EXPENSE &&
                lastMonthRange.contains(it.recordTime) &&
                // 标签维度同样要作用在上月基数上，否则会出现「本期按标签筛、上期全量」的口径分裂
                current.filter.matches(it, current.recordTags)
        }
        .sumOf { it.amount }
    val lastMonthRecords = current.allRecords
        .filter { lastMonthRange.contains(it.recordTime) && current.filter.matches(it, current.recordTags) }
    val lastMonthIncome = lastMonthRecords
        .filter { it.type == RecordType.INCOME }
        .sumOf { it.amount }
    val lastMonthRecordCount = lastMonthRecords.count { it.type == RecordType.EXPENSE }
    val lastMonthIncomeRecordCount = lastMonthRecords.count { it.type == RecordType.INCOME }
    val momChangeRatio = if (lastMonthExpense > 0L) {
        (totalExpense - lastMonthExpense).toFloat() / lastMonthExpense
    } else {
        null
    }
    val momIncomeChangeRatio = if (lastMonthIncome > 0L) {
        (totalIncome - lastMonthIncome).toFloat() / lastMonthIncome
    } else {
        null
    }

    return current.copy(
        filteredMonthRecords = monthRecords.sortedByDescending { it.recordTime },
        totalExpense = totalExpense,
        totalIncome = totalIncome,
        slices = slices,
        tagSlices = tagSlices,
        incomeSlices = incomeSlices,
        accountDonut = accountDonut,
        unassignedAccountAmount = unassignedAccountAmount,
        dailyTrend = dailyTrend,
        incomeDailyTrend = incomeDailyTrend,
        topCategory = slices.firstOrNull(),
        topIncomeCategory = incomeSlices.firstOrNull(),
        maxDay = dailyTrend.filter { pair -> pair.second > 0L }
            .maxByOrNull { pair -> pair.second },
        recordCount = recordCount,
        incomeRecordCount = incomeRecordCount,
        avgDailyExpense = avgDailyExpense,
        avgDailyIncome = avgDailyIncome,
        lastMonthExpense = lastMonthRecords.filter { it.type == RecordType.EXPENSE }.sumOf { it.amount },
        lastMonthIncome = lastMonthIncome,
        lastMonthRecordCount = lastMonthRecordCount,
        lastMonthIncomeRecordCount = lastMonthIncomeRecordCount,
        momChangeRatio = momChangeRatio,
        momIncomeChangeRatio = momIncomeChangeRatio,
        budgetRows = budgetRows,
        topExpenseRecords = topExpenseRecords,
        weeklyTrend = buildWeeklyTrend(monthRecords, current.month, zone),
        avgWeeklyExpense = if (recordCount > 0 && monthWeekCount(current.month) > 0) {
            totalExpense / monthWeekCount(current.month)
        } else {
            0L
        },
        insights = buildInsights(
            slices = slices,
            totalExpense = totalExpense,
            momChangeRatio = momChangeRatio,
            largeRecords = largeRecords,
            maxDay = dailyTrend.filter { it.second > 0L }.maxByOrNull { it.second },
            topIncomeCategory = incomeSlices.firstOrNull(),
            recordCount = recordCount,
            avgDailyExpense = avgDailyExpense
        )
    )
}

/** 「大额支出」判据（分）：单笔 ≥ 日均支出的 [LARGE_EXPENSE_DAILY_MULTIPLE] 倍，且不低于该下限 */
private const val LARGE_EXPENSE_DAILY_MULTIPLE = 3
private const val LARGE_EXPENSE_MIN_FEN = 10_000L

/**
 * 本月洞察（2026-10-17 批次 29 / R2）：**纯函数**，最多 5 条、最少 1 条，风险项与普通项分开。
 *
 * 口径全部来自已算好的聚合结果，不在这里重新过滤账单；「大额」的判据写死在常量里并随文档说明，
 * 避免出现「界面说大额、却说不清为什么」的口径黑箱。
 */
internal fun buildInsights(
    slices: List<CategorySlice>,
    totalExpense: Long,
    momChangeRatio: Float?,
    largeRecords: List<Record>,
    maxDay: Pair<LocalDate, Long>?,
    topIncomeCategory: CategorySlice?,
    recordCount: Int,
    avgDailyExpense: Long
): List<StatisticsInsight> = buildList {
    slices.firstOrNull()?.let { top ->
        add(
            StatisticsInsight(
                "支出最多：" + top.category.name + " ¥" + Formatters.formatAmount(top.amount) +
                    "（占 " + String.format(Locale.CHINA, "%.1f%%", top.ratio * 100) + "）"
            )
        )
    }
    momChangeRatio?.let { ratio ->
        val percent = String.format(Locale.CHINA, "%.1f%%", kotlin.math.abs(ratio) * 100)
        add(
            StatisticsInsight(
                text = if (ratio > 0f) "较上月支出增加 $percent" else "较上月支出减少 $percent",
                // 涨幅 ≥ 30% 视为需要留意的风险（阈值写死在常量，界面不另算）
                risk = ratio >= MOM_RISK_THRESHOLD
            )
        )
    }
    if (largeRecords.isNotEmpty()) {
        val largest = largeRecords.maxByOrNull { it.amount }!!
        add(
            StatisticsInsight(
                text = "大额消费 " + largeRecords.size + " 笔（单笔 ≥ 日均 " + LARGE_EXPENSE_DAILY_MULTIPLE +
                    " 倍）：最大 ¥" + Formatters.formatAmount(largest.amount) +
                    " · " + Formatters.formatDate(largest.recordTime),
                risk = true
            )
        )
    }
    maxDay?.let { (date, amount) ->
        add(
            StatisticsInsight(
                "单日最高支出：" + Formatters.formatDate(date) + " ¥" + Formatters.formatAmount(amount)
            )
        )
    }
    topIncomeCategory?.let { top ->
        add(
            StatisticsInsight(
                "收入最多：" + top.category.name + " ¥" + Formatters.formatAmount(top.amount)
            )
        )
    }
    if (isEmpty() && (recordCount > 0 || totalExpense > 0L)) {
        add(StatisticsInsight("本月暂无支出分类数据"))
    }
}

/** 「较上月涨幅」达到该阈值即标记为风险提示 */
private const val MOM_RISK_THRESHOLD = 0.3f
