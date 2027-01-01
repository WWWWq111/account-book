package com.example.accountbook.data.network

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** DeepSeek 计费时段（2026-09-18 批次 12）：高峰 / 空闲 */
enum class DeepSeekPeriod { PEAK, OFF_PEAK }

/** 同一模型同一计价项在空闲 / 高峰两个时段的单价（单位：分 / 百万 tokens） */
data class DeepSeekPriceFen(val offPeak: Long, val peak: Long) {
    fun at(period: DeepSeekPeriod): Long = if (period == DeepSeekPeriod.PEAK) peak else offPeak
}

/** 一个模型的峰谷单价（展示用，**不参与任何账目金额计算**） */
data class DeepSeekModelPricing(
    val model: String,
    val cacheHitInput: DeepSeekPriceFen,
    val cacheMissInput: DeepSeekPriceFen,
    val output: DeepSeekPriceFen
)

/** 一个高峰时间窗（北京时间，左闭右开） */
data class PeakWindow(val start: LocalTime, val end: LocalTime) {
    fun contains(time: LocalTime): Boolean = !time.isBefore(start) && time.isBefore(end)
}

/** 一段法定节假日放假区间（闭区间；来源：国务院办公厅节假日安排通知） */
data class HolidayRange(val name: String, val start: LocalDate, val end: LocalDate) {
    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)
}

/**
 * 计费口径数据（2026-10-06 追加）。
 *
 * 数据来源 = `assets/deepseek_pricing.json`（随包内置，可被远端同名 JSON 覆盖）：
 * **单价、高峰窗口、法定节假日一律不再写死在 Kotlin 里**，改价 / 换年只改数据文件。
 *
 * [fallbackReason] 非空表示「assets 读取或解析失败，当前展示的是内置兜底值」——
 * 绝不静默：弹窗会把失败原因与「可能已过期」明确写出来（金额与口径类硬规则第 ④ 条）。
 */
data class DeepSeekPricingData(
    val sourceTitle: String,
    val sourceUrl: String,
    val fetchedAt: String,
    /** 官方口径原文（展示在弹窗的叹号里）——同样来自数据文件，不在 Kotlin 里重复一份 */
    val peakRuleText: String,
    val holidaySourceTitle: String,
    val holidaySourceUrl: String,
    val peakWindows: List<PeakWindow>,
    val holidays: List<HolidayRange>,
    val models: List<DeepSeekModelPricing>,
    val fallbackReason: String? = null
) {
    val isFallback: Boolean get() = fallbackReason != null

    /** 该日期落在哪一段法定节假日里（不在任何一段返回 null） */
    fun holidayAt(date: LocalDate): HolidayRange? = holidays.firstOrNull { it.contains(date) }
}

/**
 * DeepSeek 峰谷时段判定与单价展示（**纯函数，无网络、无 Android 依赖**）。
 *
 * 官方口径（2026 版定价页脚注 ②，逐字）：
 * 「空闲时段价格为高峰时段价格的一半。北京时间周一至周五（**不含中国法定节假日**）9:00 - 12:00、
 * 14:00 - 18:00 为高峰时段；其余时段，**包括周末及中国法定节假日全天均为空闲时段**。」
 *
 * 边界口径（D6，左闭右开）：`[09:00,12:00)`、`[14:00,18:00)`。
 *
 * **时段判定必须按北京时间**，不能用设备本地时区：设备时区改动 / 出行都不应改变计费判断。
 *
 * 注意（2026-10-06）：官方口径对**调休补班的周末**没有例外——补班日都是周六 / 周日，
 * 仍按「周末全天空闲」判定，因此只需要「法定节假日放假区间」，**不需要补班表**。
 */
object DeepSeekPricing {

