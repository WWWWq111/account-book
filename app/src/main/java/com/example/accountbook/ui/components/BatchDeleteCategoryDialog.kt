package com.example.accountbook.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Category

/**
 * 批量删除分类对话框：勾选分类后删除，删除后其账单归入「其他」分类。
 * 账单页筛选行与设置页共用。
 */
@Composable
fun BatchDeleteCategoryDialog(
    categories: List<Category>,
    onConfirm: (List<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除分类") },
        text = {
            Column {
                Text(
                    text = "删除后其账单将归入「其他」分类；每种类型至少保留一个分类。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                // 全选/全不选：勾选状态与列表一致（含全部传入分类）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selectedIds = if (selectedIds.size == categories.size) {
                                emptySet()
                            } else {
                                categories.map { it.id }.toSet()
                            }
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = categories.isNotEmpty() && selectedIds.size == categories.size,
                        onCheckedChange = { checked ->
                            selectedIds = if (checked) categories.map { it.id }.toSet() else emptySet()
                        }
                    )
                    Text("全选", style = MaterialTheme.typography.bodyMedium)
                }
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(categories, key = { it.id }) { category ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedIds = if (category.id in selectedIds) {
                                        selectedIds - category.id
                                    } else {
                                        selectedIds + category.id
                                    }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = category.id in selectedIds,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) {
                                        selectedIds + category.id
                                    } else {
                                        selectedIds - category.id
                                    }
                                }
                            )
                            CategoryIcon(category = category, boxSize = 32.dp, iconSize = 16.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = category.name,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "删除选中（${selectedIds.size}）",
                onClick = { onConfirm(selectedIds.toList()) },
                enabled = selectedIds.isNotEmpty(),
                isDanger = true
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}
