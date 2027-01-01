package com.example.accountbook.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.accountbook.util.DueReminder
import com.example.accountbook.util.DueReminders

/**
 * 到期提醒提示条（2026-09-13 第三批 A4）：首页与账户页顶部各挂一处。
 *
 * - 一行文案写清「哪个账户、多少金额、哪天到期、还剩几天」（文案由 `DueReminders` 生成，测试锁定）；
 * - 最多同时展示 [DueReminders.MAX_VISIBLE] 条，其余合并成「还有 N 项到期提醒」一行；
 * - 点提示条本体 → 跳转到该信用账户（首页：切到账户页并打开信用详情；账户页：直接打开）；
 * - 点右侧 ✕ → 当天不再出现（跨天自动恢复）。
 *
 * 逾期或今天到期用错误色，普通临期用次级容器色——**不用红色吓人，但也一眼能分辨轻重**。
 */
@Composable
fun DueReminderBar(
    reminders: List<DueReminder>,
    onDismiss: (DueReminder) -> Unit,
    onClick: (DueReminder) -> Unit,
    modifier: Modifier = Modifier
) {
    if (reminders.isEmpty()) return
    val visible = reminders.take(DueReminders.MAX_VISIBLE)
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        visible.forEach { reminder ->
            DueReminderRow(reminder = reminder, onDismiss = onDismiss, onClick = onClick)
        }
        val hidden = reminders.size - visible.size
        if (hidden > 0) {
            Text(
                text = "还有 $hidden 项到期提醒",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    }
}

@Composable
private fun DueReminderRow(
    reminder: DueReminder,
    onDismiss: (DueReminder) -> Unit,
    onClick: (DueReminder) -> Unit
) {
    val container = if (reminder.isUrgent) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val content = if (reminder.isUrgent) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        color = container,
        shape = shape,
        modifier = Modifier.fillMaxWidth().clip(shape).clickable { onClick(reminder) }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Notifications,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = reminder.text,
                style = MaterialTheme.typography.bodySmall,
                color = content,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { onDismiss(reminder) }) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "关闭提醒",
                    tint = content,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}