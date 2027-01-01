package com.example.accountbook.ui.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accountbook.data.backup.ImportResult
import com.example.accountbook.data.update.UpdateHistoryEntry
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogScrollColumn

/** 导入结果弹窗：成功/失败条数与原因明细（替代底部 Snackbar，避免提示被忽略） */
/**
 * 「查看更新历史」弹窗（2026-09-13 需求）：按版本从新到旧展示最近三个版本，更新说明**逐行**渲染。
 *
 * 三种状态各自可读：加载中 / 取不到（无网络，红色提示）/ 正常列表；空列表按「暂无更新历史」处理。
 */
@Composable
internal fun UpdateHistoryDialog(
    entries: List<UpdateHistoryEntry>,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("更新历史") },
        text = {
            DialogScrollColumn {
                when {
                    loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在获取更新历史…", style = MaterialTheme.typography.bodyMedium)
                    }

                    error != null -> Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )

                    entries.isEmpty() -> Text("暂无更新历史", style = MaterialTheme.typography.bodyMedium)

                    else -> entries.forEachIndexed { index, entry ->
                        if (index > 0) {
                            Spacer(modifier = Modifier.height(12.dp))
                            HorizontalDivider()
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        Text(
                            text = "v${entry.versionName}" + (entry.date?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        entry.changelogLines.forEach { line ->
                            Text(
                                text = "• $line",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { AppCapsuleButton(text = "知道了", onClick = onDismiss) }
    )
}

@Composable
internal fun ImportResultDialog(result: ImportResult, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (result.unrecognized) "导入失败" else "导入完成") },
        text = {
            Column {
                if (result.unrecognized) {
                    Text("未识别到账单数据：请确认文件为本应用导出的 JSON 备份。")
                } else {
                    val parts = buildList {
                        add("${result.records} 条账单")
                        if (result.categories > 0) add("${result.categories} 个新分类")
                        if (result.accounts > 0) add("${result.accounts} 个新账户")
                        if (result.repayments > 0) add("${result.repayments} 条还款")
                        // 目标（2026-09-16 需求 2）同样属于导入结果，必须计数告知：
                        // 只导入目标（或目标为主）的备份若漏报，弹窗会出现「成功：0 条账单」这种误导性结论。
                        if (result.goals > 0) add("${result.goals} 个目标")
                        // 标签（2026-10-17 批次 29 / R2 二期，v11）：与目标同一理由，必须计数告知
                        if (result.tags > 0) add("${result.tags} 个标签")
                        // 暂存账单（2026-12-03 批次 39 / R5，v12）：它们是「还没入账」的数据，必须计数告知
                        if (result.suspendedBills > 0) add("${result.suspendedBills} 条暂存账单")
                    }
                    Text("成功：" + parts.joinToString(" · "))
                    if (result.duplicates > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("已忽略：${result.duplicates} 条（与本地数据重复，保留本地）")
                    }
                    if (result.duplicateGoals > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("已忽略：${result.duplicateGoals} 个重复目标（保留本地）")
                    }
                    // 2026-09-24 批次 17（路线①）：v8 及更早备份里的分期计划与出账快照已随 DB v18 删除，
                    // 导入时整段忽略；必须显式告知条数，禁止静默丢弃（硬规则⑤）
                    if (result.legacyIgnored > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "已忽略：${result.legacyIgnored} 项不再支持的分期 / 出账快照数据（本版本已移除该功能）",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (result.skipped > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("跳过：${result.skipped} 条（类型无法识别）")
                    }
                    if (result.failures.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("失败：${result.failures.values.sum()} 条", color = MaterialTheme.colorScheme.error)
                        result.failures.forEach { (reason, count) ->
                            Text("· $reason：$count 条", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(text = "知道了", onClick = onDismiss)
        }
    )
}

/** 待二次确认的导入（uri + 展示用文件名） */
internal data class PendingImport(val uri: Uri, val fileName: String?)

/**
 * 取 SAF URI 的显示文件名（OpenableColumns）。
 * **不要用 uri.lastPathSegment**：文件选择器给的是文档 id（实测显示成「文件：4」）。
 * 取不到名字时返回 null，弹窗里就不显示这一行。
 */
internal fun displayNameOf(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
}.getOrNull()
