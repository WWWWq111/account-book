package com.example.accountbook.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeNestedScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.BuildConfig
import com.example.accountbook.data.backup.BackupManager
import com.example.accountbook.data.backup.exportFileName
import com.example.accountbook.data.backup.ExportScope
import com.example.accountbook.domain.model.HomeSummaryConfig
import com.example.accountbook.domain.model.NotificationExclusion
import com.example.accountbook.data.preferences.toHomeSummaryStats
import com.example.accountbook.data.preferences.DarkModeOption
import com.example.accountbook.di.AppContainer
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.ConfirmActionDialog
import com.example.accountbook.ui.components.ConfirmLine
import com.example.accountbook.ui.components.ConfirmMark
import com.example.accountbook.ui.components.ConfirmSymbol
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.sectionBorder
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.VersionUpdateDialog
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.launch
import java.time.YearMonth

/**
 * 设置页的三个独立弹窗（2026-10-22 从 `SettingsScreen` 原样抽出）：导出范围 / 清空账目 / 关于应用。
 * 弹窗正文、按钮文案与层级逐字未改；页面只负责把局部状态与 ViewModel 动作传进来。
 *
 * 2026-11-27 批次 37 / B5：原先并列的「联系我们」弹窗并入「关于应用」（代码里本来就没有
 * 「使用指南」入口，见 `ui/AGENTS.md`；凭空造一份指南正文违反「不得新增未经验证的内容」）。
 */

/** 公开仓库地址；发布前请把占位用户名替换为实际的 GitHub 用户名。 */
private const val PROJECT_URL = "https://github.com/your-github-username/account-book"
private const val ISSUES_URL = "$PROJECT_URL/issues"

@Composable
internal fun ExportDataDialog(
    selectedScope: ExportScope,
    selectedMonth: YearMonth,
    onScopeChange: (ExportScope) -> Unit,
    onMonthChange: (YearMonth) -> Unit,
    onExportJson: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text("导出数据") },
        text = {
            // 2026-09-11 排查修复：改用 DialogScrollColumn（内容超高只滚正文，按钮固定），
            // 横屏 / 大字号下「导出范围 + 格式」两段内容曾把弹窗底部按钮挤出屏幕
            DialogScrollColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("导出范围", style = MaterialTheme.typography.bodySmall)
                    InfoHint(
                        lines = listOf(
                            "本月收支 / 指定月份：只导出所选时段的账单，账户余额按当前快照导出",
                            "全量：导出全部账单与账户",
                            "在其它设备导入后，账户余额只在该账户本地没有任何账单时按文件恢复；本地已有账单的账户一律保持本地余额",
                            "「清空全部账目」后的恢复路径：全量 JSON 备份不会随清空丢失，清空后再导入即可；导入是合并语义（重复目标保留本地、账户余额只在本地没有相关账单时按文件恢复），不会覆盖本地已有账目"
                        ),
                        contentDescription = "导出范围说明",
                        dialogDepth = 1    // 所在弹窗是一级 → 本说明弹窗为二级
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportScope.entries.forEach { scope ->
                        FilterChip(
                            selected = selectedScope == scope,
                            onClick = { onScopeChange(scope) },
                            label = { Text(scope.label) }
                        )
                    }
                }
                if (selectedScope == ExportScope.MONTH) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onMonthChange(selectedMonth.minusMonths(1)) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上个月")
                        }
                        Text(
                            text = Formatters.formatMonth(selectedMonth),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onMonthChange(selectedMonth.plusMonths(1)) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下个月")
                        }
                    }
                }


                // v5.9.11 起 CSV 整体退役：备份与恢复只保留 JSON（完整数据备份）
                Text("导出格式", style = MaterialTheme.typography.bodySmall)
                AppCapsuleButton(
                    text = "JSON（完整数据备份）",
                    onClick = {
                        onDismiss()
                        onExportJson()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    style = AppButtonStyle.OUTLINED
                )
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "取消",
                onClick = { onDismiss() },
                style = AppButtonStyle.OUTLINED
            )
        }
    )
}

@Composable
internal fun ClearAllDataDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text("清空全部账目") },
        text = {
            // 2026-09-18 用户要求：结论句分点显示（一屏能读完四条，不再挤成一段长句）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "将删除所有账单记录",
                    "所有已激活账户的余额 / 信用待还清零",
                    "已生成的暂存账单也一并删除（它们本来就没有入账，留着会变成无法解释的孤儿数据）",
                    "账户、分类、图标与目标等设置保留",
                    "此操作不可恢复；要恢复账目，请先用「导出数据」备份，清空后再「导入数据」"
                ).forEach { line ->
                    Text("• $line", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "删除",
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                isDanger = true
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = { onDismiss() }, style = AppButtonStyle.OUTLINED)
        }
    )
}

@Composable
internal fun AboutAppDialog(onDismiss: () -> Unit, onClearAll: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text("关于应用") },
        text = {
            // 2026-09-11 排查修复：正文改用 DialogScrollColumn，内容（简介/技术栈/许可/清空入口）
            // 超高时可以滚动，关闭按钮始终可见
            DialogScrollColumn {
                Text(
                    text = "记账本",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "版本 v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "个人日常记账应用，本地优先：数据全部保存在本机，无需登录与联网，支持离线记账与 JSON 备份。",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "技术栈：Kotlin · Jetpack Compose · Room",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "开源许可：MIT",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "项目地址：$PROJECT_URL",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(12.dp))
                // 开源后统一引导到 GitHub Issues，不再公开个人邮箱
                Text(
                    text = "问题反馈",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "遇到问题或有建议，请在 GitHub Issues 中反馈",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "GitHub Issues",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        // 整体包 runCatching：没有可用的浏览器时跳转失败不崩溃也不提示
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(ISSUES_URL)
                                )
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(12.dp))
                AppCapsuleButton(
                    text = "清空全部数据",
                    onClick = {
                        onDismiss()
                        onClearAll()
                    },
                    style = AppButtonStyle.OUTLINED,
                    isDanger = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            AppCapsuleButton(text = "关闭", onClick = { onDismiss() }, style = AppButtonStyle.OUTLINED)
        }
    )
}

