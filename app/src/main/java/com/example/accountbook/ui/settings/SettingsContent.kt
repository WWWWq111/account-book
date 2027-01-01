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
import com.example.accountbook.ui.badge.NewFeatureRegistry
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
import androidx.compose.foundation.ScrollState
import com.example.accountbook.ui.components.PlainSectionCard

/**
 * 设置页的 5 个分区卡（2026-10-22 从 `SettingsScreen` 原样抽出）：外观 / 显示与提醒 / 通知栏记账 / 目标 / 数据管理 / 更新 / DeepSeek。
 * 卡体、分区边框、条件渲染与 24dp 间距逐字未改；页面只负责弹窗状态与动作接线。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsContent(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    scrollState: ScrollState,
    onManageGoals: () -> Unit,
    onOpenNotificationPermissions: () -> Unit,
    onShowExport: () -> Unit,
    onImport: () -> Unit,
    onShowReport: () -> Unit,
    onShowFeatureToggles: () -> Unit,
    onShowHomeCards: () -> Unit,
    onShowIconDisplay: () -> Unit,
    onShowHomeSummaryStats: () -> Unit,
    onShowExclusionList: () -> Unit,
    onShowDiagnostics: () -> Unit,
    onShowAbout: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .imePadding()
            .imeNestedScroll()
            .padding(horizontal = 16.dp)
    ) {
        // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
        PlainSectionCard {
            // 批次 23：分区标题挪进边框内（与账户页一致：标题 16dp 内边距、标题→内容 8dp）
            SectionTitle("外观")
            Text("深色模式", style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(DarkModeOption.SYSTEM, DarkModeOption.LIGHT, DarkModeOption.DARK).forEach { mode ->
                    FilterChip(
                        selected = state.preferences.darkMode == mode,
                        onClick = { viewModel.setDarkMode(mode) },
                        label = { Text(DarkModeOption.label(mode)) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // 显示与提醒（2026-09-13 建立；批次 32 按「显示 / 通知 / 目标」拆成三个分区）：
        // 原来 7 个按钮挤在一个框里，用户要求分区。三个分区各自一个边框、各自的 ⓘ，
        // 说明按分区拆开（原来那份 8 行长说明塞在一起，谁看都找不到自己要的那条）。
        // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
        PlainSectionCard {
            // 批次 23：分区标题挪进边框内（与账户页一致：标题 16dp 内边距、标题→内容 8dp）
            SectionTitle(
                text = "显示与提醒",
                hintLines = listOf(
                    "这里的功能开关只影响界面显示，不改变任何金额与账目",
                    "到期提醒：首页与账户页顶部的目标提醒提示条",
                    "可用额度：信用账户行与信用详情里的「可用额度 ¥X / ¥Y」",
                    "首页卡片：首页顶部轮播显示哪几张卡片与显示顺序（最多 5 张，不改任何金额）",
                    "首页金额统计：首页顶部汇总卡上显示哪几项金额（最多 " +
                        HomeSummaryConfig.MAX_ITEMS + " 项，可排序与改名，不改任何金额）",
                    "图标显示：账户与分类列表里「图标 / 文字」怎么显示（只影响显示，不改任何金额）"
                ),
                hintDescription = "显示与提醒说明"
            )
            ActionRow("功能开关") { onShowFeatureToggles() }
            // 首页卡片（2026-09-23 批次 15）：与「功能开关」并列的一行，弹窗里配轮播的勾选与顺序
            ActionRow("首页卡片") { onShowHomeCards() }
            // 首页金额统计（2026-10-17 批次 29 / R4 轻档）：配汇总卡上的统计项 / 顺序 / 名称
            ActionRow("首页金额统计") { onShowHomeSummaryStats() }
            // 图标显示（2026-11-27 批次 37 / B6）：从「功能开关」弹窗独立出来，三选一互斥
            ActionRow("图标显示") { onShowIconDisplay() }
        }

        // 通知栏记账（批次 32 从「显示与提醒」拆出）：入口全部与「读通知」相关，
        // 子开关没开时整块不出现（正式版没有通知诊断，全关时这里就是空卡片）
        val showNotificationSection = BuildConfig.NOTIFICATION_DIAGNOSTICS ||
            state.preferences.notificationBillEnabled
        if (showNotificationSection) {
            Spacer(modifier = Modifier.height(24.dp))
            PlainSectionCard {
                SectionTitle(
                    text = "通知栏记账",
                    hintLines = listOf(
                        "从微信 / 支付宝 / 云闪付等通知里解析账单，先存为「待确认账单」，打开应用时确认后才入账（默认关，需在系统设置里授予通知使用权）",
                        "管理权限：逐项检查「通知使用权」是否已授予；没授予时任何通知都不会被读取",
                        "排除清单：通知栏记账的子功能（默认关）。开启后待确认账单可把营销 / 推广这类通知标为「已排除」，此后该应用的通知不再识别为账单"
                    ),
                    hintDescription = "通知栏记账说明"
                )
                // 通知诊断已移入「实验性」分区（2026-11-27 批次 37 / B2）
                // 管理权限（2026-10-06 追加）：仅在「通知栏记账」开启时显示，避免点进一个用不到的功能
                if (state.preferences.notificationBillEnabled) {
                    ActionRow("管理权限") { onOpenNotificationPermissions() }
                }
                // 排除清单（2026-10-17 批次 29 / R1）：通知栏记账的子功能，**子开关开启才显示入口**
                if (state.preferences.notificationBillEnabled &&
                    state.preferences.notificationExclusionEnabled
                ) {
                    ActionRow(
                        text = "排除清单",
                        showDot = NewFeatureRegistry.hasSettingsDot(
                            pending = state.preferences.pendingFeatureDots,
                            rowId = NewFeatureRegistry.ROW_EXCLUSION
                        )
                    ) {
                        // 打开弹窗等同已读：先清掉这条 A 类点，再打开（2026-12-03 批次 39 / R4）
                        viewModel.clearFeatureDot(NewFeatureRegistry.DOT_EXCLUSION_LEARN)
                        onShowExclusionList()
                    }
                }
            }
        }

        // 目标（批次 32 从「显示与提醒」拆出）：功能关闭时整块不出现，避免点进一个空功能
        if (state.preferences.goalEnabled) {
            Spacer(modifier = Modifier.height(24.dp))
            PlainSectionCard {
                SectionTitle(
                    text = "目标",
                    hintLines = listOf(
                        "目标：首页目标卡与目标管理入口（文字 / 攒钱 / 消费预算）；账单保存达到上限或目标时会提示",
                        "受「功能开关」里的「目标」开关控制，关闭后这块与首页目标卡一起隐藏"
                    ),
                    hintDescription = "目标说明"
                )
                ActionRow("管理目标") { onManageGoals() }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
        PlainSectionCard {
            // 批次 23：分区标题挪进边框内（与账户页一致：标题 16dp 内边距、标题→内容 8dp）
            SectionTitle("数据管理")
            Text(
                text = "当前共有 ${state.recordCount} 条账单记录",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            ActionRow("导出（JSON）") {
                onShowExport()
            }
            // 不限 MIME：按文件内容识别（仅本应用导出的 JSON 备份可导入）
            ActionRow("导入（JSON）") {
                onImport()
            }
            // 报表（2026-11-27 批次 37 / A1）：只读可读报告（HTML，可打印 PDF），不参与恢复
            ActionRow("导出报表（HTML）") {
                onShowReport()
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
        PlainSectionCard {
            // 批次 23：分区标题挪进边框内（与账户页一致：标题 16dp 内边距、标题→内容 8dp）
            SectionTitle("更新")
            Text(
                text = "当前版本 v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // 2026-10-21 批次 34 / N1：把「上次自动检查」显示出来。
            // 自动检查只在拿到远端版本信息时才写时间戳（失败/断网不写，当天会重试），
            // 所以这一行同时也是「自动检查到底有没有在跑」的可观测证据。
            val lastCheck = state.preferences.lastUpdateCheckMillis
            Text(
                text = if (lastCheck == null) "上次检查：从未"
                else "上次检查：" + Formatters.formatDate(java.time.Instant.ofEpochMilli(lastCheck)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            ActionRow("检查更新") { viewModel.checkForUpdate() }
            // 更新历史（2026-09-13 需求）：弹窗展示最近三个版本的更新内容
            ActionRow("查看更新历史") { viewModel.showUpdateHistory() }
            // 关于应用（含联系方式；2026-11-27 批次 37 / B5 起「联系我们」不再单独占一行，收进本弹窗）
            ActionRow("关于应用") { onShowAbout() }
        }

        // 实验性（2026-11-27 批次 37 / B1、B6）：从「功能开关」弹窗移出来的 DeepSeek 开关。
        // 它是外部 API、与记账无关，**默认关**；关掉只是隐藏下面的分区，不清 Key 与余额快照。
        Spacer(modifier = Modifier.height(24.dp))
        PlainSectionCard {
            SectionTitle(
                text = "实验性",
                hintLines = buildList {
                    add("实验性功能：默认关闭，需要网络与第三方服务，可能随时调整或下线")
                    add(
                        "DeepSeek API：打开后设置页最下方出现该分区，" +
                            "填写 Key 可查看账户余额与峰谷计费信息（只查询，不参与记账）"
                    )
                    // 通知诊断（2026-10-06 批次 24；2026-11-27 批次 37 / B2 从「通知栏记账」卡收进这里）：
                    // 只在测试版构建里存在，正式版连这一行说明都不会出现
                    if (BuildConfig.NOTIFICATION_DIAGNOSTICS) {
                        add("通知诊断：测试版专用排查入口，查看「收到通知却没生成账单」的原因，不参与记账")
                    }
                },
                hintDescription = "实验性说明"
            )
            // 通知诊断（测试版专用）：不删代码，只从常驻分区挪进实验性分区，默认收起注意力
            if (BuildConfig.NOTIFICATION_DIAGNOSTICS) {
                ActionRow("通知诊断（测试版）") { onShowDiagnostics() }
            }
            ToggleSettingRow(
                title = "DeepSeek API",
                checked = state.preferences.deepSeekEnabled,
                onCheckedChange = { viewModel.applyDeepSeekEnabled(it) },
                hintLines = listOf(
                    "打开后设置页最下方显示 DeepSeek API 分区：填写 Key 可查看账户余额与峰谷计费信息",
                    "关闭只是隐藏该分区，不清除已保存的 Key 与余额快照"
                ),
                hintDescription = "DeepSeek API 说明"
            )
        }

        // DeepSeek 分区（2026-09-18 批次 12）：功能开关关闭时整块隐藏；Key 与余额快照保留
        if (state.preferences.deepSeekEnabled) {
            Spacer(modifier = Modifier.height(24.dp))
            DeepSeekSection(
                apiKey = state.deepSeekApiKey,
                onApiKeyChange = viewModel::setDeepSeekApiKey,
                loading = state.deepSeekLoading,
                error = state.deepSeekError,
                balance = state.deepSeekBalance,
                consumption = state.deepSeekConsumption,
                onRefresh = viewModel::refreshDeepSeekBalance
            )
        }

        // 末尾留白 ≥ 悬浮按钮带（16–56dp）+ 间距
        Spacer(modifier = Modifier.height(88.dp))
    }
}
