package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 可读报表生成（2026-11-27 批次 37 / A1）。
 *
 * 用途：给用户一份**能直接看 / 能打印成 PDF** 的月度或区间报表，和 JSON 备份互不影响——
 * 备份是给应用自己恢复用的，报表是给人看的，因此这里只做只读聚合，**不写库、不改任何金额**。
 *
 * 口径（与统计页 / 首页一致，全域统一，不许另立一套）：
 * - 支出 = `type == EXPENSE` 的金额之和（转账不计入支出，也不算收入）；
 * - 收入 = `type == INCOME` 的金额之和；
 * - 结余 = 收入 − 支出；
 * - 分类占比只统计**支出**，分母是所选区间的支出合计；分类已删除时归入「已删除分类」，
 *   不会静默丢掉金额。
 *
 * 时间窗口是左闭右开（[DateRange]），由调用方按本地日期换算出 Instant，避免跨时区边界抖动。
 * 纯 Kotlin（无 Android 依赖），可在任何 JVM 上生成同样的 HTML。
 */
object ReportBuilder {

    /** 报表输入：区间 + 全量分类 / 账户（用于把 id 换成可读名称）+ 区间内账单 */
    data class Report(
        val start: LocalDate,
        val endInclusive: LocalDate,
        val records: List<Record>,
        val categories: List<Category>,
        val accounts: List<Account>,
        val generatedAt: Instant = Instant.now(),
        val zone: ZoneId = ZoneId.systemDefault(),
        /**
         * 所选区间内**未计入**报表的暂存账单条数（2026-12-03 批次 39 / R5）。
         *
         * 暂存账单从未入账，因此不参与任何金额汇总；但必须在报表里说明它们存在，
         * 否则用户会以为「这段时间的账全在这儿了」——属于静默遗漏。
         */
        val suspendedNotCounted: Int = 0
    )

