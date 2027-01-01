package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 首页通用提示条（2026-10-22 批次 35 / N2）：一行文案 + 右侧 ✕。
 *
 * 与 [DueReminderBar] 的区别：那个绑死「信用到期」模型（`DueReminder`），这里只收纯文案，
 * 供「该备份了」「预算超了」这类通用提醒复用。视觉沿用到期提醒条的次级容器色 + 12dp 圆角。
 * 点 ✕ 后由调用方决定「今天不再提醒」（通常是写 `dismissedReminderKeys`）。
 */
@Composable
fun HomeNoticeBar(
    text: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = shape,
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp).clip(shape)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f).padding(vertical = 10.dp)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "今天不再提醒",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}
