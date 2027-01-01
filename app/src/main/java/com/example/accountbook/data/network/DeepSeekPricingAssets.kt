package com.example.accountbook.data.network

import android.content.Context

/**
 * 计费口径数据的加载入口（2026-10-06 追加）。
 *
 * 数据来自包内 `assets/deepseek_pricing.json`——它由官方定价页与国务院节假日安排通知整理而来，
 * Kotlin 侧不再写死单价 / 高峰窗口 / 节假日。读取失败或解析失败时退回
 * [DeepSeekPricing.fallback]，并把**失败原因**带进 [DeepSeekPricingData.fallbackReason]，
 * 由界面明确写出来（不静默展示一份可能错误的口径）。
 *
 * 结果在进程内缓存一份：弹窗每次打开都读 assets 没必要，数据本身随包发布不会变。
 */
object DeepSeekPricingAssets {

    const val ASSET_NAME: String = "deepseek_pricing.json"

    @Volatile
    private var cached: DeepSeekPricingData? = null

    fun load(context: Context): DeepSeekPricingData {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val loaded = readFromAssets(context.applicationContext)
            cached = loaded
            return loaded
        }
    }

    /** 测试与诊断用：清掉进程内缓存 */
    fun invalidate() {
        synchronized(this) {
            cached = null
        }
    }

    private fun readFromAssets(context: Context): DeepSeekPricingData {
        val text = try {
            context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            return DeepSeekPricing.fallback(
                "读取 assets/$ASSET_NAME 失败：" + (e.message ?: e.javaClass.simpleName)
            )
        }
        return DeepSeekPricing.parse(text) ?: DeepSeekPricing.fallback(
            "assets/$ASSET_NAME 解析失败：缺少 peakWindows 或 models（或单价不是正整数）"
        )
    }
}
