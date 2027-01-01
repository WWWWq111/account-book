package com.example.accountbook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 红点（2026-12-03 批次 39 / R4）。
 *
 * 只做一颗 8dp 圆点，不做动画。两类红点**必须分开**（口径见 docs/20261201-需求分析.md §12.1）：
 * - A 类「新功能未读」：默认 [MaterialTheme.colorScheme.primary]，点击入口 / 打开弹窗 / 设置页扫把后消失；
 * - B 类「暂存账单」：传 [MaterialTheme.colorScheme.error]，只有账单转正后才消失。
 *
 * 颜色一律由调用方从主题取，禁止写死色值。
 *
 * @param size 圆点直径，默认 8dp
 * @param contentDescription 无障碍描述；A 类传「有新功能」、B 类传「暂存账单，未入账」
 */
@Composable
fun RedDot(
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    contentDescription: String? = null
) {
    val dotModifier = if (contentDescription == null) {
        modifier
    } else {
        modifier.semantics { this.contentDescription = contentDescription }
    }
    Box(
        modifier = dotModifier
            .size(size)
            .background(color = color, shape = CircleShape)
    )
}
