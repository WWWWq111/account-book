package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 时间范围（左闭右开），用于按日/月等窗口过滤记录。
 */
data class DateRange(val start: Instant, val endExclusive: Instant) {
    fun contains(instant: Instant): Boolean = instant >= start && instant < endExclusive
}

/**
 * 账单汇总计算，全部基于整型分计算，避免浮点误差。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：信贷周期模型（出账日 / 还款日 / 本期 / 次期 /
 * 逾期 / 期初基数 / 分期归期）整体下线，信用只剩一个口径——**剩余待还 = accounts.balance**
 * （[creditOutstanding]）。本对象只保留与信用周期无关的收支 / 占比 / 趋势聚合。
 */
object SummaryCalculator {

    fun monthRange(yearMonth: YearMonth, zone: ZoneId = ZoneId.systemDefault()): DateRange {
        val start = yearMonth.atDay(1).atStartOfDay(zone).toInstant()
        val end = yearMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant()
        return DateRange(start, end)
    }

    fun sumExpense(records: List<Record>): Long =
        records.sumOf { if (it.type == RecordType.EXPENSE) it.amount else 0L }

    /** 按分类聚合指定类型的金额，返回 categoryId -> amount。 */
    fun byCategory(records: List<Record>, type: RecordType): Map<Long, Long> =
        records
            .filter { it.type == type }
            .groupBy { it.categoryId }
            .mapValues { (_, list) -> list.sumOf { it.amount } }

    /** 按账户聚合指定类型的金额，返回 accountId -> amount；未选账户（null）不计入。 */
    fun byAccount(records: List<Record>, type: RecordType): Map<Long, Long> =
        records
            .filter { it.type == type && it.accountId != null }
            .groupBy { it.accountId!! }
            .mapValues { (_, list) -> list.sumOf { it.amount } }

    /**
     * 信用账户的**剩余待还**（2026-09-24 批次 17 起为唯一信用口径）。
     *
     * 待还直接取用户维护的 `balance`：记支出时按金额累加（走 [BalanceDelta]）、还款时扣减，
     * 也可以由用户在「设置待还」里手动维护。**不做任何周期派生**——没有本期 / 次期 / 应还 /
     * 逾期 / 期初基数，也不参与统计与快照。未激活（`balance == null`）按 0 处理。
     *
     * 原名 `simplifiedCreditDue`（批次 14 的「简化模式」读侧分支）；批次 17 把简化升为唯一口径，
     * 因此去掉带相对意味的「simplified」。
     */
    fun creditOutstanding(balance: Long?): Long = (balance ?: 0L).coerceAtLeast(0L)

    // 2026-10-17 批次 30：`accountRollup` 与 `SubAccountSlice` / `ParentAccountSlice` 已删除——
    // 统计页账户占比改为**按子账户直列**（C1），父级聚合与「展开子账户」不再有调用方。
    // 需要父级汇总时请直接用 `byAccount` + `accounts` 在调用侧算，别再复活这套中间结构。

    /**
     * 指定月份逐日趋势。
     *
     * 2026-09-24 复核：原先的 `dailyTrend`（近 N 天、以系统当天为最后一天）已删除——
     * main 侧零调用（唯一使用者是它自己的单测），趋势图只用本函数按显式月份算。
     */
    fun dailyTrendForMonth(
        records: List<Record>,
        type: RecordType,
        month: YearMonth,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<Pair<LocalDate, Long>> {
        val start = month.atDay(1)
        val end = month.atEndOfMonth()
        return trendForRange(records, type, start, end, zone)
    }

    private fun trendForRange(
        records: List<Record>,
        type: RecordType,
        start: LocalDate,
        end: LocalDate,
        zone: ZoneId
    ): List<Pair<LocalDate, Long>> {
        val buckets = LinkedHashMap<LocalDate, Long>()
        var date = start
        while (!date.isAfter(end)) {
            buckets[date] = 0L
            date = date.plusDays(1)
        }
        records
            .filter { it.type == type }
            .forEach { record ->
                val localDate = record.recordTime.atZone(zone).toLocalDate()
                if (!localDate.isBefore(start) && !localDate.isAfter(end)) {
                    buckets[localDate] = buckets.getOrDefault(localDate, 0L) + record.amount
                }
            }
        return buckets.toList()
    }
}
