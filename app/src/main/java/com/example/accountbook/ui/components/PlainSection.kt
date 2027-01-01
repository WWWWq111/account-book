package com.example.accountbook.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults

/** 分区边框的默认样式（页面只在这些默认值不适用时才覆盖） */
object PlainSectionDefaults {
    /** 描边宽度：固定 1dp */
    val BorderWidth = 1.dp

    /** 圆角：只在整块分区的四个角上出现 */
    val Corner = 12.dp
}

/**
 * 并列分区的细线边框（批次 23，**设置页 / 统计页共用**）：一圈 1dp 描边、无填充、无阴影。
 *
 * 视觉与账户页分组同款：实心 1dp 描边（不是逐边画线）、12dp 圆角、色 [MaterialTheme.colorScheme.outlineVariant]。
 * 边框画在**分区自身内容盒**的边缘 —— 既不吃掉也不增加分区之间的留白（设置页 24dp / 统计页 16dp 原样保留），
 * 分区内部也不因此多出内边距（各分区的内容自带 16dp 内边距，边框正好贴内容盒）。
 *
 * 与账户页的区别：账户页的组是**跨多个 Lazy item 拼**出来的（拖动时要求边框静止，见
 * `ui/account/AccountScreen.kt` 的 `drawGroupBorders`）；这里是**普通单容器**，一圈画完即可，
 * 不复制那套跨 item 机制。
 *
 * 样式参数由本组件给默认值，页面只在需要时覆盖（与 [IconTextChip] / [IconPicker] 同一套思路）。
 *
 * **角落限制（2026-09-24 复核）**：描边路径按半个线宽内缩，因此内部圆角半径 = max(0, corner − width/2)。
 * 当 **width ≥ 2×corner** 时该值被 `coerceAtLeast(0f)` **静默压成 0**——圆角看起来被「压平」，
 * 但不会报错、也不会改变外沿位置。默认值（1dp / 12dp）远离该边界，正常调用不会触发；
 * 这里**不加 `require`**：圆角压平只是视觉退化，不是非法输入，加硬校验反而会让既有调用点在
 * 传小圆角时直接崩。
 */
@Composable
fun Modifier.sectionBorder(
    color: Color = MaterialTheme.colorScheme.outlineVariant,
    width: Dp = PlainSectionDefaults.BorderWidth,
    corner: Dp = PlainSectionDefaults.Corner
): Modifier = this.drawBehind {
    drawSectionOutline(
        color = color,
        strokeWidth = width.toPx(),
        cornerRadius = corner.toPx()
    )
}

/**
 * 画一圈描边：路径按半个线宽内缩，使描边**外沿**正好落在内容盒边缘上
 * （与账户页的边框同几何：顶边占 0..1dp、左边占 0..1dp）。
 */
private fun DrawScope.drawSectionOutline(color: Color, strokeWidth: Float, cornerRadius: Float) {
    val inset = strokeWidth / 2f
    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - strokeWidth, size.height - strokeWidth),
        cornerRadius = CornerRadius((cornerRadius - inset).coerceAtLeast(0f)),
        style = Stroke(width = strokeWidth)
    )
}


/**
 * 「纯留白」风格的分区卡（2026-10-22）：一圈 1dp 细线 + 无填充 + 无阴影 + 16dp 内边距。
 *
 * 为什么要有这一层：这套组合（[sectionBorder] + 透明容器 + 0 抬升 + 16dp 内边距）在统计页与设置页
 * 被**逐字写过 17 次**。它表达的是同一个视觉决策，抄 17 份意味着改一次风格要记得改 17 处，
 * 漏一处就是「这张卡跟别人不一样」。外壳与内边距由本组件给默认值，页面只负责内容
 * （与 [IconTextChip] / [IconPicker] 同一套「唯一入口 + 参数与槽」思路）。
 *
 * 与账户页的区别不变：账户页的分组是**跨多个 Lazy item 拼**出来的，靠静态覆盖层画边框，
 * 用不了这个外壳。
 */
@Composable
fun PlainSectionCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth().sectionBorder(),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}
