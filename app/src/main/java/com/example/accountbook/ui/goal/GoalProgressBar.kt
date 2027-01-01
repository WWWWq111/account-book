package com.example.accountbook.ui.goal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import com.example.accountbook.ui.theme.appProgressTickColor

/** 语义色来源：攒钱 = 收入色（存），消费预算 = 支出色（花） */
internal enum class GoalProgressTone { SAVINGS, CAP }

/** 进度条状态：进行中 / 已达成 / 已超限 */
internal enum class GoalProgressState { NORMAL, ACHIEVED, OVER }

/**
 * 目标进度条（2026-09-16 需求 3）：**把「上限」画出来**。
 *
 * 全本地绘制（Compose 自带的 Canvas，不引任何外部组件、不加依赖）：
 * 1. 轨道 = surfaceVariant 填充 + **1dp outline 描边** —— 这条边框就是「上限」的可见边界；
 * 2. 轨道内 25 / 50 / 75% 三条刻度线，不看数字也能估出还剩几成；
 * 3. 填充按 [tone] 取语义色（**不写死颜色**：appIncomeColor / appExpenseColor）；
 * 4. 超限时填充封顶 100%（不画到卡片外）并整体转 error 色 —— 不静默、也不越界；
 * 5. 达成时边框转收入色，配合卡片上的「已达成」文案。
 *
 * 剩余金额本身以文字给在条下方（GoalCalculator.remainingLabel），这里只负责比例与边界。
 */
@Composable
internal fun GoalProgressBar(
    fraction: Float,
    tone: GoalProgressTone,
    state: GoalProgressState,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    // 2026-09-18 修复：不能用 outlineVariant —— M3 深色方案里它与轨道 surfaceVariant 同色（#49454F），
    // 刻度在深色下完全看不见。刻度色独立成对（见 Color.kt 的 appProgressTickColor）。
    val tickColor = appProgressTickColor()
    val borderColor = when (state) {
        GoalProgressState.OVER -> MaterialTheme.colorScheme.error
        GoalProgressState.ACHIEVED -> appIncomeColor()
        GoalProgressState.NORMAL -> MaterialTheme.colorScheme.outline
    }
    val fillColor = when (state) {
        GoalProgressState.OVER -> MaterialTheme.colorScheme.error
        else -> if (tone == GoalProgressTone.CAP) appExpenseColor() else appIncomeColor()
    }
    val strokePx = with(LocalDensity.current) { 1.dp.toPx() }
    val value = fraction.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(BAR_HEIGHT)
            .progressSemantics(value)
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = trackColor, cornerRadius = radius)
        if (value > 0f) {
            drawRoundRect(
                color = fillColor,
                size = Size(size.width * value, size.height),
                cornerRadius = radius
            )
        }
        // 刻度画在填充之上：它是一条标尺，填充与否都要能看出还剩几成
        TICKS.forEach { tick ->
            val x = size.width * tick
            drawLine(
                color = tickColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = strokePx
            )
        }
        // 边框最后画：保证「上限」边界永远压在填充与刻度之上
        drawRoundRect(color = borderColor, cornerRadius = radius, style = Stroke(width = strokePx))
    }
}

/** 条高：比旧版（6dp）略厚，边框与刻度才看得出来 */
private val BAR_HEIGHT = 10.dp

/** 刻度位置（25 / 50 / 75%） */
private val TICKS = listOf(0.25f, 0.5f, 0.75f)
