package com.example.accountbook.ui.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.theme.appIncomeColor
import com.example.accountbook.domain.usecase.GoalReached

/**
 * 账单保存后「达到目标 / 上限」的提示弹窗（2026-09-16 用户确认：普通弹窗即可）。
 *
 * 挂在 AppRoot：记账页保存成功后把事件写进 `AppContainer.pendingGoalReached`，这里弹一次；
 * 记账页照常返回，弹窗不会被一起关掉。一次记账命中多个目标时合并列出。
 */
@Composable
fun GoalReachedDialog(events: List<GoalReached>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("目标提醒") },
        text = {
            DialogScrollColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                events.forEach { event ->
                    val tag = when {
                        event.kind == GoalKind.SAVINGS -> "已达成"
                        event.over -> "已超出消费上限"
                        else -> "已用满消费上限"
                    }
                    Column {
                        Text(
                            text = event.title.ifBlank { "未命名目标" },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = tag + " · " + event.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (event.over) {
                                MaterialTheme.colorScheme.error
                            } else {
                                appIncomeColor()
                            }
                        )
                    }
                }
            }
        },
        confirmButton = { AppCapsuleButton(text = "知道了", onClick = onDismiss) }
    )
}
