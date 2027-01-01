package com.example.accountbook.data.backup

import com.example.accountbook.domain.usecase.DateRange
import com.example.accountbook.domain.usecase.SummaryCalculator
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 导出范围（v5.2.0）。
 *
 * 约束（详见 docs/archive/20260910-需求分析.md 2.5）：**范围只裁剪账单（records）**，
 * 分类与账户始终整份导出 —— 否则导入侧会把记录静默挂到本地第一个分类 / 丢失账户关联。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：备份不再有分期计划与出账快照，
 * 范围导出的「孤儿分期」问题随之消失；账户余额仍按**导出时的快照**导出，
 * 导入后它就是该账户当前的剩余待还 / 余额（信用已无期初基数这一拆分口径）。
 */
enum class ExportScope(val label: String) {
    /** 本月收支：当前自然月 */
    CURRENT_MONTH("本月收支"),

    /** 指定月份 */
    MONTH("指定月份"),

    /** 全量：不带时间范围 */
    ALL("全量")
}

/**
 * 导出范围对应的时间区间；[ExportScope.ALL] 返回 null 表示不裁剪。
 *
 * @param scope 导出范围
 * @param month 指定月份（仅 [ExportScope.MONTH] 使用）
 * @param zone 时区（与统计页/账单页窗口一致，默认系统时区）
 */
fun exportRange(
    scope: ExportScope,
    month: YearMonth,
    zone: ZoneId = ZoneId.systemDefault()
): DateRange? = when (scope) {
    ExportScope.ALL -> null
    ExportScope.CURRENT_MONTH -> SummaryCalculator.monthRange(YearMonth.now(zone), zone)
    ExportScope.MONTH -> SummaryCalculator.monthRange(month, zone)
}

/**
 * 导出文件名：带范围便于多次导出区分，如
 * `account_book_20260901-20260930.json`（按月）、`account_book_all_20260910.json`（全量）。
 */
fun exportFileName(
    scope: ExportScope,
    month: YearMonth,
    extension: String,
    today: LocalDate = LocalDate.now()
): String = when (scope) {
    ExportScope.ALL -> "account_book_all_${today.toString().replace("-", "")}.$extension"
    ExportScope.CURRENT_MONTH, ExportScope.MONTH -> {
        val target = if (scope == ExportScope.MONTH) month else YearMonth.from(today)
        val start = target.atDay(1).toString().replace("-", "")
        val end = target.atEndOfMonth().toString().replace("-", "")
        "account_book_${start}-${end}.$extension"
    }
}
