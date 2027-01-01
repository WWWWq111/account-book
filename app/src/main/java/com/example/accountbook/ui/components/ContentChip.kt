package com.example.accountbook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 选择列表里的**内容 chip**（图标 + 文字）公共实现（2026-09-24 批次 18 R2-1 / D3）。
 *
 * 由**账单页分类筛选**与**记账页账户 / 分类选择**共用：间距、内边距、圆角、选中态只有这一处定义，
 * 结构上也不再有 M3 `FilterChip` 的 label 槽位——原先「只图标」时右侧会多出约 16–27dp 的空白
 * （M3 写死的内部 padding，且 `FilterChip` **没有** `contentPadding` 公开参数，加负 padding 也治不了），
 * 本组件把「图标贴边居中」这件事一次做对。
 *
 * 尺寸口径（D3）：**只去留白、尺寸基本维持现状**——账单页分类 chip 传
 * `contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)` + 20dp 图标盒，
 * 记账页账户 / 分类 chip 沿用 10dp × 8dp + 28dp 图标盒；不采用「两处完全同尺寸 48×48dp」。
 *
 * 无障碍：**不在 chip 上再挂一层 contentDescription**——图标 / 文字由调用方传入的 [icon] 与 [text]
 * 承担。只图标时分类名 / 账户名由 `CategoryIcon` / `AccountIcon` 内的 `Icon(contentDescription = …)`
 * 提供，于是同一个 chip 只会有一个同 desc 节点，修掉账单页原先「chip 与图标各报一次」的重复播报。
 *
 * 语义：选中态除视觉外还会挂 `SemanticsProperties.Selected`（2026-09-24 复核补上）——
 * 此前语义树里没有任何 selected 属性，TalkBack 只播「按钮」，听不出哪个 chip 已选。
 * 仍然只挂 [selected]，**不改成 `selectable`**：本组件是 chip（可反复点选 / 可取消），
 * 改成 selectable 会改变现有 clickable 的 role 与 desc 契约，影响既有无障碍播报。
 *
 * @param selected 选中态（容器 = 主色 18% 透明、描边 = 主色；未选中 = surfaceVariant + 透明描边）
 * @param accentColor 该条目的主题色（分类 / 账户色）
 * @param icon 图标槽；不需要图标（只文字 / 无图标）时传 null
 * @param text 文字槽；不需要文字（只图标）时传 null
 * @param containerColor 容器 / 文字色覆盖：**仅供「不可选中的动作 chip」**（如加载更多 / 隐藏 /
 *   全部分类：主色实底 + onPrimary）。传了它以后：① 选中描边被抑制、② 文字回落 `contentColor`
 *   而不是选中色——也就是说**选中态在它面前是不完整的**，别拿它给真正的「可选条目」上色；
 *   null = 按 [selected] 走默认配色（选中 = 主色 18% 容器 + 主色描边与文字）。
 */
@Composable
fun ContentChip(
    selected: Boolean,
    onClick: () -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    text: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    iconSpacing: Dp = 6.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    shape: Shape = RoundedCornerShape(12.dp),
    containerColor: Color? = null,
    contentColor: Color? = null
) {
    Row(
        modifier = modifier
            .clip(shape)
            .background(
                containerColor
                    ?: if (selected) accentColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant
            )
            .border(
                width = 1.dp,
                // 自定义实底配色的动作 chip 不加选中描边（否则会出现与底色打架的边）
                color = if (selected && containerColor == null) accentColor else Color.Transparent,
                shape = shape
            )
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            icon()
            if (text != null) Spacer(modifier = Modifier.width(iconSpacing))
        }
        if (text != null) {
            Text(
                text = text,
                style = textStyle,
                color = contentColor
                    ?: if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
