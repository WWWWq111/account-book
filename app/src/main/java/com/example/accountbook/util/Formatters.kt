package com.example.accountbook.util

import com.example.accountbook.domain.model.RecordType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Formatters {

    private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    private val monthFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月", Locale.CHINA)

    /** 周一…周日（固定中文短格式，不依赖系统 Locale / CLDR 版本的 "EEE" 输出） */
    private val weekdayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    /**
     * 分 → **展示用**元字符串（带千分位分隔），如 1250 -> "12.5"，1256 -> "12.56"，
     * 123456 -> "1,234.56"，120000 -> "1,200"（整数金额不带小数，沿用既有规则）。
     *
     * 2026-09-12 C8：金额显示加千分位。本函数**只用于界面展示**，不参与任何解析、
     * 比较或导出；导出到 JSON 一律用分值 `Long`（见 `data/backup/BackupManager.kt`
     * 的 `amount.toString()`，它不引用本函数），输入框回显走 [formatAmountForInput]。
     * 负值按 `-1,234.56` 输出（调用方大多先取绝对值再自己拼负号，此处不做符号判断）。
     */
    fun formatAmount(fen: Long): String = when {
        // 整元：不带小数（既有规则），只加千分位 → 120000 -> "1,200"
        fen % 100L == 0L -> String.format(Locale.US, "%,d", fen / 100L)
        // 只有一位角：**沿用既有的尾随零裁剪**，不能在加千分位时顺手把小数的零补回来 → 1250 -> "12.5"
        fen % 10L == 0L -> String.format(Locale.US, "%,.1f", fen / 100.0)
        // 有分：两位小数 → 1256 -> "12.56"、1205 -> "12.05"
        else -> String.format(Locale.US, "%,.2f", fen / 100.0)
    }

    /** 支出金额（带负号）："-¥12.5" */
    fun formatSignedAmount(fen: Long): String = "-¥${formatAmount(fen)}"

    /**
     * 指标卡专用的**紧凑金额**（2026-10-17 批次 30 / A2）：只有「整数位 ≥ 8 位」才缩写，
     * 平时与 [formatAmount] 逐字一致 —— 缩写只用来兜底超大数，不让它把指标列挤爆。
     *
     * - ≥ 1 亿元（1e10 分）：`¥1.23亿`
     * - ≥ 1 万元（1e6 分）且 < 1 亿：`¥1234.5万`
     * - 其余：原样 `¥1,234.56`
     *
     * **只影响展示**，不参与任何解析/比较/导出；需要精确值的地方（详情弹窗、导出）仍用 [formatAmount]。
     */
    fun formatCompactAmount(fen: Long): String {
        val abs = if (fen < 0L) -fen else fen
        val sign = if (fen < 0L) "-" else ""
        // 1 万元 = 1_000_000 分；1 亿元 = 10_000_000_000 分
        return when {
            abs >= 10_000_000_000L -> sign + "¥" +
                java.math.BigDecimal(abs)
                    .divide(java.math.BigDecimal(10_000_000_000L), 2, java.math.RoundingMode.HALF_UP)
                    .stripTrailingZeros().toPlainString() + "亿"
            abs >= 1_000_000_000L -> sign + "¥" +   // 1e9 分 = 1000 万元，整数位已 8 位
                java.math.BigDecimal(abs)
                    .divide(java.math.BigDecimal(1_000_000L), 2, java.math.RoundingMode.HALF_UP)
                    .stripTrailingZeros().toPlainString() + "万"
            else -> sign + "¥" + formatAmount(abs)
        }
    }

    /** 收入金额（带正号，展示为绿色）："+¥12.5" */
    fun formatPlusAmount(fen: Long): String = "+¥${formatAmount(fen)}"

    /**
     * 编辑时回显金额输入框：分 -> 元（**不带千分位**）。
     *
     * 2026-09-12 C8：输入框回显不能带逗号——该字符串会被 `Formatters.parseAmountToFen`
     * 与 `Formatters.sanitizeAmountInput` 按「纯数字 + 最多一个小数点」处理，逗号既进不了
     * 解析正则（`^\d{1,8}(\.\d{0,2})?$`），又会被输入过滤器直接丢弃；一旦回显带逗号，
     * 用户「打开编辑页再点保存」就会因解析失败而保存不了（静默丢金额）。
     * 因此这里与展示用的 [formatAmount] 分开，**不加千分位**，规则保持不变。
     */
    fun formatAmountForInput(fen: Long): String {
        val yuan = fen / 100.0
        return if (fen % 100L == 0L) {
            String.format(Locale.US, "%.0f", yuan)
        } else {
            String.format(Locale.US, "%.2f", yuan)
        }
    }

    /** 解析元字符串 -> 分，非法输入返回 null */
    fun parseAmountToFen(text: String): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed == ".") return null
        val regex = Regex("^\\d{1,8}(\\.\\d{0,2})?$")
        if (!regex.matches(trimmed)) return null
        val parts = trimmed.split(".")
        val yuan = parts[0].toLongOrNull() ?: return null
        val fen = parts.getOrNull(1)?.padEnd(2, '0')?.toLongOrNull() ?: 0L
        return yuan * 100 + fen
    }

    /**
     * 分期费率（百分数文本，如 "2.5"）→ 总利息（分，四舍五入到分）。
     * 空/非法/非正数视为 0（免息）；费率上限 100%。
     */
    fun parseRateToFeeFen(principalFen: Long, rateText: String): Long {
        val trimmed = rateText.trim()
        if (trimmed.isEmpty()) return 0L
        val parts = trimmed.split(".")
        val intPart = parts[0].toLongOrNull() ?: return 0L
        val decPart = parts.getOrNull(1)?.take(2)?.padEnd(2, '0')?.toLongOrNull() ?: 0L
        // 费率以「万分之一」为单位参与整数运算：2.5% → 250/10000
        val rateBp = intPart * 100 + decPart
        if (rateBp <= 0L) return 0L
        val capped = rateBp.coerceAtMost(10000L)
        return (principalFen * capped + 5000L) / 10000L
    }

    /** 金额输入过滤：仅保留数字与一个小数点，最多两位小数（上限 8 位整数，与解析正则一致） */
    fun sanitizeAmountInput(raw: String): String = sanitizeDecimalInput(raw, maxIntDigits = 8, maxDecimals = 2)

    /**
     * 小数输入过滤（金额 / 费率共用）：只保留数字与**一个**小数点、限制整数位与小数位。
     * 例：`2.5.3` → `2.53`、`1234.567` → `1234.56`（费率整数位 3 位，费率上限 100%）。
     */
    fun sanitizeDecimalInput(raw: String, maxIntDigits: Int, maxDecimals: Int): String {
        // 全角先归一成半角（２０２６-０９-１１ 排查修复）：此前用 `Char.isDigit` 会**保留**全角数字，
        // 而解析正则只认 ASCII → 输入框里明明是数字却「保存按钮灰、零提示」；
        // 全角小数点「．」既非 isDigit 又不等于 '.'，会被直接丢弃 → 「1．5」静默变成 15 元。
        val normalized = raw.map { ch ->
            when {
                ch in '０'..'９' -> '0' + (ch - '０')
                ch == '．' || ch == '。' -> '.'
                else -> ch
            }
        }.joinToString("")
        val result = normalized.filter { it in '0'..'9' || it == '.' }
        val firstDot = result.indexOf('.')
        if (firstDot < 0) return result.take(maxIntDigits)
        val before = result.substring(0, firstDot).take(maxIntDigits)
        val after = result.substring(firstDot + 1).replace(".", "").take(maxDecimals)
        return if (after.isEmpty()) "$before." else "$before.$after"
    }

    /** 解析费率输入（%）：非法返回 null，供界面做「超限就地提示」用 */
    fun parseRateInput(rateText: String): Double? = rateText.trim().toDoubleOrNull()

    /**
     * 下载速度展示（2026-10-17 批次 29 / R3）：字节/秒 → "850.0 KB/s" / "1.2 MB/s"。
     *
     * 只用于界面展示，不参与任何计算；<1 KB 按 KB 展示，不显示 B/s（本应用 APK 只有 MB 级，
     * 出现 B/s 只意味着网络极慢，给一个能看懂的 KB 值更有用）。
     */
    fun formatSpeed(bytesPerSecond: Long): String {
        if (bytesPerSecond <= 0L) return "0 KB/s"
        val kb = bytesPerSecond / 1024.0
        return if (kb < 1024.0) String.format(Locale.US, "%.1f KB/s", kb)
        else String.format(Locale.US, "%.1f MB/s", kb / 1024.0)
    }

    fun formatDateTime(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        dateTimeFormatter.format(instant.atZone(zone))

    fun formatDate(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        dateFormatter.format(instant.atZone(zone))

    fun formatDate(date: LocalDate): String = dateFormatter.format(date)

    /** 日期对应的中文周几，如周一 / 周日 */
    fun formatWeekday(date: LocalDate): String = weekdayNames[date.dayOfWeek.value - 1]

    fun formatTime(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        timeFormatter.format(instant.atZone(zone))

    fun formatMonth(yearMonth: YearMonth): String = monthFormatter.format(yearMonth)
}