    /** 官方计费时区：北京时间。判定与展示都只用它 */
    val BILLING_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    /**
     * 兜底数据的失败说明前缀（assets 正常情况下一定可读，走到这里说明包有问题）。
     */
    fun fallback(reason: String): DeepSeekPricingData = DeepSeekPricingData(
        sourceTitle = "内置兜底数据（不含单价与节假日）",
        sourceUrl = OFFICIAL_PRICING_URL,
        fetchedAt = "",
        peakRuleText = "高峰时段：北京时间周一至周五（不含中国法定节假日）09:00–12:00、14:00–18:00；" +
            "其余时段（包括周末及中国法定节假日全天）为空闲时段，空闲价 = 高峰价的一半。",
        holidaySourceTitle = "",
        holidaySourceUrl = "",
        peakWindows = listOf(
            PeakWindow(LocalTime.of(9, 0), LocalTime.of(12, 0)),
            PeakWindow(LocalTime.of(14, 0), LocalTime.of(18, 0))
        ),
        // 兜底**故意不带数据**（2026-10-06 sweep / R3）：单价与节假日都不在 Kotlin 里写第二份——
        // 否则一旦 assets 改价就会与兜底分叉，读失败时静默展示过期单价，正是金额口径硬规则④要避免的。
        // 时段窗口属于「规则」而非「数据」，保留（否则连时段判定都做不了）。
        holidays = emptyList(),
        models = emptyList(),
        fallbackReason = reason
    )

    /**
     * 解析计费口径 JSON（2026-10-06 sweep / R2：实现已移到 [DeepSeekPricingJson]）。
     * 入口保持同名同签名，调用点与用例都不用改。
     */
    fun parse(text: String): DeepSeekPricingData? = DeepSeekPricingJson.parse(text)

    fun periodAt(data: DeepSeekPricingData, instant: Instant): DeepSeekPeriod =
        if (isPeak(data, instant.atZone(BILLING_ZONE))) DeepSeekPeriod.PEAK else DeepSeekPeriod.OFF_PEAK

    /**
     * 空闲时段的**成因**（展示用，让用户看得懂「为什么现在是空闲」）：
     * 「国庆节假期」/「周末」/「18:30，非高峰时段」。高峰时段返回 null。
     */
    fun periodReason(data: DeepSeekPricingData, instant: Instant): String? {
        val local = instant.atZone(BILLING_ZONE)
        // 高峰时段没有「成因」可言（不是空闲），必须返回 null —— 否则界面会在高峰时显示「10:00，非高峰时段」
        if (isPeak(data, local)) return null
        val date = local.toLocalDate()
        data.holidayAt(date)?.let { return it.name + "假期" }
        val weekday = date.dayOfWeek
        if (weekday == DayOfWeek.SATURDAY || weekday == DayOfWeek.SUNDAY) return "周末"
        return BEIJING_HM_FORMATTER.format(local) + "，非高峰时段"
    }

    /**
     * 下一次时段切换的时刻（高峰中 → 本段结束；空闲中 → 下一段高峰开始）。
     *
     * **返回可空**（2026-10-06 修正）：上一版只搜 8 天并以 `error(...)` 收尾，加入节假日判定后
     * 春节（9 天）/ 国庆（7 天）连休会把下一个工作日边界顶到 8 天之外 → boundaries 为空 → **直接抛异常崩溃**。
     * 现在搜 [SEARCH_DAYS] 天并允许 null（长时间无切换点时由界面写「待定」，不崩也不静默）。
     */
    fun nextTransitionAt(data: DeepSeekPricingData, instant: Instant): Instant? {
        val now = instant.atZone(BILLING_ZONE)
        val boundaries = mutableListOf<Instant>()
        for (offset in 0..SEARCH_DAYS) {
            val date = now.toLocalDate().plusDays(offset)
            if (isOffDay(data, date)) continue
            data.peakWindows.forEach { window ->
                boundaries += date.atTime(window.start).atZone(BILLING_ZONE).toInstant()
                boundaries += date.atTime(window.end).atZone(BILLING_ZONE).toInstant()
            }
        }
        return boundaries.filter { it.isAfter(instant) }.minOrNull()
    }

