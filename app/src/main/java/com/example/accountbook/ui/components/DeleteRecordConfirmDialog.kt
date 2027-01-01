package com.example.accountbook.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.example.accountbook.domain.model.Record
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton

/**
 * 删除账单确认弹窗：删除后果文案的单一来源，供首页与账单页左滑删除复用。
 *
 * 2026-09-23 批次 17（信用彻底简化）：分期功能整体下线，[Record] 已无 installmentId，
 * 历史分期账单在本版本按普通信用支出处理——删除只按记账金额回补本金，
 * 分期利息数据已随升级删除，无法一并回补。
 *
 * [record] 保留供首页 / 账单页调用点以具名参数传入；当前文案不再按记录类型分叉。
 */
@Composable
fun DeleteRecordConfirmDialog(
    record: Record,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除账单") },
        text = {
            Text(
                "将删除该账单，账户余额 / 信用待还将同步回补。" +
                    "历史分期账单在本版本已按普通信用支出处理，删除只回补本金" +
                    "（分期利息数据已随升级删除，无法一并回补）。此操作不可恢复。"
            )
        },
        confirmButton = {
            AppCapsuleButton(text = "删除", onClick = onConfirm, isDanger = true)
        },
        dismissButton = {
            AppCapsuleButton(
                text = "取消",
                onClick = onDismiss,
                style = AppButtonStyle.OUTLINED
            )
        }
    )
}
