package com.example.accountbook.ui.statistics

import com.example.accountbook.domain.model.IconDisplayMode

/**
 * 统计页「分类占比」图例是否渲染分类图标（2026-09-24 批次 18 R4-1 / D5）。
 *
 * 口径（用户 2026-09-24 拍板，**不是**三态全域一致）：
 * - 只有「只文字」（[IconDisplayMode.TEXT_ONLY]）隐藏图例里的分类图标；
 * - 「只图标」（[IconDisplayMode.ICON_ONLY]）**不**隐藏图例里的分类名——图例的价值就是
 *   「名称 ↔ 标识」对应，只留图标与百分比会让用户看不出是哪个分类；
 * - 账户占比图例（[ParentLegendRow]）与趋势图的 10dp 色点**不受本判定控制**：那是颜色标识，
 *   不是图标。
 *
 * 抽成纯函数便于 JVM 单测钉住三态输出（无 Robolectric）。
 */
internal fun showsCategoryLegendIcon(mode: IconDisplayMode): Boolean =
    mode != IconDisplayMode.TEXT_ONLY
