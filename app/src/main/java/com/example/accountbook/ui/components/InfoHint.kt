package com.example.accountbook.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.theme.appExpenseColor

/**
 * 说明入口图标（ⓘ）：用与页面其它图标同款的 Material Filled `Info`（2026-09-18 由自绘「圆环 + !」改为图标，
 * 含义相同、风格统一），外层仍是 28dp 圆形触摸区。
 *
 * 点按 → 弹出**普通对话框**展示说明（分点、内容长时可滚动），点「知道了」或弹窗外收起。
 *
 * ## 为什么用普通弹窗（2026-09-12 定稿，不要再退回内联/浮层方案）
 * 内联展开与自绘浮层都试过多轮，均被平台行为卡住：
 * ① 内联展开会把对话框内容变高 → AlertDialog 按内容高度重新居中，标题行在屏幕上被推走，
 *    长内容还会把弹窗撑爆（信用详情实测标题被挤出弹窗）；
 * ② 自绘浮层（Popup / 同层绝对定位 / 定位层）会被对话框窗口或自身尺寸裁剪，
 *    出现「状态已打开、坐标也对，屏幕上却什么都没有」；
 * ③ 官方 TooltipBox 的 Popup 在对话框里坐标系与窗口不一致，同一校准值在三个弹窗里分别表现为
 *    「贴顶」「偏远」「压住按钮」。
 * 普通弹窗由系统负责窗口、定位、滚动与返回键，**零布局风险**，信息也完整可读。
 *
 * ## 用法
 * ```
 * InfoHint(lines = listOf("要点一", "要点二"), contentDescription = "重置后果说明")
 * ```
 * 放在标题行或正文里任意位置即可，**不需要任何外层容器**。
 *
 * ## 弹窗分级（按「从页面起算的嵌套深度」，2026-09-12 定稿）
 * ```
 * 页面(0) ── 重置弹窗/信用详情(1) ── 设置待还(2) ── 其中的说明弹窗(3)
 *                                     └ 说明弹窗(2)
 * ```
 * 样式随深度变化（见 [DialogLevel]）：一级用系统标准遮罩；二级起遮罩加深、卡片半透明；
 * 三级及更深遮罩再深一档、卡片更透明。**新增弹窗时必须先算清它是第几级**，再给其中的叹号传 dialogDepth。
 *
 * @param lines 说明正文，**一个元素 = 一个要点**（至少一项），每项一行「• 文案」；不要堆成一大段。
 * @param contentDescription 读屏文案，同时用作弹窗标题；同一屏有多个叹号时各自写明。
 * @param dialogDepth 该叹号**所在弹窗**的深度：**页面上为 0**（默认，说明弹窗即一级）；
 *   在某弹窗内则为该弹窗的级数（其说明弹窗 = 深度 + 1）。例：信用详情（1）里的叹号传 1 → 说明弹窗是二级。
 */
@Composable
fun InfoHint(
    lines: List<String>,
    modifier: Modifier = Modifier,
    contentDescription: String = "说明",
    dialogDepth: Int = 0
) {
    val level = DialogLevel.forDepth(dialogDepth)
    var visible by remember { mutableStateOf(false) }
    // 交互源必须 remember：写在 clickable 参数位置会每次重组新建，导致点击回调失效（实测踩过）
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            // requiredSize：叹号常被放进对话框标题槽（那里是无界宽度约束），普通 size() 会被量成 0 宽导致点不到
            .requiredSize(28.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null            // 不放涟漪：说明入口的涟漪会让人误以为触发了操作
            ) { visible = true }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Info,
            // 读屏文案挂在外层 Box 的 semantics 上，图标本身不再重复播报
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
    if (visible && level.chrome == DialogChrome.System) {
        // **一级弹窗**（从页面触发）：直接用系统 AlertDialog，遮罩用 Material 标准样式即可。
        AlertDialog(
            onDismissRequest = { visible = false },
            title = { Text(contentDescription) },
            text = { HintLines(lines) },
            confirmButton = {
                AppCapsuleButton(text = "知道了", onClick = { visible = false })
            }
        )
    }
    if (visible && level.chrome == DialogChrome.Overlay) {
        // **二级及更深**用自绘 Dialog（见 [OverlayDialogShell]）：AlertDialog 自带一层很浅且无法调整的遮罩，
        // 二级弹窗看起来「压不住」上层弹窗；这里自己画遮罩，深度越大越深，卡片越透。
        OverlayDialogShell(level = level, onDismiss = { visible = false }) {
            Text(text = contentDescription, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(12.dp))
            HintLines(lines)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                AppCapsuleButton(text = "知道了", onClick = { visible = false })
            }
        }
    }
}

/**
 * 把说明里的 `**重点**` 渲染成**高对比红** + 半粗（2026-10-17 批次 31 建立，批次 32 改色）。
 *
 * 颜色用 [appExpenseColor]（浅色 #E53935 / 深色 #EF5350）：主题色 primary 是紫、压在灰底说明文字上
 * 对比不足，用户反馈「太淡」；红色与正文灰字拉开明显层次，深浅两套都已验证可读。
 *
 * 只认 `**…**` 这一种标记：配对不完整时按普通文字输出（宁可不着色，也不要吞字符）。
 */
@Composable
private fun highlightHintLine(line: String): AnnotatedString {
    val accent = appExpenseColor()
    return remember(line, accent) {
        buildAnnotatedString {
            var index = 0
            while (index < line.length) {
                val start = line.indexOf("**", index)
                if (start < 0) {
                    append(line.substring(index))
                    break
                }
                val end = line.indexOf("**", start + 2)
                if (end < 0) {
                    append(line.substring(index))
                    break
                }
                append(line.substring(index, start))
                withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) {
                    append(line.substring(start + 2, end))
                }
                index = end + 2
            }
        }
    }
}

/** 说明正文：一个要点一行「• 文案」，超 360dp 在弹窗内滚动 */
@Composable
private fun HintLines(lines: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        lines.forEach { line ->
            Row {
                Text(
                    text = "•",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(8.dp))
                // 2026-10-17 批次 31：行内 **重点** 用主题色 + 加粗标出（见 [highlightHintLine]），
                // 让「不含转账」「含信用账户」这类关键限定一眼可见——全文仍可读、不做整行着色
                Text(
                    text = highlightHintLine(line),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}