package com.example.accountbook.ui.bills

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.BillRow
import com.example.accountbook.ui.components.CategoryChip
import com.example.accountbook.ui.components.ContentChip
import com.example.accountbook.ui.components.CreateAccountHintDialog
import com.example.accountbook.ui.components.DayRolloverEffect
import com.example.accountbook.ui.components.DeleteRecordConfirmDialog
import com.example.accountbook.ui.components.EmptyState
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.MonthPickerDialog
import com.example.accountbook.ui.components.RecordDetailDialog
import com.example.accountbook.ui.components.RecordListItem
import com.example.accountbook.ui.components.RedDot
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.SwipeToDeleteBox
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.clearInputTrailingIcon
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import com.example.accountbook.util.Formatters
import com.example.accountbook.util.accountLabelById
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 账单列表固定前缀 item 数：搜索框 / 周期选择 / 周期翻页 / 分类筛选 / 合计（暂存提示条另算） */
private const val BILLS_PREFIX_ITEM_COUNT = 5

/**
 * 暂存账单在 LazyColumn 里的 item 下标（快速定位滚动用）。
 *
 * animateScrollToItem 只接受下标，因此必须与上面的 item 结构保持一致：
 * 固定前缀 5 项 →（有暂存时）+1 条「另有 N 条未计入」→ 每组「日期头 + 若干行」。
 * 不在当前已加载行里时返回 null（调用方先 loadMore 再来算）。
 */