    /** 支出分类占比切片；[sharePermille] 为千分比整数（避免浮点误差，展示时再换算成一位小数） */
    data class CategorySlice(val name: String, val amount: Long, val sharePermille: Long)

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val GENERATED_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /**
     * 生成完整 HTML（UTF-8 文本，单文件自包含：样式内联，无外部资源、无脚本）。
     *
     * 之所以选 HTML 而不是 XLSX：本机离线 Gradle 缓存没有任何表格库（Apache POI 不可得），
     * 而 HTML 零依赖、系统浏览器与打印（另存为 PDF）都能直接打开。
     */
    fun buildHtml(report: Report): String {
        val expenseRecords = report.records.filter { it.type == RecordType.EXPENSE }
        val incomeRecords = report.records.filter { it.type == RecordType.INCOME }
        val totalExpense = expenseRecords.sumOf { it.amount }
        val totalIncome = incomeRecords.sumOf { it.amount }
        val balance = totalIncome - totalExpense
        val slices = categorySlices(expenseRecords, report.categories, totalExpense)
        val categoryNameById = report.categories.associate { it.id to it.name }
        val accountLabelById = accountLabels(report.accounts)
        val title = reportTitle(report.start, report.endInclusive)

        return buildString {
            appendLine("<!DOCTYPE html>")
            appendLine("<html lang=\"zh-CN\">")
            appendLine("<head>")
            appendLine("<meta charset=\"utf-8\">")
            appendLine("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
            appendLine("<title>记账报表 · ${escape(title)}</title>")
            appendLine("<style>")
            appendLine(HTML_STYLE)
            appendLine("</style>")
            appendLine("</head>")
            appendLine("<body>")
            appendLine("<h1>记账报表</h1>")
            appendLine("<p class=\"meta\">期间：${escape(report.start.format(DATE_FORMAT))} 至 ${escape(report.endInclusive.format(DATE_FORMAT))}（含首尾两天）</p>")
            appendLine("<p class=\"meta\">生成时间：${escape(report.generatedAt.atZone(report.zone).format(GENERATED_FORMAT))}</p>")
            appendLine("<p class=\"meta\">共 ${report.records.size} 条账单（支出 ${expenseRecords.size} 条、收入 ${incomeRecords.size} 条、转账 ${report.records.size - expenseRecords.size - incomeRecords.size} 条）</p>")

            appendLine("<h2>汇总</h2>")
            appendLine("<table class=\"summary\">")
            appendLine("<tr><th>收入</th><th>支出</th><th>结余</th></tr>")
            appendLine("<tr><td class=\"income\">${yuan(totalIncome)}</td><td class=\"expense\">${yuan(totalExpense)}</td><td>${yuan(balance)}</td></tr>")
            appendLine("</table>")
            appendLine("<p class=\"note\">口径：支出只算支出账单（转账不计入支出、也不算收入）；结余 = 收入 − 支出。金额单位：元。</p>")

            appendLine("<h2>支出分类占比</h2>")
            if (slices.isEmpty()) {
                appendLine("<p class=\"empty\">所选区间没有支出账单。</p>")
            } else {
                appendLine("<table class=\"slices\">")
                appendLine("<tr><th>分类</th><th class=\"num\">金额（元）</th><th class=\"num\">占比</th></tr>")
                slices.forEach { slice ->
                    appendLine(
                        "<tr><td>${escape(slice.name)}</td>" +
                            "<td class=\"num\">${yuan(slice.amount)}</td>" +
                            "<td class=\"num\">${percentText(slice.sharePermille)}</td></tr>"
                    )
                }
                appendLine("<tr class=\"total\"><td>合计</td><td class=\"num\">${yuan(totalExpense)}</td><td class=\"num\">100.0%</td></tr>")
                appendLine("</table>")
            }

            appendLine("<h2>明细</h2>")
            if (report.records.isEmpty()) {
                appendLine("<p class=\"empty\">所选区间没有账单。</p>")
            } else {
                appendLine("<table class=\"detail\">")
                appendLine("<tr><th>日期</th><th>类型</th><th>分类</th><th>账户</th><th>备注</th><th class=\"num\">金额（元）</th></tr>")
                report.records.sortedWith(compareBy({ it.recordTime }, { it.id })).forEach { record ->
                    val typeText = record.type.displayName
                    val categoryText = categoryNameById[record.categoryId] ?: "已删除分类"
                    val accountText = accountText(record, accountLabelById)
                    val remarkText = record.remark?.trim().orEmpty().ifBlank { "—" }
                    val amountCell = when (record.type) {
                        RecordType.EXPENSE -> "-" + yuan(record.amount)
                        RecordType.INCOME -> "+" + yuan(record.amount)
                        RecordType.TRANSFER -> yuan(record.amount)
                    }
                    appendLine(
                        "<tr><td>${escape(record.recordTime.atZone(report.zone).format(TIME_FORMAT))}</td>" +
                            "<td>${escape(typeText)}</td><td>${escape(categoryText)}</td>" +
                            "<td>${escape(accountText)}</td><td>${escape(remarkText)}</td>" +
                            "<td class=\"num\">${escape(amountCell)}</td></tr>"
                    )
                }
                appendLine("</table>")
            }

            if (report.suspendedNotCounted > 0) {
                appendLine("<p class=\"note\">另有 ${report.suspendedNotCounted} 条暂存账单未计入（它们还没入账，不参与上面的汇总与占比）。</p>")
            }

            appendLine("<p class=\"footer\">由「记账本」导出。报表只读生成，不影响任何账目与余额；需要可恢复的完整备份请用「导出（JSON）」。</p>")
            appendLine("</body>")
            appendLine("</html>")
        }
    }

    /** 支出按分类聚合，金额降序；占比为千分比整数（四舍五入） */
    fun categorySlices(
        expenseRecords: List<Record>,
        categories: List<Category>,
        totalExpense: Long
    ): List<CategorySlice> {
        if (expenseRecords.isEmpty()) return emptyList()
        val nameById = categories.associate { it.id to it.name }
        return expenseRecords
            .groupBy { it.categoryId }
            .map { (categoryId, list) ->
                val amount = list.sumOf { it.amount }
                val share = if (totalExpense <= 0L) 0L else (amount * 1000 + totalExpense / 2) / totalExpense
                CategorySlice(nameById[categoryId] ?: "已删除分类", amount, share)
            }
            .sortedWith(compareByDescending<CategorySlice> { it.amount }.thenBy { it.name })
    }

    /** 标题：整月写成「2026 年 11 月」，其它区间写成「2026-11-01 至 2026-11-15」 */
    fun reportTitle(start: LocalDate, endInclusive: LocalDate): String {
        val month = YearMonth.from(start)
        return if (start == month.atDay(1) && endInclusive == month.atEndOfMonth()) {
            "${month.year} 年 ${month.monthValue} 月"
        } else {
            "${start.format(DATE_FORMAT)} 至 ${endInclusive.format(DATE_FORMAT)}"
        }
    }

    /** 账户展示名：子账户写成「父账户 / 子账户」，未知账户写「未指定账户」 */
    fun accountLabels(accounts: List<Account>): Map<Long, String> {
        val byId = accounts.associateBy { it.id }
        return accounts.associate { account ->
            val parentName = account.parentId?.let { byId[it]?.name }
            account.id to if (parentName.isNullOrBlank()) account.name else "$parentName / ${account.name}"
        }
    }

    private fun accountText(record: Record, labels: Map<Long, String>): String = when (record.type) {
        RecordType.TRANSFER -> {
            val from = record.accountId?.let { labels[it] } ?: "未指定账户"
            val to = record.toAccountId?.let { labels[it] } ?: "未指定账户"
            "$from → $to"
        }
        else -> record.accountId?.let { labels[it] } ?: "未指定账户"
    }

    /** 分 → 「1,234.50」式的元文本（纯整数运算，避免浮点误差与区域设置差异） */
    fun yuan(cents: Long): String {
        val negative = cents < 0
        val abs = if (negative) -cents else cents
        val whole = abs / 100
        val fraction = abs % 100
        val fractionText = if (fraction < 10) "0$fraction" else "$fraction"
        return (if (negative) "-" else "") + groupThousands(whole) + "." + fractionText
    }

    private fun groupThousands(value: Long): String {
        val raw = value.toString()
        if (raw.length <= 3) return raw
        val builder = StringBuilder()
        var count = 0
        for (index in raw.indices.reversed()) {
            if (count == 3) {
                builder.append(',')
                count = 0
            }
            builder.append(raw[index])
            count++
        }
        return builder.reverse().toString()
    }

    private fun percentText(sharePermille: Long): String {
        val whole = sharePermille / 10
        val fraction = sharePermille % 10
        return "$whole.${fraction}%"
    }

    private fun escape(value: String): String = buildString(value.length + 16) {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '\"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    private val HTML_STYLE = """
        body { font-family: -apple-system, "Segoe UI", "Microsoft YaHei", sans-serif; margin: 24px; color: #1f1f1f; }
        h1 { font-size: 22px; margin: 0 0 8px; }
        h2 { font-size: 17px; margin: 28px 0 8px; border-left: 4px solid #3f6ef0; padding-left: 8px; }
        p.meta { margin: 2px 0; color: #555; font-size: 13px; }
        p.note { margin: 6px 0 0; color: #666; font-size: 12px; }
        p.empty { color: #666; font-size: 13px; }
        p.footer { margin-top: 32px; color: #888; font-size: 12px; }
        table { border-collapse: collapse; width: 100%; font-size: 13px; }
        th, td { border: 1px solid #d8d8d8; padding: 6px 8px; text-align: left; vertical-align: top; }
        th { background: #f4f4f4; font-weight: 600; }
        td.num, th.num { text-align: right; white-space: nowrap; }
        table.summary td { font-size: 18px; font-weight: 600; }
        td.income { color: #1b7f3b; }
        td.expense { color: #c62828; }
        tr.total td { background: #fafafa; font-weight: 600; }
        @media print { body { margin: 0; } h2 { break-after: avoid; } }
    """.trimIndent()
}
