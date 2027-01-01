package com.example.accountbook.data.network

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/**
 * 计费口径 JSON 的解析（2026-10-06 sweep / R2：从 [DeepSeekPricing] 拆出）。
 *
 * 为什么单独一个对象：改 JSON 字段名（数据外置）与改时段规则（法定节假日）本来是两类独立变更，
 * 此前挤在同一个 248 行的 object 里，改一处就容易带着另一处回归。拆分后：
 * - 本对象只管「文本 → [DeepSeekPricingData]」与字段级容错；
 * - [DeepSeekPricing] 保留同名的 `parse` 入口（调用点与用例都不动），另管时段规则与展示格式化。
 *
 * 容错原则不变：缺 `peakWindows` / `models`、或单价非正整数 → 返回 null（由调用方转成兜底 + 失败原因），
 * 绝不静默给一份空口径；缺 `holidays` 允许（次年安排可能还没公布）。
 */
internal object DeepSeekPricingJson {

    /**
     * 解析计费口径 JSON。**容错但不明着放过**：
     * - 缺 `peakWindows` 或 `models`（或单价非正整数）→ 返回 null，由调用方转成兜底 + 失败原因；
     * - 缺 `holidays` 允许（例如次年安排尚未公布），此时按「无节假日」判定。
     */
    fun parse(text: String): DeepSeekPricingData? {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            return null
        }
        val windows = parseWindows(root.optJSONArray("peakWindows"))
        val models = parseModels(root.optJSONArray("models"))
        if (windows.isEmpty() || models.isEmpty()) return null
        return DeepSeekPricingData(
            sourceTitle = root.optString("sourceTitle").ifBlank { "DeepSeek 官方定价页" },
            sourceUrl = root.optString("sourceUrl").ifBlank { DeepSeekPricing.OFFICIAL_PRICING_URL },
            fetchedAt = root.optString("fetchedAt"),
            peakRuleText = root.optString("peakRuleText"),
            holidaySourceTitle = root.optString("holidaySourceTitle"),
            holidaySourceUrl = root.optString("holidaySourceUrl"),
            peakWindows = windows,
            holidays = parseHolidays(root.optJSONArray("holidays")),
            models = models
        )
    }

    private fun parseWindows(array: JSONArray?): List<PeakWindow> {
        if (array == null) return emptyList()
        val out = mutableListOf<PeakWindow>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val start = parseTime(item.optString("start")) ?: continue
            val end = parseTime(item.optString("end")) ?: continue
            if (!end.isAfter(start)) continue
            out += PeakWindow(start, end)
        }
        return out
    }

    private fun parseHolidays(array: JSONArray?): List<HolidayRange> {
        if (array == null) return emptyList()
        val out = mutableListOf<HolidayRange>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val start = parseDate(item.optString("start")) ?: continue
            val end = parseDate(item.optString("end")) ?: start
            if (end.isBefore(start)) continue
            out += HolidayRange(name = item.optString("name").ifBlank { "法定节假日" }, start = start, end = end)
        }
        return out
    }

    private fun parseModels(array: JSONArray?): List<DeepSeekModelPricing> {
        if (array == null) return emptyList()
        val out = mutableListOf<DeepSeekModelPricing>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val name = item.optString("model").trim()
            if (name.isEmpty()) continue
            val cacheHit = parsePriceFen(item.optJSONObject("cacheHitInput")) ?: continue
            val cacheMiss = parsePriceFen(item.optJSONObject("cacheMissInput")) ?: continue
            val output = parsePriceFen(item.optJSONObject("output")) ?: continue
            out += DeepSeekModelPricing(name, cacheHit, cacheMiss, output)
        }
        return out
    }

    /** 单价一律「分」的整数：<= 0 视为数据错误（不静默当 0 处理） */
    private fun parsePriceFen(item: JSONObject?): DeepSeekPriceFen? {
        if (item == null) return null
        val offPeak = item.optLong("offPeak", 0L)
        val peak = item.optLong("peak", 0L)
        if (offPeak <= 0L || peak <= 0L) return null
        return DeepSeekPriceFen(offPeak = offPeak, peak = peak)
    }

    private fun parseTime(text: String): LocalTime? =
        try {
            if (text.isBlank()) null else LocalTime.parse(text.trim())
        } catch (e: Exception) {
            null
        }

    private fun parseDate(text: String): LocalDate? =
        try {
            if (text.isBlank()) null else LocalDate.parse(text.trim())
        } catch (e: Exception) {
            null
        }
}
