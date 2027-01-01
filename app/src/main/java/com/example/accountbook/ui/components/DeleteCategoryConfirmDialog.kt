package com.example.accountbook.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/**
 * 删除分类的确认弹窗（一级弹窗）。
 *
 * 2026-09-18 用户要求「删除分类时需弹窗提醒」：**没有账单**的分类此前是点一下图标就直接删掉，
 * 现在统一先确认；**有账单**的分类仍走 `CategoryMigrationDialog`（它本身就是「选归入目标 + 说明后果」的确认弹窗，
 * 不再叠加一层——见 ui/AGENTS.md「已经是确认弹窗的不要再套一层」）。
 */
@Composable
fun DeleteCategoryConfirmDialog(
    categoryName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除分类") },
        text = { Text("确定删除分类「$categoryName」吗？该分类下没有账单，删除后不可恢复。") },
        confirmButton = {
            AppCapsuleButton(text = "删除", onClick = onConfirm, isDanger = true)
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}
