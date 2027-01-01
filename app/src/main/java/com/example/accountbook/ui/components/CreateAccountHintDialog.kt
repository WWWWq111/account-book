package com.example.accountbook.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/**
 * 「请先创建账户」提示弹窗（2026-11-25 抽取，首页/账单页共用）。
 *
 * 只有一个可记账账户都没有时，点「记一笔」的入口弹出本弹窗：
 * 「去创建」跳账户页并关闭，「取消」/返回只关闭。状态由调用方持有。
 */
@Composable
fun CreateAccountHintDialog(
    onDismiss: () -> Unit,
    onGoAccounts: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("请先创建账户") },
        text = { Text("当前还没有可用的记账账户，请先在「账户」页添加父账户与子账户后再记账。") },
        confirmButton = {
            AppCapsuleButton(
                text = "去创建",
                onClick = {
                    onDismiss()
                    onGoAccounts()
                }
            )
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