    /** 分 → 元（保留两位小数，纯整数运算，避免浮点） */
    fun formatYuan(fen: Long): String = "${fen / 100}.${(fen % 100).toString().padStart(2, '0')}"

    /**
     * 剩余时长（展示用）：≥ 1 天 → `N 天 M 小时`；≥ 1 小时 → `N 小时 M 分`；否则 `N 分`。
     * 负数按 0 处理（调用方传入的都是「距下次切换」的正数）。
     */
    fun formatRemaining(remainingMillis: Long): String {
        val totalMinutes = (remainingMillis / 60_000L).coerceAtLeast(0L)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours >= 24 -> "${hours / 24} 天 ${hours % 24} 小时"
            hours > 0 -> "$hours 小时 $minutes 分"
            else -> "$minutes 分"
        }
    }

    /**
     * 卡片第 6 行文案（2026-12-03 批次 39 / R1）：当前时段 + 距下次切换的剩余时间。
     *
     * 唯一来源：设置页卡片**直接显示这行字符串**，Composable 不再拼文案（判定与口径收敛在一处）。
     * 数据读取失败返回 [PERIOD_LINE_FAILED]，绝不回落到「空闲」——
     * 否则用户会在高峰被按空闲价估算（金额口径硬规则 ④ 不许静默）。
     */
    fun periodLine(data: DeepSeekPricingData, instant: Instant): String {
        if (data.isFallback) return PERIOD_LINE_FAILED
        val period = periodAt(data, instant)
        val target = if (period == DeepSeekPeriod.PEAK) "空闲" else "高峰"
        val reason = periodReason(data, instant)
        val head = if (period == DeepSeekPeriod.PEAK) {
            "当前计费时段：高峰"
        } else {
            "当前计费时段：空闲" + (reason?.let { "（$it）" } ?: "")
        }
        val next = nextTransitionAt(data, instant) ?: return head + " · 切换时间待定"
        val remaining = next.toEpochMilli() - instant.toEpochMilli()
        val tail = if (remaining < REMAINING_UNDER_MINUTE_MILLIS) {
            "还剩不到 1 分钟切到" + target
        } else {
            "还剩 " + formatRemaining(remaining) + "切到" + target
        }
        return head + " · " + tail
    }

    /** 计费数据读取失败时的第 6 行文案（与 [periodLine] 同处定义，界面不再写第二份） */
    const val PERIOD_LINE_FAILED: String = "当前计费时段：读取失败"

    /** 读取失败时卡片上的第二行（错误色）：说明峰谷判断可能不准，不展示来源 / 更新时间全文 */
    const val PERIOD_FAILED_NOTE: String = "计费数据读取失败，峰谷判断可能不准确"

    /** 「还剩不到 1 分钟」的阈值 */
    const val REMAINING_UNDER_MINUTE_MILLIS: Long = 60_000L

    /** 搜索窗口：60 天足以跨过最长的连休（春节 9 天），保证「一定有边界」的前提下不崩 */
    internal const val SEARCH_DAYS: Long = 60L

    internal const val OFFICIAL_PRICING_URL = "https://api-docs.deepseek.com/zh-cn/quick_start/pricing/"

    private val BEIJING_HM_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    private fun isPeak(data: DeepSeekPricingData, local: ZonedDateTime): Boolean {
        if (isOffDay(data, local.toLocalDate())) return false
        val time = local.toLocalTime()
        return data.peakWindows.any { it.contains(time) }
    }

    /** 周六 / 周日 / 法定节假日全天都算「非高峰日」 */
    private fun isOffDay(data: DeepSeekPricingData, date: LocalDate): Boolean {
        val weekday = date.dayOfWeek
        if (weekday == DayOfWeek.SATURDAY || weekday == DayOfWeek.SUNDAY) return true
        return data.holidayAt(date) != null
    }

}

