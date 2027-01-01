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
import androidx.compose.material.icons.filled.CleaningServices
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.example.accountbook.data.backup.exportFileName
import com.example.accountbook.data.backup.ExportScope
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    /** 进入「目标」管理页（2026-09-16 需求 2） */
    onManageGoals: () -> Unit = {},
    /** 进入「管理权限」页（2026-10-06 追加）：通知栏记账的设备侧权限自查与引导 */
    onOpenNotificationPermissions: () -> Unit = {}
) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 排除清单（2026-12-06 存储重构）：来自独立 Room 库的行级数据，不再解 DataStore JSON
    val exclusionRules by viewModel.exclusionRules.collectAsStateWithLifecycle()
    // 第一份清单到达前不弹管理窗：空清单 ≠ 用户清空（见 SettingsViewModel.exclusionRulesLoaded）
    val exclusionRulesLoaded by viewModel.exclusionRulesLoaded.collectAsStateWithLifecycle()
    // 旧版自定义统计项迁移提示（2026-11-27 批次 37 / B7）：进入设置页时提示一次，随后置位不再出现
    val homeSummaryMigrationPending = state.preferences.homeSummaryMigrationPending
    LaunchedEffect(homeSummaryMigrationPending) {
        if (homeSummaryMigrationPending) viewModel.notifyHomeSummaryMigration()
    }
    var showExportDialog by remember { mutableStateOf(false) }
    // 导出范围与指定月份（v5.2.0）：弹窗关闭后仍需保留，SAF 选择器返回时按此导出
    var exportScope by remember { mutableStateOf(ExportScope.CURRENT_MONTH) }
    var exportMonth by remember { mutableStateOf(java.time.YearMonth.now()) }
    /** 导出报表（2026-11-27 批次 37 / A1）：HTML 可读报告，与 JSON 备份是两条独立链路 */
    var showReportDialog by remember { mutableStateOf(false) }
    /**
     * 等待落盘的报表区间（`起始|结束` 的 ISO 文本）：SAF 选择器返回后才知道 uri，因此先把区间存下来。
     *
     * 用 rememberSaveable 而不是 remember：回调要跨越 Activity 结果返回，进程被回收后重建时
     * remember 会丢值，导致「选好文件名却什么都没发生」。参数真的丢了要明确提示重试（硬规则④）。
     */
    var pendingReportRangeText by rememberSaveable { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    /** 功能开关弹窗（2026-09-13）：到期提醒 / 可用额度这类可选显示功能统一收在这里 */
    var showFeatureToggles by remember { mutableStateOf(false) }
    /** 首页卡片弹窗（2026-09-23 批次 15；批次 17 R3 移除自动播放与间隔）：轮播的启用项 / 顺序 */
    var showHomeCards by remember { mutableStateOf(false) }
    /** 图标显示弹窗（2026-11-27 批次 37 / B6）：三选一互斥，从「功能开关」弹窗独立出来 */
    var showIconDisplay by remember { mutableStateOf(false) }
    /** 排除清单管理弹窗（2026-10-17 批次 29 / R1）：通知栏记账的子功能，默认关 */
    var showExclusionList by remember { mutableStateOf(false) }
    /** 首页金额统计弹窗（2026-10-17 批次 29 / R4 轻档） */
    var showHomeSummaryStats by remember { mutableStateOf(false) }
    /** 待二次确认的导入文件（2026-09-12 需求）：选完文件先弹提醒弹窗，确认后才写库 */
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    /**
     * 强制提醒「只强制一次」的作用域（2026-09-12 用户要求）：导入的宿主是**设置页**，
     * 因此同一次停留在设置页内只强制一次；离开设置页（本页重组被销毁）后标记自动重置。
     */
    var importReminded by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    /** 通知诊断弹窗（2026-10-06 批次 24 追加）：本机查看「收到但为什么没生成账单」 */
    var showDiagnostics by remember { mutableStateOf(false) }
    val toast = LocalAppToast.current
    // 文件名解析与「关于应用」里的邮箱跳转都要 Context
    val context = LocalContext.current

    // 一次性消费消息：先清空状态再展示，避免切走 tab 时协程取消导致 message 残留、返回后重播
    LaunchedEffect(Unit) {
        viewModel.state.collect { s ->
            s.message?.let { message ->
                viewModel.consumeMessage()
                // 设置页消息未携带类型，按关键字粗略判色：失败/错误类→红，成功/已完成→主色，其余中性
                val severity = when {
                    message.contains("失败") || message.contains("错误") || message.contains("不足") ->
                        ToastSeverity.ERROR
                    message.contains("成功") || message.contains("已") -> ToastSeverity.SUCCESS
                    else -> ToastSeverity.INFO
                }
                toast?.show(message, severity)
            }
        }
    }

    // 导出只有 JSON 一种格式（v5.9.11 起 CSV 整体退役）
    // 报表（HTML）落盘：SAF 选择器返回后按暂存区间生成
    val createReport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/html")
    ) { uri ->
        val rangeText = pendingReportRangeText
        pendingReportRangeText = null
        val range = rangeText?.let(::parseReportRange)
        if (uri != null) {
            if (range != null) {
                viewModel.exportReport(uri, range.first, range.second)
            } else {
                // 区间没存住（进程回收等）：不许静默返回，明确让用户重来一次
                toast?.show("导出区间已丢失，请重新选择区间再导出", ToastSeverity.ERROR)
            }
        }
    }
    val createJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.export(it, exportScope, exportMonth) }
    }
    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            // 文件名在这里就解析好（SAF 的 lastPathSegment 往往是文档 id，直接拿来显示会变成「文件：4」）
            val pending = PendingImport(uri, displayNameOf(context, uri))
            // 二次确认（2026-09-12）：本次停留在设置页内首次选完文件才弹提醒；已提醒过就直接导入
            if (importReminded) {
                viewModel.import(pending.uri)
            } else {
                importReminded = true
                pendingImport = pending
            }
        }
    }

    state.updateInfo?.let { info ->
        VersionUpdateDialog(
            info = info,
            progress = state.updateProgress,
            onDismiss = viewModel::dismissUpdate,
            onDownload = viewModel::downloadUpdate
        )
    }

    if (showExportDialog) {
        ExportDataDialog(
            selectedScope = exportScope,
            selectedMonth = exportMonth,
            onScopeChange = { exportScope = it },
            onMonthChange = { exportMonth = it },
            onExportJson = {
                showExportDialog = false
                createJson.launch(exportFileName(exportScope, exportMonth, "json"))
            },
            onDismiss = { showExportDialog = false }
        )
    }
    if (showReportDialog) {
        ReportExportDialog(
            today = java.time.LocalDate.now(),
            onExport = { start, endInclusive ->
                pendingReportRangeText = "$start|$endInclusive"
                showReportDialog = false
                createReport.launch(reportFileName(start, endInclusive))
            },
            onDismiss = { showReportDialog = false }
        )
    }
    if (showDeleteConfirm) {
        ClearAllDataDialog(
            onConfirm = { viewModel.deleteAllRecords() },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    // 强制提醒弹窗：从页面触发 → 一级弹窗（系统 AlertDialog）
    pendingImport?.let { pending ->
        ConfirmActionDialog(
            title = "确认导入备份",
            // 改后状态（2026-09-13 统一要求）：把「本地已有多少 → 这次要做什么」标出来
            results = listOf(
                ConfirmLine(
                    text = "本地账单 ${state.recordCount} 条",
                    mark = ConfirmMark(text = "合并导入", symbol = ConfirmSymbol.CHECK)
                )
            ),
            lines = buildList {
                pending.fileName?.let { add("文件：$it") }
                add("将把文件里的账单与账户写入本机账目")
                add("按业务字段完全相同的账单会跳过并保留本地数据，重复导入同一份备份不会重复记账")
                add("导入完成后会给出「导入结果」明细（成功 / 重复 / 失败）")
            },
            confirmText = "开始导入",
            onConfirm = {
                pendingImport = null
                viewModel.import(pending.uri)
            },
            onDismiss = { pendingImport = null }
        )
    }

    state.importError?.let { error ->
        AlertDialog(
            onDismissRequest = viewModel::consumeImport,
            title = { Text("导入失败") },
            text = { Text(error) },
            confirmButton = {
                AppCapsuleButton(text = "知道了", onClick = viewModel::consumeImport)
            }
        )
    }
    state.importResult?.let { result ->
        ImportResultDialog(result = result, onDismiss = viewModel::consumeImport)
    }

    // 更新历史弹窗（2026-09-13 需求）：最近三个版本，按行展示；无网络时就地提示
    if (state.updateHistoryVisible) {
        UpdateHistoryDialog(
            entries = state.updateHistory,
            loading = state.updateHistoryLoading,
            error = state.updateHistoryError,
            onDismiss = viewModel::dismissUpdateHistory
        )
    }

    if (showDiagnostics && BuildConfig.NOTIFICATION_DIAGNOSTICS) {
        NotificationDiagnosticsDialog(
            diagnostics = state.notificationDiagnostics,
            shade = state.notificationShade,
            shadeError = state.notificationShadeError,
            shadeScanned = state.notificationShadeScanned,
            rebindResult = state.notificationRebindResult,
            onClear = { viewModel.clearNotificationDiagnostics() },
            onRetryConnect = { viewModel.retryNotificationListener() },
            onRefreshShade = { viewModel.refreshNotificationShade() },
            onCopyDiagnostics = { viewModel.copyNotificationDiagnostics() },
            onDismiss = { showDiagnostics = false }
        )
    }

    if (showAbout) {
        AboutAppDialog(
            onDismiss = { showAbout = false },
            onClearAll = {
                showAbout = false
                showDeleteConfirm = true
            }
        )
    }

    if (showFeatureToggles) {
        // 一级弹窗（从页面打开，屏幕上只有它一层）
        FeatureTogglesDialog(
            preferences = state.preferences,
            onConfirm = { toggles ->
                viewModel.applyFeatureToggles(toggles)
                showFeatureToggles = false
            },
            onDismiss = { showFeatureToggles = false }
        )
    }

    if (showHomeSummaryStats) {
        // 2026-11-27 批次 37 / B7：自定义项编辑器退役，弹窗只看预设项，不再懒加载全量账单
        HomeSummaryStatsDialog(
            initial = state.preferences.toHomeSummaryStats(),
            onConfirm = { items ->
                viewModel.applyHomeSummaryStats(items)
                showHomeSummaryStats = false
            },
            onDismiss = { showHomeSummaryStats = false }
        )
    }

    if (showExclusionList && exclusionRulesLoaded) {
        // 一级弹窗（从页面打开，屏幕上只有它一层）；草稿态 + 「确认」生效，不改金额故无强制提醒
        NotificationExclusionDialog(
            rules = exclusionRules,
            // 2026-12-03 批次 39 / R2：保存失败必须留在弹窗里就地提示，因此不在提交时立刻关弹窗，
            // 由弹窗在 onResult(null) 后自己调 onDismiss()
            onApply = { rules, onResult -> viewModel.applyExclusionRules(rules, onResult) },
            onDismiss = { showExclusionList = false }
        )
    }

    if (showIconDisplay) {
        // 一级弹窗（从页面打开，屏幕上只有它一层）；草稿态 + 「确认」生效，不改金额故无强制提醒
        IconDisplayDialog(
            current = state.preferences.iconDisplayMode,
            onConfirm = { mode ->
                viewModel.applyIconDisplayMode(mode)
                showIconDisplay = false
            },
            onDismiss = { showIconDisplay = false }
        )
    }

    if (showHomeCards) {
        // 一级弹窗（从页面打开，屏幕上只有它一层）；草稿态 + 「确认」生效，不改金额故无强制提醒
        HomeCardsDialog(
            preferences = state.preferences,
            onConfirm = { carousel ->
                viewModel.applyHomeCarousel(carousel)
                showHomeCards = false
            },
            onDismiss = { showHomeCards = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                actions = {
                    // 「扫把」清空全部 A 类红点；没有未读时禁用并弱化（2026-12-03 批次 39 / R4）。
                    // 暂存账单的 B 类点不归它管，只有账单转正才消失。
                    val hasFeatureDot = NewFeatureRegistry.hasSettingsDot(
                        pending = state.preferences.pendingFeatureDots
                    )
                    IconButton(
                        onClick = { viewModel.clearAllFeatureDots() },
                        enabled = hasFeatureDot
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CleaningServices,
                            contentDescription = "清除全部红点",
                            tint = if (hasFeatureDot) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            }
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        // 页面内容 + 悬浮「返回顶部」按钮共用一个 Box（按钮固定在右下角）
        val scrollState = rememberScrollState()
        val showScrollToTop by rememberScrollToTopVisible(scrollState)
        val scrollScope = rememberCoroutineScope()
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        SettingsContent(
            state = state,
            viewModel = viewModel,
            scrollState = scrollState,
            onManageGoals = onManageGoals,
            onOpenNotificationPermissions = onOpenNotificationPermissions,
            onShowExport = { showExportDialog = true },
            onImport = { openDocument.launch(arrayOf("*/*")) },
            onShowReport = { showReportDialog = true },
            onShowFeatureToggles = { showFeatureToggles = true },
            onShowHomeCards = { showHomeCards = true },
            onShowIconDisplay = { showIconDisplay = true },
            onShowHomeSummaryStats = { showHomeSummaryStats = true },
            onShowExclusionList = { showExclusionList = true },
            onShowDiagnostics = { showDiagnostics = true },
            onShowAbout = { showAbout = true }
        )

        // 返回顶部：设置页没有悬浮按钮，直接贴右下角
        ScrollToTopButton(
            visible = showScrollToTop,
            onClick = { scrollScope.launch { scrollState.animateScrollTo(0) } },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        )
        }
    }
}

/** 解析报表区间（`起始|结束` 的 ISO 文本）；损坏或缺失返回 null，由调用方明确提示重试。 */
private fun parseReportRange(text: String): Pair<java.time.LocalDate, java.time.LocalDate>? {
    val parts = text.split("|")
    if (parts.size != 2) return null
    return runCatching {
        java.time.LocalDate.parse(parts[0]) to java.time.LocalDate.parse(parts[1])
    }.getOrNull()
}
