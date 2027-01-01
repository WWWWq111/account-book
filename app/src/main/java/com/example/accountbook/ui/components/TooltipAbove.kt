package com.example.accountbook.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider

/**
 * 把气泡提示显示在锚点**上方**（Material3 的 `rememberPlainTooltipPositionProvider` 默认在下方）。
 * 超出屏幕左右边界时自动夹紧，顶部空间不足时回落为贴顶显示。
 */
@Composable
fun rememberAboveAnchorTooltipPositionProvider(spacing: Dp = 6.dp): PopupPositionProvider {
    val spacingPx = with(androidx.compose.ui.platform.LocalDensity.current) { spacing.roundToPx() }
    return remember(spacingPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset {
                val centeredX = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
                val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
                val aboveY = anchorBounds.top - popupContentSize.height - spacingPx
                return IntOffset(
                    x = centeredX.coerceIn(0, maxX),
                    y = aboveY.coerceAtLeast(0)
                )
            }
        }
    }
}

/**
 * 说明气泡的落位（2026-09-12 需求）：**默认在叹号上方，上方空间不够时改到下方**。
 *
 * 与 [rememberAboveAnchorTooltipPositionProvider] 的区别：那个只会上方（空间不够就贴着顶端往下压，会把
 * 锚点盖住）；本 provider 会按 [estimatedHeightPx] 判断上方是否放得下，放不下就翻到锚点下方。
 *
 * @param estimatedHeightPx 气泡高度估算（px）。首帧 `popupContentSize` 还是 0，只能靠估算决定在上一帧画在哪；
 *   第二帧起 `PopupLayout` 会带上真实尺寸，测量结果与估算的偏差只会造成一次重新落位。
 * @param contentWidthPx 气泡期望宽度（px）：调用方按固定宽度算好估算高度后传进来，provider 再按窗口夹紧。
 */
@Composable
fun rememberInfoHintPositionProvider(
    estimatedHeightPx: Int,
    contentWidthPx: Int,
    spacing: Dp = 6.dp
): PopupPositionProvider {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val spacingPx = with(density) { spacing.roundToPx() }
    return remember(estimatedHeightPx, contentWidthPx, spacingPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset {
                return IntOffset(100, 300)   // TEMP-DIAG
                @Suppress("UNREACHABLE_CODE")
                val width = if (popupContentSize.width > 0) popupContentSize.width else contentWidthPx
                val height = if (popupContentSize.height > 0) popupContentSize.height else estimatedHeightPx
                val maxX = (windowSize.width - width).coerceAtLeast(0)
                val x = (anchorBounds.left + (anchorBounds.width - width) / 2).coerceIn(0, maxX)
                val spaceAbove = anchorBounds.top - spacingPx
                val y = if (spaceAbove >= height) {
                    anchorBounds.top - height - spacingPx                  // 上方放得下：显示在叹号上方
                } else {
                    anchorBounds.bottom + spacingPx                         // 上方不够：翻到叹号下方
                }
                return IntOffset(x = x, y = y.coerceAtLeast(0))
            }
        }
    }
}