private fun suspendedItemIndex(state: BillsUiState, billId: Long): Int? {
    if (state.groupedRows.isEmpty()) return null
    var index = BILLS_PREFIX_ITEM_COUNT
    if (state.totalSuspendedCount > 0L) index += 1
    state.groupedRows.forEach { (_, rows) ->
        index += 1 // 日期分组头
        rows.forEach { row ->
            if (row is BillRow.SuspendedRow && row.bill.id == billId) return index
            index += 1
        }
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BillsScreen(
    container: AppContainer,
    onRecordClick: (Long) -> Unit,
    onAddRecord: () -> Unit,
    onAddRecordAtDate: (LocalDate) -> Unit,
    onGoAccounts: () -> Unit,
    /** 暂存账单编辑（2026-12-03 批次 39 / R5）：进入记账表单，保存即转正 */
    onEditSuspendedBill: (Long) -> Unit = {}
) {
    val viewModel: BillsViewModel = viewModel(factory = BillsViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toast = LocalAppToast.current
    // 2026-09-11 排查修复：页面常驻前台跨过零点时不重建，默认周期锚点会停在旧日期。
    // 进入/恢复可见时立即校正一次（覆盖「早上从后台切回来」）；平时每 30s 兜底，
    // 临近零点则精确睡到零点后（见 DayRolloverEffect）。
    // syncToday 内部是纯日期比较，日期没变时不做任何重算。
    DayRolloverEffect { viewModel.syncToday() }


    var showDatePicker by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Record?>(null) }
    // 没有任何可记账账户时，「记一笔」先提示去创建（与首页同一弹窗、同一判定）
    var showCreateAccountHint by remember { mutableStateOf(false) }
    val hasActivatedAccount = remember(state.accounts) {
        state.accounts.any { it.parentId != null && it.isActivated && !it.isSavings }
    }
    // 任意账单：点击打开详情弹窗（编辑/删除入口）；只存 id，弹窗内容随列表实时刷新
    var detailTargetId by remember { mutableStateOf<Long?>(null) }
    // 暂存账单：详情 / 删除目标（与正式账单分开存，避免混用 id）
    var suspendedDetailTarget by remember { mutableStateOf<SuspendedBill?>(null) }
    var deleteSuspendedTarget by remember { mutableStateOf<SuspendedBill?>(null) }
    // 分类 id -> 分类 映射（用全部分类：停用分类的账单仍需显示分类名），避免列表项内 O(n) 线性查找
    val categoryMap = remember(state.allCategories) { state.allCategories.associateBy { it.id } }
    val accountLabelMap = remember(state.accounts) { accountLabelById(state.accounts) }
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    val showScrollToTop by rememberScrollToTopVisible(listState)

    // 暂存账单快速定位（2026-12-06）：顶栏常驻入口，点一次定位下一条。
    // 游标是「当前筛选下的第几条」；周期 / 分类 / 关键词一变就归零，避免「显示 3/3 但列表里只有 1 条」。
    var locateCursor by remember(state.period, state.anchor, state.categoryId, state.keyword) {
        mutableStateOf(-1)
    }
    var locateRunning by remember { mutableStateOf(false) }
    // 定位命中后 2 秒高亮：只对已在屏幕上的暂存行生效，一屏多条就一起亮
    var highlightSuspended by remember { mutableStateOf(false) }
    LaunchedEffect(highlightSuspended) {
        if (highlightSuspended) {
            delay(2_000L)
            highlightSuspended = false
        }
    }

    // 分页改为「页尾显式加载」：触底不再自动加载，页尾显示「已显示 X / Y 条 · 点击加载更多」，
    // 由用户点一下再取下一批（每次 20 条）。原因是自动加载在触底瞬间就完成，分页边界完全看不见。
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("账单") },
            navigationIcon = {},
            actions = {
                // 暂存账单快速定位：入口放在顶栏而不是列表里那行说明——说明行滚出屏幕后就点不到了，
                // 「多条暂存如何再次定位」在列表内无解；顶栏按钮随时可点下一条。
                if (state.totalSuspendedCount > 0L) {
                    TextButton(
                        enabled = !locateRunning,
                        onClick = {
                            if (locateRunning) return@TextButton
                            locateRunning = true
                            scrollScope.launch {
                                try {
                                    val ids = viewModel.suspendedIdOrder()
                                    if (ids.isEmpty()) {
                                        toast?.show("当前筛选下没有暂存账单", ToastSeverity.ERROR)
                                        locateCursor = -1
                                        return@launch
                                    }
                                    val next = if (locateCursor < 0 || locateCursor >= ids.size) 0
                                    else (locateCursor + 1) % ids.size
                                    val targetId = ids[next]
                                    // 目标可能在已加载页之外：先自动 loadMore 直到它出现
                                    if (!viewModel.ensureSuspendedVisible(targetId)) {
                                        toast?.show("这条暂存账单已被处理，定位已重新开始", ToastSeverity.ERROR)
                                        locateCursor = -1
                                        return@launch
                                    }
                                    val index = suspendedItemIndex(viewModel.state.value, targetId)
                                    if (index == null) {
                                        toast?.show("没有找到这条暂存账单，请稍后重试", ToastSeverity.ERROR)
                                        locateCursor = -1
                                        return@launch
                                    }
                                    locateCursor = next
                                    listState.animateScrollToItem(index)
                                    highlightSuspended = true
                                } finally {
                                    locateRunning = false
                                }
                            }
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (locateRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                // 定位过就显示「第几条/共几条」，否则只显示总数
                                text = if (locateCursor >= 0 && locateCursor < state.totalSuspendedCount) {
                                    (locateCursor + 1).toString() + "/" + state.totalSuspendedCount
                                } else {
                                    "暂存 " + state.totalSuspendedCount
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            },
        )

        Box(modifier = Modifier.weight(1f)) {
        // 列表区域用 Box 承载，便于右下角悬浮「返回顶部」按钮
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // 底部留白与首页一致：让最后一条账单能滚到「记一笔」FAB 上方，不被 FAB 压住
                contentPadding = PaddingValues(bottom = 140.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = state.keyword,
                        onValueChange = viewModel::setKeyword,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        placeholder = { Text("搜索备注或分类") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        // 清空搜索统一走组件（2026-12-03 批次 39 / R6）：与其它输入框同一个 X
                        trailingIcon = clearInputTrailingIcon(
                            value = state.keyword,
                            contentDescription = "清除搜索"
                        ) { viewModel.setKeyword("") },
                        singleLine = true
                    )
                }

                item { PeriodSelector(state.period, viewModel::setPeriod) }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { viewModel.movePeriod(-1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一周期")
                        }
                        // 2026-09-11 排查修复：周期标题点一下会打开选择器，但原先只有一行文字，
                        // 看不出可点（也没有任何图标提示）。补一个小箭头做可点提示，点击行为不变
                        // （仍是整块标题区域可点，两个翻页 IconButton 的 48dp 触摸目标不受影响）。
                        // 2026-09-16 需求 3：选择器按周期分流——按日/按周用日期选择器，按月用月选择器。
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showDatePicker = true },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.periodTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = "选择周期",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.movePeriod(1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一周期")
                        }
                    }
                }

                item {
                    CategoryFilterRow(
                        categories = state.categories,
                        selectedId = state.categoryId,
                        iconMode = state.iconDisplayMode,
                        onSelect = viewModel::setCategoryFilter
                    )
                }

                item { SummaryBar(income = state.totalIncome, expense = state.totalExpense) }

                // 2026-12-04：暂存账单会出现在下面的列表里，但不计入上方合计——不写清楚就是「明细与合计对不上」
                if (state.totalSuspendedCount > 0) {
                    item(key = "suspended_total_note") {
                        Text(
                            text = "另有 " + state.totalSuspendedCount + " 条暂存账单未入账，未计入上方合计",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }

                if (state.groupedRows.isEmpty()) {
                    item { EmptyState("当前筛选条件下没有账单") }
                } else {
                    state.groupedRows.forEach { (date, rows) ->
                        // contentType 区分分组头与记录项，滚过日期边界时复用对应类型的 item 布局
                        item(key = "date_$date", contentType = "header") {
                            // 分组日期标题：显示「日期 + 周几」；点标题直接新建该日期的账单（时间取当前时间）。
                            // 没有可记账账户时与右下角 FAB 同一提示弹窗，不进入记一笔页。
                            Text(
                                text = "${Formatters.formatDate(date)} ${Formatters.formatWeekday(date)}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClickLabel = "新增该日期的账单") {
                                        if (hasActivatedAccount) {
                                            onAddRecordAtDate(date)
                                        } else {
                                            showCreateAccountHint = true
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        items(
                            rows,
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
                                    // 账户 / 分类被删后仍要能看见（显示「账户已不存在 / 分类已删除」）
                                    val label = bill.accountId?.let { id ->
                                        accountLabelMap[id] ?: "账户已不存在"
                                    }
                                    SwipeToDeleteBox(
                                        enabled = true,
                                        onDelete = { deleteSuspendedTarget = bill }
                                    ) {
                                        SuspendedRecordListItem(
                                            bill = bill,
                                            category = bill.categoryId?.let { categoryMap[it] },
                                            accountLabel = label,
                                            onClick = { suspendedDetailTarget = bill },
                                            highlighted = highlightSuspended
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 分页页尾（2026-12-03 审查 W5）：空列表时也要能显示「还有未加载的暂存账单」的红点与加载入口
                if (state.groupedRows.isNotEmpty() || state.hasMore || state.suspendedBeyondLoaded) {
                    item(key = "load_more", contentType = "footer") {
                        LoadMoreFooter(
                            loadedCount = state.groupedRows.sumOf { it.second.size },
                            // 分母 = 正式账单 + 暂存账单（暂存只在列表口径里计条数，不计入合计金额）
                            totalCount = state.totalCount + state.totalSuspendedCount,
                            hasMore = state.hasMore,
                            isLoadingMore = state.isLoadingMore,
                            // 已加载页里没有这条暂存，但它确实还在当前筛选下 → 挂在「点击加载更多」上
                            showSuspendedDot = state.suspendedBeyondLoaded,
                            onLoadMore = viewModel::loadMore
                        )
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

    if (showCreateAccountHint) {
        CreateAccountHintDialog(
            onDismiss = { showCreateAccountHint = false },
            onGoAccounts = onGoAccounts
        )
    }

    if (showDatePicker) {
        // 2026-09-16 需求 3：「按月」只选到月，改用月选择器；
        // 「按日」「按周」仍用日期选择器（日期粒度正是这两个周期需要的）。
        when (state.period) {
            PeriodType.MONTH -> MonthPickerDialog(
                initial = YearMonth.from(state.anchor),
                onConfirm = { selected ->
                    // 锚点取当月 1 号：整月窗口只由 YearMonth 决定，避免残留无意义的「日」
                    viewModel.setAnchor(selected.atDay(1))
                    showDatePicker = false
                },
                onDismiss = { showDatePicker = false }
            )

            PeriodType.DAY, PeriodType.WEEK -> {
                // 2026-09-11 排查修复：Material3 DatePicker 的语义是「所选日期的 UTC 零点」，确认时又按
                // ZoneOffset.UTC 反解；此处原来用系统时区换算（东八区 = 前一天 16:00），打开时会高亮「昨天」，
                // 不改动直接确定就把周期锚点提前一天。与记一笔页 RecordScreen 的写法对齐，统一用 UTC。
                val pickerState = rememberDatePickerState(
                    initialSelectedDateMillis = state.anchor
                        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                )
                DatePickerDialog(
                    onDismissRequest = { showDatePicker = false },
                    confirmButton = {
                        AppCapsuleButton(
                            text = "确定",
                            onClick = {
                                pickerState.selectedDateMillis?.let { millis ->
                                    viewModel.setAnchor(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                                }
                                showDatePicker = false
                            }
                        )
                    },
                    dismissButton = {
                        AppCapsuleButton(
                            text = "取消",
                            onClick = { showDatePicker = false },
                            style = AppButtonStyle.OUTLINED
                        )
                    }
                ) {
                    DatePicker(state = pickerState)
                }
            }
        }
    }
    detailTargetId?.let { targetId ->
        // 从当前列表实时取该条记录，避免编辑后弹窗仍显示旧值（时间/金额/备注）
        val record = state.visibleRecords.firstOrNull { it.id == targetId } ?: return@let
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
    suspendedDetailTarget?.let { bill ->
        // 从当前列表实时取，避免转正/删除后弹窗仍显示旧值
        val current = state.groupedRows.asSequence()
            .flatMap { it.second.asSequence() }
            .filterIsInstance<BillRow.SuspendedRow>()
            .map { it.bill }
            .firstOrNull { it.id == bill.id } ?: bill
        SuspendedBillDetailDialog(
            bill = current,
            category = current.categoryId?.let { categoryMap[it] },
            accountLabel = current.accountId?.let { id -> accountLabelMap[id] ?: "账户已不存在" },
            toAccountLabel = current.toAccountId?.let { id -> accountLabelMap[id] ?: "账户已不存在" },
            onEdit = {
                suspendedDetailTarget = null
                onEditSuspendedBill(current.id)
            },
            onDelete = {
                suspendedDetailTarget = null
                deleteSuspendedTarget = current
            },
            onDismiss = { suspendedDetailTarget = null }
        )
    }
    deleteSuspendedTarget?.let { bill ->
        AlertDialog(
            onDismissRequest = { deleteSuspendedTarget = null },
            title = { Text("删除暂存账单") },
            text = {
                Text("这条账单还没入账，删除不会改动任何账户余额与统计。")
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteSuspendedTarget = null
                    viewModel.deleteSuspendedBill(bill) { error ->
                        toast?.showOrIgnore(
                            error ?: "已删除暂存账单",
                            if (error == null) ToastSeverity.SUCCESS else ToastSeverity.ERROR
                        )
                    }
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteSuspendedTarget = null }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodSelector(period: PeriodType, onSelect: (PeriodType) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        PeriodType.entries.forEachIndexed { index, item ->
            SegmentedButton(
                selected = period == item,
                onClick = { onSelect(item) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = PeriodType.entries.size)
            ) {
                Text(item.label)
            }
        }
    }
}

/** 账单页分类筛选行常态显示的分类数量（另加「全部分类」共 3 个） */
private const val FILTER_INITIAL_COUNT = 2

/**
 * 账单页分类筛选行：常态只显示「全部分类 + 前 2 个分类」，其余用「加载更多（N）」展开；
 * 展开后出现「隐藏」按钮可再收起。分类的删除/批量删除入口已移除，统一在分类管理页操作。
 *
 * 2026-09-10：**移除了上一版的显隐过渡动画**（真机反馈不合意），恢复为直接切换可见集合。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CategoryFilterRow(
    categories: List<Category>,
    selectedId: Long?,
    /** 图标显示三态（2026-09-24 批次 17 R7）：只作用于分类 chip；「全部分类 / 加载更多 / 隐藏」恒文字 */
    iconMode: IconDisplayMode,
    onSelect: (Long?) -> Unit
) {
    var showAll by remember(categories) { mutableStateOf(false) }
    val collapsed = remember(categories, selectedId) {
        val first = categories.take(FILTER_INITIAL_COUNT)
        // 当前选中的分类若不在首批内则一并显示，避免「已筛选但看不到选中的 chip」
        val selected = categories.firstOrNull { it.id == selectedId }
        if (selected != null && first.none { it.id == selected.id }) first + selected else first
    }
    val visible = if (showAll) categories else collapsed
    val remaining = (categories.size - visible.size).coerceAtLeast(0)

    // 2026-09-24 批次 19 R2：所有 chip（含「全部分类 / 加载更多 / 隐藏」）统一走 ContentChip + 同一内边距。
    // 此前「全部分类」等用 M3 FilterChip，与分类的 ContentChip 高度/基线不一致 → 同一行里错位。
    val chipPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        // 换行后两行之间必须有行距（缺省 verticalArrangement = 0，两行会贴在一起）
        verticalArrangement = Arrangement.spacedBy(8.dp)
        // 同一行内的对齐**不靠 FlowRow 参数**（本 Compose 版本的 FlowRow 没有 itemVerticalAlignment，
        // 传了会无法解析重载并级联报「@Composable invocations…」）：改为让本行所有 chip 都走同一个
        // ContentChip + 同一 contentPadding，高度自然一致，缺省的 Top 对齐即等价于居中对齐。
    ) {
        ContentChip(
            selected = selectedId == null,
            onClick = { onSelect(null) },
            accentColor = MaterialTheme.colorScheme.primary,
            text = "全部分类",
            textStyle = MaterialTheme.typography.labelLarge,
            contentPadding = chipPadding
        )
        visible.forEach { category ->
            // 分类图标（批次 17 R6 / 批次 18 R2-1；批次 20 D1 收口到三态入口 CategoryChip）：
            // 三态判定只由 IconTextChip 读，页面不再自己写 if (iconMode.showsIcon)。
            // 尺寸口径（批次 18 D3）：只去留白、高度维持现状（20dp 图标盒 + 8/6dp 内边距）。
            CategoryChip(
                category = category,
                selected = selectedId == category.id,
                mode = iconMode,
                onClick = { onSelect(category.id) },
                textStyle = MaterialTheme.typography.labelLarge,
                contentPadding = chipPadding,
                iconBoxSize = 20.dp,
                iconSize = 14.dp
            )
        }
        if (!showAll && remaining > 0) {
            // 「加载更多 / 隐藏」按动作按钮处理：主色实底 + onPrimary 文字，
            // 浅色模式下也有足够对比（此前的「主色描边」在浅色底上几乎看不出来）；
            // 同样走 ContentChip，尺寸与分类 chip 完全一致，不再与它们错位。
            ContentChip(
                selected = false,
                onClick = { showAll = true },
                accentColor = MaterialTheme.colorScheme.primary,
                text = "加载更多（$remaining）",
                textStyle = MaterialTheme.typography.labelLarge,
                contentPadding = chipPadding,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        } else if (showAll && categories.size > FILTER_INITIAL_COUNT) {
            ContentChip(
                selected = false,
                onClick = { showAll = false },
                accentColor = MaterialTheme.colorScheme.primary,
                text = "隐藏",
                textStyle = MaterialTheme.typography.labelLarge,
                contentPadding = chipPadding,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

/**
 * 分页页尾（显式加载，不做触底自动加载）：
 * 有更多数据时显示「已显示 X / Y 条」+「点击加载更多」，点一下取下一批（每批数量与初始一致）；
 * 加载中显示进度；已取完显示「已显示 X 条 · 没有更多了」。
 */
@Composable
private fun LoadMoreFooter(
    loadedCount: Int,
    totalCount: Long,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    /** 还有未加载的暂存账单：在「点击加载更多」上挂 B 类红点（转正/加载完后自动消失） */
    showSuspendedDot: Boolean = false,
    onLoadMore: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = hasMore && !isLoadingMore) { onLoadMore() }
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            isLoadingMore -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "正在加载…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            hasMore -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "已显示 $loadedCount / $totalCount 条",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "点击加载更多",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (showSuspendedDot) {
                        Spacer(modifier = Modifier.width(6.dp))
                        RedDot(
                            color = MaterialTheme.colorScheme.error,
                            contentDescription = "暂存账单，未入账"
                        )
                    }
                }
            }

            // 没有更多可加载、但仍有暂存账单没进当前页时，红点也要显示出来（2026-12-03 审查 W5）
            showSuspendedDot -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "已显示 $loadedCount 条 · 没有更多了",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
                RedDot(
                    color = MaterialTheme.colorScheme.error,
                    contentDescription = "暂存账单，未入账"
                )
            }

            else -> Text(
                text = "已显示 $loadedCount 条 · 没有更多了",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SummaryBar(income: Long, expense: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp)
    ) {
        // 收入在左（绿色）、支出在右（红色）
        Column {
            Text("收入", style = MaterialTheme.typography.bodySmall)
            Text(
                text = "¥${Formatters.formatAmount(income)}",
                color = appIncomeColor(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
        Column {
            Text("支出", style = MaterialTheme.typography.bodySmall)
            Text(
                text = "¥${Formatters.formatAmount(expense)}",
                color = appExpenseColor(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
