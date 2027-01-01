package com.example.accountbook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** 弹窗外壳：System = 系统 AlertDialog（一级，遮罩由系统给）；Overlay = 自绘 Dialog（二级及更深，遮罩可自定义） */
internal enum class DialogChrome { System, Overlay }

/**
 * 弹窗级别的样式表：**深度越大，遮罩越深、卡片越透明**。
 *
 * 级别的定义见 AGENTS.md「弹窗分级规则」：**层数从页面起算**（页面 = 0），
 * 只有**必须显示在已打开弹窗之上**的弹窗才算二级。
 *
 * @param maskAlpha 遮罩不透明度（二级 0.72 / 三级 0.82；一级由系统给，这里只作记录）
 * @param cardAlpha 卡片不透明度，越小越能透出下层弹窗
 * @param chrome 用系统弹窗还是自绘弹窗
 */
internal data class DialogLevel(
    val maskAlpha: Float,
    val cardAlpha: Float,
    val chrome: DialogChrome
) {
    internal companion object {
        /** 由「弹窗自身所在的层级」推样式：0 = 页面触发的一级弹窗，1 = 叠在一级之上，以此类推。 */
        fun forDepth(depth: Int): DialogLevel = when {
            depth <= 0 -> DialogLevel(maskAlpha = 0.32f, cardAlpha = 1f, chrome = DialogChrome.System)
            depth == 1 -> DialogLevel(maskAlpha = 0.72f, cardAlpha = 0.94f, chrome = DialogChrome.Overlay)
            else -> DialogLevel(maskAlpha = 0.82f, cardAlpha = 0.88f, chrome = DialogChrome.Overlay)
        }
    }
}

/**
 * 二级及更深弹窗的公共外壳：**铺满全屏的遮罩 + 半透明卡片**，供说明弹窗与强制提醒弹窗共用。
 *
 * 三个实现要点（都踩过坑，别改回去）：
 * ① **必须 usePlatformDefaultWidth = false**：否则 Dialog 按平台默认宽度（约 280dp）建窗口，
 *    画在全屏 Box 上的遮罩只会盖住中间一小块（用户反馈「遮罩没有覆盖屏幕剩余区域」）；
 * ② **不要用 Modifier.blur 做背景模糊**：它糊的是卡片自身内容（连文字一起糊），
 *    真正的窗口背景模糊要 Android 12+ 的 Window.setBackgroundBlurRadius，本项目验收机是 Android 9，
 *    只能退化为半透明卡片近似；
 * ③ Dialog 是独立窗口，**天然不会关掉下层弹窗**，这正是二级弹窗需要的效果。
 */
@Composable
internal fun OverlayDialogShell(
    level: DialogLevel,
    onDismiss: () -> Unit,
    horizontalPadding: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = level.maskAlpha))
                // 点遮罩关闭；点卡片内部不会关（卡片自己消费点击）
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .padding(horizontal = horizontalPadding)
                    .clip(RoundedCornerShape(16.dp))
                    // 边框用 outline：深遮罩上有对比度，卡片边界清楚
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = level.cardAlpha)
            ) {
                Column(
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp),
                    content = content
                )
            }
        }
    }
}