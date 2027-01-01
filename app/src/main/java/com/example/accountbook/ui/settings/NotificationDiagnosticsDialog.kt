package com.example.accountbook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.accountbook.data.local.NotificationDiagnosticDao
import com.example.accountbook.data.notification.NotificationShadeItem
import com.example.accountbook.data.preferences.NotificationDiagnosticEntry
import com.example.accountbook.data.preferences.NotificationDiagnostics
import com.example.accountbook.data.preferences.NotificationDropReason
import com.example.accountbook.data.preferences.UnknownBillSource
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.util.Formatters
import java.time.Instant

/**
 * 通知诊断弹窗（2026-10-06 批次 24 追加）。
 *
 * 用途：把「通知栏记账没有反应」变成可观察的事实——服务到底收没收到、收到了为什么没生成草稿。
 * 隐私口径：只存本机、不进备份、不上传；不在白名单的来源只记包名与次数，不记内容。
 *
 * 一级弹窗（设置页 → 本弹窗，屏幕上一层），用系统 AlertDialog。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NotificationDiagnosticsDialog(
    diagnostics: NotificationDiagnostics,
    shade: List<NotificationShadeItem>,
    shadeError: String?,
    rebindResult: String?,
    shadeScanned: Boolean,
    onClear: () -> Unit,
    onRetryConnect: () -> Unit,
    onRefreshShade: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("通知诊断") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "只存本机、不进备份、不上传。不在白名单的来源只记包名与次数，不记内容。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 重绑结果的就地兜底（2026-10-06）：居中提示已改成独立窗口、会盖在弹窗之上，
                // 这里再留一份文字，手机上多一个可读位置
                if (!rebindResult.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "重绑结果",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 结果是分点多行文案（2026-10-06）：逐行渲染，不能拼成一行（否则「按点换行」白做）
                    rebindResult.split("\n").forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "最近收到的白名单来源通知（最多 " + NotificationDiagnosticDao.LIMIT_RECENT + " 条）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (diagnostics.recent.isEmpty()) {
                    Text(
                        text = "还没有任何记录。这里如果连「监听服务已连接」都没有，说明系统根本没把通知回调交给本 App：" +
                            "请确认系统「通知使用权」里勾的是「记账本 Beta」，再把该权限关掉重新打开、重启手机后重试，" +
                            "并确保本 App 没被系统强杀、允许自启动。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    diagnostics.recent.forEach { entry -> RecentEntryRow(entry) }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "不在白名单、但收到过通知的来源（只记包名与次数）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "把下面的包名发我即可加入白名单；银行 App 的动账通知通常会出现在这里。通知内容一律不记录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (diagnostics.unknownSources.isEmpty()) {
                    Text(
                        text = "暂无",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    diagnostics.unknownSources.forEach { source -> UnknownSourceRow(source) }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "当前通知栏（手动读取，仅本次展示、不记录内容）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                when {
                    shadeError != null -> Text(
                        text = shadeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    !shadeScanned -> Text(
                        text = "点下方「读取通知栏」即可看到此刻还挂在通知栏里的通知" +
                            "（含刚发生、但没被监听到的那些）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    shade.isEmpty() -> Text(
                        text = "通知栏当前为空。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> shade.forEach { item -> ShadeItemRow(item) }
                }
            }
        },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppCapsuleButton(
                    text = "读取通知栏",
                    onClick = onRefreshShade,
                    style = AppButtonStyle.OUTLINED
                )
                AppCapsuleButton(
                    text = "复制诊断",
                    onClick = onCopyDiagnostics,
                    style = AppButtonStyle.OUTLINED
                )
                AppCapsuleButton(text = "关闭", onClick = onDismiss)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppCapsuleButton(
                    text = "重试连接",
                    onClick = onRetryConnect,
                    style = AppButtonStyle.OUTLINED
                )
                AppCapsuleButton(
                    text = "清空记录",
                    onClick = onClear,
                    style = AppButtonStyle.OUTLINED,
                    isDanger = true
                )
            }
        }
    )
}

@Composable
private fun RecentEntryRow(entry: NotificationDiagnosticEntry) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = Formatters.formatDateTime(Instant.ofEpochMilli(entry.occurredAt)) + " · " + entry.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        val amountText = entry.amountFen?.let { " · ¥" + Formatters.formatAmount(it) }.orEmpty()
        Text(
            text = NotificationDropReason.label(entry.reason) + amountText,
            style = MaterialTheme.typography.bodySmall,
            color = if (entry.reason == NotificationDropReason.PARSED) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        val raw = listOfNotNull(entry.title, entry.text).joinToString(" / ")
        if (raw.isNotBlank()) {
            Text(
                text = raw,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShadeItemRow(item: NotificationShadeItem) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = item.packageName + if (item.ongoing) "（常驻）" else "",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
        val raw = listOfNotNull(item.title, item.text).joinToString(" / ")
        Text(
            text = raw.ifBlank { "（读不到正文：可能是自定义通知布局）" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UnknownSourceRow(source: UnknownBillSource) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = source.packageName,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "共 " + source.count + " 条 · 最后 " + Formatters.formatDateTime(Instant.ofEpochMilli(source.lastSeen)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
