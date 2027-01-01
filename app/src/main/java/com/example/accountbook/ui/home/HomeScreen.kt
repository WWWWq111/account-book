package com.example.accountbook.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.data.preferences.HomeCardId
import com.example.accountbook.data.preferences.HomeCarousel
import com.example.accountbook.data.preferences.HomeCarouselConfig
import com.example.accountbook.domain.model.HomeSummaryConfig
import com.example.accountbook.domain.model.HomeSummaryItem
import com.example.accountbook.domain.model.HomeSummaryStat
import com.example.accountbook.data.preferences.toHomeCarousel
import com.example.accountbook.data.preferences.toHomeSummaryStats
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.ui.bills.SuspendedBillDetailDialog
import com.example.accountbook.ui.bills.SuspendedRecordListItem
import com.example.accountbook.ui.components.BillRow
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.CreateAccountHintDialog
import com.example.accountbook.ui.components.AppCarousel
import com.example.accountbook.ui.components.DeleteRecordConfirmDialog
import com.example.accountbook.ui.components.DayRolloverEffect
import com.example.accountbook.ui.components.DueReminderBar
import com.example.accountbook.ui.components.HomeNoticeBar
import com.example.accountbook.ui.components.DueReminderViewModel
import com.example.accountbook.ui.components.EmptyState
import com.example.accountbook.ui.components.RecordListItem
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.needsVerticalScroll
import com.example.accountbook.ui.components.SwipeToDeleteBox
import com.example.accountbook.ui.components.RecordDetailDialog
import com.example.accountbook.ui.components.LocalAppBusy
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.ui.goal.GoalHomeCard
import com.example.accountbook.ui.goal.GoalViewModel
import com.example.accountbook.ui.goal.shouldScroll
import com.example.accountbook.util.accountLabelById
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.launch

