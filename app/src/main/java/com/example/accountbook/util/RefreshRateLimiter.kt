package com.example.accountbook.util

/**
 * 高刷屏帧率限制。
 *
 * 120Hz 屏的帧预算仅 8.3ms，列表滚动时 Compose 每帧的重组/重绘容易超预算导致掉帧；
 * 将窗口固定到 60Hz 显示模式后预算翻倍为 16.6ms，滑动更稳定。
 * 记账类内容页对 120Hz 无感知差异，故此限制只影响高刷屏、且找不到 60Hz 模式时自动跳过。
 */

/**
 * 在支持的显示模式（modeId 到刷新率）中查找最接近目标刷新率的模式 id。
 *
 * 容差 ±0.5Hz（如 59.98Hz / 60.02Hz 均视为 60Hz）；多个命中时取刷新率最接近者；
 * 找不到返回 null（调用方跳过，不影响其他设备）。
 */
fun findModeIdAtRefreshRate(modes: List<Pair<Int, Float>>, refreshRate: Float): Int? =
    modes.asSequence()
        .filter { it.second in (refreshRate - 0.5f)..(refreshRate + 0.5f) }
        .minByOrNull { kotlin.math.abs(it.second - refreshRate) }
        ?.first
