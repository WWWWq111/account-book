package com.example.accountbook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * 弹窗内**醒目提示条**（2026-09-11）：替代原先放在弹窗底部的小红字。
 *
 * 为什么不是「屏幕中间的居中提示」：已实测（雷电 API 28）——Compose 的 `Popup` 是挂在 Activity
 * 窗口上的**子窗口**，而 `AlertDialog` 是独立应用窗口且创建更晚 → 应用级居中提示**永远在弹窗之下**，
 * 弹窗打开时用户看不到（像素采样：屏幕中心仍是弹窗底色）。因此弹窗内的提示只能在**弹窗自己的窗口内**
 * 做到「醒目」：本组件用错误色实底卡片 + 居中文本 + 大一号字体，并固定在弹窗**内容顶部、滚动区之外**，
 * 保证任何滚动位置都能第一眼看到；页面级（无弹窗）的提示仍走应用级居中提示 [AppToastHost]。
 */
@Composable
fun DialogErrorBanner(message: String?, modifier: Modifier = Modifier) {
    if (message.isNullOrBlank()) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
    }
}