/** 「最近账单」固定条数：正式账单与暂存账单合并后仍只展示 10 条 */
private const val RECENT_BILL_ROWS = 10

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onAddRecord: () -> Unit,
    onRecordClick: (Long) -> Unit,
    onGoAccounts: () -> Unit,
    /** 目标卡「管理」与目标提醒点按：进入目标管理页（2026-09-16 需求 2） */
    onManageGoals: () -> Unit = {},
    /** 暂存账单「编辑并转为正式账单」：进入暂存账单编辑页（2026-12-03 批次 39 / R5） */
    onEditSuspendedBill: (Long) -> Unit = {}
) {
    val viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory)
    // 到期提醒（第三批 A4）：与账户页共用同一套口径的独立数据源
    val reminderViewModel: DueReminderViewModel = viewModel(factory = DueReminderViewModel.Factory)
    val reminderState by reminderViewModel.uiState.collectAsStateWithLifecycle()
    // 目标（2026-09-16 需求 2）：首页目标卡与提醒条共用同一套进度口径
    val goalViewModel: GoalViewModel = viewModel(factory = GoalViewModel.Factory)
    val goalState by goalViewModel.state.collectAsStateWithLifecycle()
    val preferences by container.preferencesRepository.preferences.collectAsStateWithLifecycle(initialValue = null)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    // 2026-09-11 排查修复：刷新结果（失败文案，成功为 null）——失败时不能再提示「数据已刷新」
    val refreshError by viewModel.refreshError.collectAsStateWithLifecycle()
    val toast = LocalAppToast.current
    // 2026-09-11 排查修复：页面常驻前台跨过零点时不重建，窗口会停在旧日期。
    // 进入/恢复可见时立即校正一次（覆盖「早上从后台切回来」），之后每 30s 一次；
    // syncToday 内部是纯日期比较，日期没变时不做任何重算（见 DayRolloverEffect）。
    DayRolloverEffect {
        viewModel.syncToday()
        // 到期提醒也按「今天」重算：跨天后「还剩 N 天」与提醒集合都要跟着变
        reminderViewModel.syncToday()
        // 目标进度也随「今天」重算（消费上限的周期窗口会滚动）
        goalViewModel.syncToday()
    }


    // 刷新期间用应用级蒙版（连底部导航与 FAB 一起挡住），结束后给一条居中提示
    val busy = LocalAppBusy.current
    var wasRefreshing by remember { mutableStateOf(false) }
    // refreshError 也作为 key：读库失败时先更新结果、再复位刷新标记，两次状态变化都各自触发一次
    // effect；真正弹提示的是「刷新标记归位」那一次，读到的一定是本次刷新的结果
    LaunchedEffect(isRefreshing, busy, refreshError) {
        if (isRefreshing) {
            busy?.start("正在刷新数据…")
        } else {
            busy?.stop()
            if (wasRefreshing) {
                val error = refreshError
                if (error != null) {
                    toast?.showOrIgnore(error, ToastSeverity.ERROR)
                } else {
                    toast?.showOrIgnore("数据已刷新", ToastSeverity.SUCCESS)
                }
            }
        }
        wasRefreshing = isRefreshing
    }
    // 离开首页时确保蒙版收起，避免残留挡住其它页面
    DisposableEffect(busy) {
        onDispose { busy?.stop() }
    }

    // 金额默认隐藏，避免开屏泄露，点眼睛切换显示
    var showAmounts by rememberSaveable { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Record?>(null) }
    // 任意账单：点击打开详情弹窗（编辑/删除入口）；只存 id，弹窗内容随列表实时刷新
    var detailTargetId by remember { mutableStateOf<Long?>(null) }
    var showCreateAccountHint by remember { mutableStateOf(false) }
    var breakdown by remember { mutableStateOf<BreakdownSpec?>(null) }
    val hasActivatedAccount = state.accounts.any { it.parentId != null && it.isActivated && !it.isSavings }
    // 返回顶部（2026-09-13 需求）：滚动状态由页面持有，按钮显隐与点击见 ui/components/ScrollToTopButton.kt
    val listState = rememberLazyListState()
    // 列表最多 10 条，沿用默认阈值 8 几乎永远不会出现；4 条≈一屏，滚过一屏即出现
    val showScrollToTop by rememberScrollToTopVisible(listState, thresholdItems = 4)
    val scrollScope = rememberCoroutineScope()
    // 分类/账户标签映射（列表项与转账详情弹窗共用）
    val categoryMap = remember(state.categories) { state.categories.associateBy { it.id } }
    val accountLabelMap = remember(state.accounts) { accountLabelById(state.accounts) }
    // 最近账单 = 正式账单 + 暂存账单合并排序（2026-12-03 批次 39 / R5）。
    // 暂存只影响列表可见性，不参与任何金额汇总；条数口径仍是 10 条。
    val recentRows = remember(state.recentRecords, state.recentSuspended) {
        (state.recentRecords.map { BillRow.RecordRow(it) } + state.recentSuspended.map { BillRow.SuspendedRow(it) })
            .sortedWith(compareByDescending<BillRow> { it.sortTime }.thenByDescending { it.sortId })
            .take(RECENT_BILL_ROWS)
    }
    var suspendedDetailTarget by remember { mutableStateOf<SuspendedBill?>(null) }
    var deleteSuspendedTarget by remember { mutableStateOf<SuspendedBill?>(null) }

    // 首页卡片轮播配置（2026-09-23 批次 15 / 阶段 2）：卡片顺序 / 启用项
    // 全部来自偏好（DataStore，**不进备份**）；偏好还没读到时用默认值 [总余额, 目标]。
    // 批次 17 R3 已移除自动播放与切换间隔，轮播只响应手动左右滑动。
    val carousel = preferences?.toHomeCarousel() ?: HomeCarousel()
    // 首页汇总卡的金额统计配置（2026-10-17 批次 29 / R4 轻档）：默认 = 现状四项、顺序不变
    val summaryStats = preferences?.toHomeSummaryStats() ?: HomeSummaryConfig.DEFAULT_ITEMS
    // 目标卡是否可渲染：功能关闭或没有进行中目标 → 该页自动跳过、不占位（D5）
    val activeGoals = goalState.active
    val goalPageAvailable = (preferences?.goalEnabled != false) && activeGoals.isNotEmpty()
    // 实际轮播的页面（去重 / 丢弃未知 id / 跳过不可渲染的卡；一页不剩时兜底总余额卡）
    val carouselPages = remember(carousel.cards, goalPageAvailable) {
        HomeCarouselConfig.visibleCards(carousel.cards, goalPageAvailable)
    }

    Scaffold(
        topBar = {
            // 简化处理：使用空 TopAppBar 占位，后续可加标题栏
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            // 首页固定布局：汇总卡与「最近账单」标题固定，仅账单区可滚动
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp)
            ) {
                // 到期提醒提示条固定在页面顶部（汇总卡之上），无提醒时不占位
                DueReminderBar(
                    reminders = reminderState.reminders,
                    onDismiss = { reminderViewModel.dismiss(it.key) },
                    // 2026-09-24 批次 17：信用 / 分期到期提醒已下线，提醒条只剩目标提醒 → 一律进目标页
                    onClick = { onManageGoals() }
                )
                // 备份提醒（2026-10-22 批次 35 / N2）：超过 30 天没导出、或从未导出时出现；
                // 点 ✕ 当天不再出现（跨天恢复）。不改任何账目数据。
                val backupDays by viewModel.backupNoticeDays.collectAsStateWithLifecycle()
                backupDays?.let { days ->
                    HomeNoticeBar(
                        text = if (days < 0) "还没有导出过备份，换机会丢账目" else "已 $days 天没有导出备份",
                        onDismiss = { viewModel.dismissBackupNotice() }
                    )
                }
                // 暂存账单提示（2026-12-03 批次 39 / R5）：有暂存未入账时出现，点 ✕ 当天不再提示
                val suspendedCount by viewModel.suspendedNoticeCount.collectAsStateWithLifecycle()
                suspendedCount?.let { count ->
                    HomeNoticeBar(
                        text = "有 $count 条暂存账单未入账，去账单页处理",
                        onDismiss = { viewModel.dismissSuspendedNotice() }
                    )
                }
                // 首页卡片轮播（2026-09-23 批次 15 / 阶段 1）：汇总卡与目标卡各占一页，
                // 默认顺序 [总余额, 目标]（D2，汇总卡仍是一整张，不拆）。
                // · 循环 / 手动左右滑动 / 定高 / 页内滚动都在 `ui/components/Carousel.kt` 里（批次 17 R3 移除自动播放）；
                // · 只剩一页时组件退化成普通卡片（不显示指示点）；
                // · 容器高度**固定为汇总卡（OverviewCard）的自然高度**（heightAnchor 指定），
                //   目标卡更高时在其页内纵向滚动、不撑高整个轮播；
                // · 目标卡 ≤ MAX_FILLED_GOALS 个且**装得下**时用回传的锚定高度撑满且不滚动，
                //   装不下（或 > 该数量）时页内滚动（批次 18 R1 修订）；
                // · showAmounts 是首页级状态，天然跨页生效（每页都读它）。
                AppCarousel(
                    items = carouselPages,
                    keyOf = { it.name },
                    modifier = Modifier.fillMaxWidth(),
                    // 高度锚点 = 汇总卡：用户把目标卡拖到第一位时，容器高度**仍**取汇总卡，
                    // 避免「第一页换人」后高度跟着目标卡的内容变化
                    heightAnchor = { it == HomeCardId.BALANCE },
                    // 滚动口径：目标页按「装得下不滚、装不下滚」判定（批次 18 R1 修订，
                    // 不再看目标数——≤3 个但真的超出时也必须滚动，不允许静默裁字）；其它页沿用默认「严格高于容器才滚」。
                    // 目标页的撑满高度走 content 的第二个参数（锚定容器高度）。
                    needsScroll = { card, naturalHeightPx, containerHeightPx ->
                        if (card == HomeCardId.GOAL) {
                            shouldScroll(naturalHeightPx, containerHeightPx)
                        } else {
                            needsVerticalScroll(naturalHeightPx, containerHeightPx)
                        }
                    }
                ) { card, containerHeight ->
                    when (card) {
                        HomeCardId.BALANCE -> OverviewCard(
                            state = state,
                            stats = summaryStats,
                            showAmounts = showAmounts,
                            onToggleAmounts = { showAmounts = !showAmounts },
                            onRefresh = viewModel::refresh,
                            onShowBreakdown = { breakdown = it }
                        )
                        // 首页目标卡（2026-09-16 需求 2 / D5；2026-09-23 批次 15 不再截断）：
                        // 渲染全部进行中目标，容器高度由轮播回传，≤3 个时撑满、>3 个时在页内上下滑动；
                        // 「管理目标」图标在卡片内首个目标的名称行右侧（不再走轮播固定层）
                        HomeCardId.GOAL -> GoalHomeCard(
                            rows = activeGoals,
                            onManage = onManageGoals,
                            containerHeight = containerHeight
                        )
                    }
                }
                Text(
                    text = "最近账单",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    // 底部留白 ≥ 悬浮按钮带（84–124dp）+ 间距，避免最后一条账单被按钮压住
                    contentPadding = PaddingValues(bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (recentRows.isEmpty()) {
                        item {
                            EmptyState(
                                if (hasActivatedAccount) {
                                    "暂无账单，点击右下角记一笔"
                                } else {
                                    "请先在账户页创建账户，再点击右下角记一笔"
                                }
                            )
                        }
                    }
                    items(
                        items = recentRows,
                        key = { row ->
                            when (row) {
                                is BillRow.RecordRow -> "record_" + row.record.id
                                is BillRow.SuspendedRow -> "suspended_" + row.bill.id
                            }
                        },
                        contentType = { row ->
                            when (row) {
                                is BillRow.RecordRow -> "record"
                                is BillRow.SuspendedRow -> "suspended"
                            }
                        }
                    ) { row ->
                        when (row) {
                            is BillRow.RecordRow -> {
                                val record = row.record
                                SwipeToDeleteBox(
                                    enabled = true,
                                    onDelete = { deleteTarget = record }
                                ) {
                                    RecordListItem(
                                        record = record,
                                        category = categoryMap[record.categoryId],
                                        accountLabel = record.accountId?.let { accountLabelMap[it] },
                                        // 点击任意账单打开详情弹窗（转账行只显示转出账户，转入账户在详情里看）
                                        onClick = { detailTargetId = record.id }
                                    )
                                }
                            }
                            is BillRow.SuspendedRow -> {
                                val bill = row.bill
                                SwipeToDeleteBox(
                                    enabled = true,
                                    onDelete = { deleteSuspendedTarget = bill }
                                ) {
                                    SuspendedRecordListItem(
                                        bill = bill,
                                        category = categoryMap[bill.categoryId],
                                        accountLabel = bill.accountId?.let { accountLabelMap[it] },
                                        onClick = { suspendedDetailTarget = bill }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 返回顶部：位于「记一笔」FAB **正上方**（下移会让 FAB 改位置，故只向上顺移）
            ScrollToTopButton(
                visible = showScrollToTop,
                onClick = { scrollScope.launch { listState.animateScrollToItem(0) } },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 84.dp)
            )

            FloatingActionButton(
                onClick = {
                    // 刷新中禁用记账入口（蒙版同样会挡住点击，这里是双保险）
                    if (isRefreshing) return@FloatingActionButton
                    if (hasActivatedAccount) {
                        onAddRecord()
                    } else {
                        showCreateAccountHint = true
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = "记一笔")
            }
        }
    }

    detailTargetId?.let { targetId ->
        // 从当前列表实时取该条记录，避免编辑后弹窗仍显示旧值（时间/金额/备注）
        val record = state.recentRecords.firstOrNull { it.id == targetId } ?: return@let
        RecordDetailDialog(
            record = record,
            category = categoryMap[record.categoryId],
            accountLabel = record.accountId?.let { accountLabelMap[it] },
            toAccountLabel = record.toAccountId?.let { accountLabelMap[it] },
            onEdit = {
                detailTargetId = null
                onRecordClick(record.id)
            },
            onDelete = {
                detailTargetId = null
                deleteTarget = record
            },
            onDismiss = { detailTargetId = null }
        )
    }
    deleteTarget?.let { record ->
        DeleteRecordConfirmDialog(
            record = record,
            onConfirm = {
                deleteTarget = null
                viewModel.deleteRecord(record) { error ->
                    toast?.showOrIgnore(error ?: "已删除账单", if (error == null) ToastSeverity.SUCCESS else ToastSeverity.ERROR)
                }
            },
            onDismiss = { deleteTarget = null }
        )
    }

    suspendedDetailTarget?.let { target ->
        // 从当前列表实时取最新值（编辑转入正后该行会消失，弹窗随之关闭）
        val bill = state.recentSuspended.firstOrNull { it.id == target.id } ?: return@let
        SuspendedBillDetailDialog(
            bill = bill,
            category = categoryMap[bill.categoryId],
            accountLabel = bill.accountId?.let { accountLabelMap[it] },
            toAccountLabel = bill.toAccountId?.let { accountLabelMap[it] },
            onEdit = {
                suspendedDetailTarget = null
                onEditSuspendedBill(bill.id)
            },
            onDelete = {
                suspendedDetailTarget = null
                deleteSuspendedTarget = bill
            },
            onDismiss = { suspendedDetailTarget = null }
        )
    }
    deleteSuspendedTarget?.let { bill ->
        AlertDialog(
            onDismissRequest = { deleteSuspendedTarget = null },
            title = { Text("删除暂存账单") },
            text = { Text("这条账单还没入账，删除不会改动任何账户余额与统计。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteSuspendedTarget = null
                        viewModel.deleteSuspendedBill(bill) { error ->
                            toast?.showOrIgnore(
                                error ?: "已删除暂存账单",
                                if (error == null) ToastSeverity.SUCCESS else ToastSeverity.ERROR
                            )
                        }
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteSuspendedTarget = null }) { Text("取消") }
            }
        )
    }

    if (showCreateAccountHint) {
        CreateAccountHintDialog(
            onDismiss = { showCreateAccountHint = false },
            onGoAccounts = onGoAccounts
        )
    }

    // 明细弹窗（2026-10-17 批次 30）：系统项与自定义项共用一套；标题旁的叹号 = 这笔金额的计算规则
    breakdown?.let { spec ->
        // 2026-09-11（需求：金额显隐各自独立）：弹窗内的显隐**不再共用主页状态**。
        // 打开时继承主页当前值（保证「打开即所见与主页一致」），关闭即丢弃（不跨次记住）。
        var dialogShowAmounts by remember(spec) { mutableStateOf(showAmounts) }
        BreakdownDialog(
            title = spec.title,
            ruleLines = spec.ruleLines,
            items = spec.items,
            footerLabel = spec.footerLabel,
            footerAmount = spec.footerAmount,
            emptyHint = spec.emptyHint,
            // 2026-09-11 排查修复：首页汇总卡隐藏金额后，明细弹窗过去仍逐项显示真实金额（掩码被绕过），
            // 这里把显隐状态与开关一起传进弹窗——逐项与合计同样掩码，并保留弹窗内的显隐入口
            showAmounts = dialogShowAmounts,
            onToggleAmounts = { dialogShowAmounts = !dialogShowAmounts },
            onDismiss = { breakdown = null }
        )
    }
}
