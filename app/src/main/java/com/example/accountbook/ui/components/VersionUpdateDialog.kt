package com.example.accountbook.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.accountbook.data.update.DownloadProgress
import com.example.accountbook.data.update.UpdateInfo
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.util.Formatters

/** 更新弹窗单次最多展示的 changelog 行数，超出部分折叠提示 */
private const val MAX_CHANGELOG_LINES = 6

/**
 * 版本更新对话框：展示更新说明，下载中显示进度条与**下载速度**（进度条下方右侧，2026-10-17 批次 29 / R3）。
 * 非弹窗区域由 AppRoot 灰色蒙版拦截，仅按钮可关闭（避免错过更新）。
 *
 * 点击「立即更新」前检查「安装未知应用」授权（Android 8+ 硬性要求）：
 * 未授权时跳转系统设置引导开启，提示返回后重试。
 */
@Composable
fun VersionUpdateDialog(
    info: UpdateInfo,
    progress: DownloadProgress?,   // null = 尚未开始下载
    onDismiss: () -> Unit,
    onDownload: () -> Unit
) {
    val activeProgress = progress
    val downloading = activeProgress != null
    val context = LocalContext.current
    var showPermissionHint by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { /* 仅按钮可关闭，返回键/点击外部均不关闭 */ },
        title = { Text("发现新版本 v${info.versionName}") },
        text = {
            // 2026-09-11 排查修复：正文改用 DialogScrollColumn（内容超高时只滚正文，标题与按钮固定）。
            // 该弹窗「仅按钮可关闭」，横屏 / 大字号下 changelog 变长会把按钮挤出屏幕 → 用户退不出去。
            DialogScrollColumn {
                // 更新说明按行分点展示，最多 6 条，超出折叠提示（规则见 docs/发布规则）
                val changelogLines = info.changelog.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                if (changelogLines.isEmpty()) {
                    Text("修复与体验优化", style = MaterialTheme.typography.bodyMedium)
                } else {
                    changelogLines.take(MAX_CHANGELOG_LINES).forEach { line ->
                        Row(modifier = Modifier.padding(vertical = 2.dp)) {
                            Text("· ", style = MaterialTheme.typography.bodyMedium)
                            // 2026-09-11 排查修复：单条说明过长时最多两行 + 省略号，避免一条挤满整个弹窗
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (changelogLines.size > MAX_CHANGELOG_LINES) {
                        Text(
                            text = "… 等 ${changelogLines.size} 条更新内容",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (activeProgress != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    val fraction = activeProgress.fraction
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        // 服务端没给 Content-Length：比例不可知，进度条退化为不确定态
                        // （旧实现此时一次回调都不发，进度条恒 0%，见 UpdateDownloader）
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    // 需求：进度条下方**右侧**显示下载速度 ⇒ 左侧百分比 + 右侧速度
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = fraction?.let { "下载中 ${(it * 100).toInt()}%" } ?: "下载中…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = activeProgress.bytesPerSecond?.let { Formatters.formatSpeed(it) } ?: "测速中…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (showPermissionHint && !downloading) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "已跳转系统设置，请开启「允许安装未知应用」后返回，再点立即更新",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = if (downloading) "下载中…" else "立即更新",
                enabled = !downloading,
                onClick = {
                    if (context.packageManager.canRequestPackageInstalls()) {
                        onDownload()
                    } else {
                        showPermissionHint = true
                        // Android 8+（minSdk 26）无需版本判断；个别 ROM 可能无此设置页
                        val granted = runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }.isSuccess
                        if (!granted) {
                            showPermissionHint = false
                            onDownload() // 兜底：走原流程由系统安装器提示
                        }
                    }
                }
            )
        },
        dismissButton = {
            if (!info.force && !downloading) {
                AppCapsuleButton(
                    text = "稍后",
                    onClick = onDismiss,
                    style = AppButtonStyle.OUTLINED
                )
            }
        }
    )
}
