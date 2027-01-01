package com.example.accountbook.ui.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Tag
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.DialogLevel
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.OverlayDialogShell
import com.example.accountbook.ui.components.parseHexColor
import com.example.accountbook.ui.components.clearInputTrailingIcon

/**
 * 新建标签弹窗（2026-10-17 批次 29 / R2 二期）：从记账页标签区打开，**页面上的弹窗 = 一级**。
 *
 * 失败（空名 / 超长 / 重名 / 落库异常）**必须就地提示并保持弹窗打开**
 * （硬规则：弹窗内触发的数据变更，应用级提示会被整个挡住），只有成功才关闭。
 */
@Composable
internal fun CreateTagDialog(
    /** 参数 = 名称与回调；回调传回错误文案（null = 成功） */
    onCreate: (String, (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建标签") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    trailingIcon = clearInputTrailingIcon(text) {
                        text = ""
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("标签名（最多 " + RecordViewModel.MAX_TAG_NAME_CHARS + " 个字）") },
                    singleLine = true
                )
                DialogErrorText(error)
                Text(
                    text = "标签用于自定义维度统计（如「出差」「报销」），一笔账单可有多个标签，也可以一个都不选。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "创建",
                onClick = { onCreate(text) { message -> if (message == null) onDismiss() else error = message } }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}

/**
 * 标签管理弹窗（2026-10-17 批次 29 / R2 二期）：从记账页标签区标题右侧的「管理标签」图标打开。
 *
 * 层级：记账页 = 0 层 → 本弹窗 = **一级**；弹窗内点「改名」再叠一层 = **二级**
 * （[OverlayDialogShell] + [DialogLevel.forDepth]），二级必须 `usePlatformDefaultWidth = false`，由外壳统一给。
 *
 * 失败就地提示（硬规则）：改名 / 删除的失败文案走 [DialogErrorText]，成功由调用方走应用级提示。
 * 删除**不加二次确认**：硬规则明确「必须二次确认的仅三处（还款 / 重置子账户 / 导入备份），禁止扩大」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagManagerDialog(
    tags: List<Tag>,
    /** 参数 = 标签与新名字、回调；回调传错误文案（null = 成功） */
    onRename: (Tag, String, (String?) -> Unit) -> Unit,
    onDelete: (Tag, (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    var error by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Tag?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("管理标签") },
        text = {
            Column {
                if (tags.isEmpty()) {
                    Text(
                        text = "还没有标签。在记账页的「标签（可选）」里点「新建标签」即可创建。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    DialogScrollColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tags.forEach { tag ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(parseHexColor(tag.colorHex), CircleShape)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = tag.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { renaming = tag }) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = "改名",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(onClick = {
                                    onDelete(tag) { message -> error = message }
                                }) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = "删除标签",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
                DialogErrorText(error)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "删除标签只是去掉这个维度，不会改动任何账单金额；账单本身不会消失。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { AppCapsuleButton(text = "完成", onClick = onDismiss) }
    )

    // 二级弹窗：标签改名
    renaming?.let { tag ->
        var text by remember(tag.id) { mutableStateOf(tag.name) }
        var renameError by remember(tag.id) { mutableStateOf<String?>(null) }
        OverlayDialogShell(level = DialogLevel.forDepth(1), onDismiss = { renaming = null }) {
            Text("修改标签名", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    renameError = null
                },
                trailingIcon = clearInputTrailingIcon(text) {
                    text = ""
                    renameError = null
                },
                singleLine = true,
                label = { Text("标签名（最多 " + RecordViewModel.MAX_TAG_NAME_CHARS + " 个字）") },
                modifier = Modifier.fillMaxWidth()
            )
            DialogErrorText(renameError)
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppCapsuleButton(text = "取消", onClick = { renaming = null }, style = AppButtonStyle.OUTLINED)
                Spacer(modifier = Modifier.width(8.dp))
                AppCapsuleButton(
                    text = "确认",
                    onClick = {
                        onRename(tag, text) { message ->
                            if (message == null) {
                                renaming = null
                            } else {
                                renameError = message
                            }
                        }
                    }
                )
            }
        }
    }
}
