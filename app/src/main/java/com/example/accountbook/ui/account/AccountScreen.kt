package com.example.accountbook.ui.account

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.ConfirmActionDialog
import com.example.accountbook.ui.components.ConfirmLine
import com.example.accountbook.ui.components.ConfirmMark
import com.example.accountbook.ui.components.ConfirmSymbol
import com.example.accountbook.ui.components.DayRolloverEffect
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.DueReminderBar
import com.example.accountbook.ui.components.DueReminderViewModel
import com.example.accountbook.ui.components.EmptyState
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.rememberReorderableList
import com.example.accountbook.ui.components.ReorderableListState
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.util.accountAmountLabel
import com.example.accountbook.util.Formatters
import com.example.accountbook.util.totalAccountAmountLabel
import kotlinx.coroutines.launch

/**
 * 「重置子账户」弹窗的受影响清单（2026-09-12 需求 B1-a，见 docs/20260912-需求提出-3.md）：
 * 数据来自 AccountViewModel.prepareReset，弹窗据此列出「N 笔账单（合计待还 ¥X）」与重置后果。
 *
 * 2026-09-24 批次 17：分期计划随信贷周期整体下线，清单只剩账单数与待还。
 *
 * @param recordCount 该账户名下账单数（含转出转账）
 * @param outstanding 当前待还（account.balance ?: 0）
 */
private data class ResetPreview(
    val recordCount: Int,
    val outstanding: Long
)

/** 提供更短的长按超时（300ms），用于拖拽排序的整行长按触发 */
@Composable
private fun ProvideShortLongPress(content: @Composable () -> Unit) {
    val current = LocalViewConfiguration.current
    val short = remember(current) {
        object : ViewConfiguration by current {
            override val longPressTimeoutMillis: Long = 300L
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides short, content = content)
}

/** 待二次确认的还款：还款弹窗点确认后暂存参数，提醒弹窗再确认才落库 */
private data class PendingRepay(
    val account: Account,
    val sourceId: Long,
    val sourceLabel: String,
    val amount: Long
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(
    container: AppContainer,
    onManageAccounts: () -> Unit = {},
    /** 目标提醒点按：进入目标管理页（2026-09-16 需求 2） */
    onManageGoals: () -> Unit = {}
) {
    val viewModel: AccountViewModel = viewModel(factory = AccountViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 提交中（单飞）：还款 / 重置期间禁用确认按钮，避免连点两次
    val submitting by viewModel.submitting.collectAsStateWithLifecycle()
    // 到期提醒（第三批 A4）：与首页共用同一套口径的独立数据源
    val reminderViewModel: DueReminderViewModel = viewModel(factory = DueReminderViewModel.Factory)
    val reminderState by reminderViewModel.uiState.collectAsStateWithLifecycle()
    val toast = LocalAppToast.current
    // 返回顶部（2026-09-13 需求）：滚动状态由页面持有，按钮显隐与点击见 ui/components/ScrollToTopButton.kt
    val listState = rememberLazyListState()
    // 分组卡较高（约 3 组一屏），滚过约一屏即出现：摊平后一个分组 = 标题 + N 个子账户行 + 末行，
    // item 数约为改前的 3 倍多，阈值同步放大以维持「约一屏」的手感
    val showScrollToTop by rememberScrollToTopVisible(listState, thresholdItems = 10)
    val scrollScope = rememberCoroutineScope()
    // 跨天心跳：到期提醒按「今天」重算（账户行本身只显示待还，不含任何日期派生数据）
    DayRolloverEffect {
        reminderViewModel.syncToday()
    }

    var showAddDialog by remember { mutableStateOf(false) }
    var addingChildParentId by remember { mutableStateOf<Long?>(null) }
    var editingBalanceAccount by remember { mutableStateOf<Account?>(null) }
    var deletingAccount by remember { mutableStateOf<Account?>(null) }
    var resettingAccount by remember { mutableStateOf<Account?>(null) }
    /**
     * 重置弹窗的「受影响清单」（2026-09-12 需求 B1-a，见 docs/20260912-需求提出-3.md）：
     * 先查账单数 / 待还再弹窗，null = 正在查询（按钮禁用，避免用户在清单出来前确认）。
     * 数据源 AccountViewModel.prepareReset，与 CategoryViewModel.prepareDelete 同一套「先查再回调」写法。
     */
    var resetPreview by remember { mutableStateOf<ResetPreview?>(null) }
    var editingSubAccount by remember { mutableStateOf<Account?>(null) }
    var pickingIconAccount by remember { mutableStateOf<Account?>(null) }
    var repayingAccount by remember { mutableStateOf<Account?>(null) }
    /** 还款弹窗内的错误提示（余额不足等） */
    var repayDialogError by remember { mutableStateOf<String?>(null) }
    /**
     * 弹窗内错误提示（v5.4.0）：对话框是独立窗口，应用级居中提示会被它挡住，
     * 因此「弹窗内发起、落库失败」一律在弹窗内就地显示，见 [DialogErrorText]。
     */
    var dialogError by remember { mutableStateOf<String?>(null) }
    var creditDetailAccount by remember { mutableStateOf<Account?>(null) }
    /**
     * 强制提醒（二次确认）的待执行操作（2026-09-12 需求）：重要金额 / 账单变更点了「确认」后**先不落库**，
     * 只把参数暂存在这里 → 渲染提醒弹窗 → 用户在提醒弹窗里再点一次确认才真正执行；取消则回到下层弹窗。
     */
    var pendingRepay by remember { mutableStateOf<PendingRepay?>(null) }
    var pendingReset by remember { mutableStateOf<Account?>(null) }
    /**
     * 强制提醒「只强制一次」的作用域（2026-09-12 用户要求）：**按宿主弹窗计**——
     * 同一次打开的还款弹窗里，**第二次及以后提交不再弹提醒**，直接执行；
     * 关闭该弹窗（取消、成功或点外部）时 key 变回 null，标记随之重置，下次重新打开会再强制提醒一次。
     * 取值用 remember(key)：key 一变就重新初始化，天然实现「退出弹窗即重置」。
     */
    var repayReminded by remember(repayingAccount?.id) { mutableStateOf(false) }
    var resetReminded by remember(resettingAccount?.id) { mutableStateOf(false) }

    fun showError(message: String?) {
        if (message != null) toast?.show(message, ToastSeverity.ERROR)
    }

    /** 数据变更成功提示（2026-09-10 起：所有保存类操作都回一条居中提示） */
    fun showSaved(message: String) {
        toast?.showOrIgnore(message, ToastSeverity.SUCCESS)
    }

    // 注意：局部函数不能前向引用，下面两个 perform* 必须排在 showSaved 之后
    /** 真正执行还款（提醒弹窗确认后，或同一弹窗内已提醒过时直接调用） */
    fun performRepay(pending: PendingRepay) {
        repayDialogError = null
        viewModel.repay(pending.account.id, pending.sourceId, pending.amount) { error ->
            if (error == null) {
                repayingAccount = null
                showSaved("还款成功")
            } else {
                // 失败仍在还款弹窗里就地提示（弹窗是独立窗口，应用级居中提示会被挡住）
                repayDialogError = error
            }
        }
    }

    /** 从当前账户行里按 id 找子账户（还款的来源账户），用于提醒弹窗里标出余额变化 */
    fun sourceAccountOf(rows: List<ParentAccountRow>, id: Long): Account? =
        rows.asSequence().flatMap { it.children.asSequence() }.firstOrNull { it.id == id }

    /** 真正执行重置子账户 */
    fun performReset(account: Account) {
        dialogError = null
        viewModel.resetSubAccount(account.id) { error ->
            if (error == null) {
                resettingAccount = null
                resetPreview = null
                dialogError = null
                showSaved("已重置「${account.name}」为未激活")
            } else {
                dialogError = error
            }
        }
    }

    ProvideShortLongPress {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("账户") },
                actions = {
                    // 账户管理：名称编辑、删除与拖动排序统一收在该页
                    IconButton(onClick = onManageAccounts) {
                        Icon(imageVector = Icons.Filled.Tune, contentDescription = "账户管理")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { dialogError = null; showAddDialog = true }) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = "添加账户")
            }
        }
    ) { innerPadding ->
        // 页面内容 + 悬浮「返回顶部」按钮共用一个 Box（按钮固定在右下角，见本块末尾）
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        // 到期提醒提示条固定在列表上方（2026-09-13 A4）：无提醒时不占位，与首页同一套文案。
        // 2026-09-24 批次 17：提醒只剩目标提醒，点按统一进目标管理页。
        Column(modifier = Modifier.fillMaxSize()) {
            DueReminderBar(
                reminders = reminderState.reminders,
                onDismiss = { reminderViewModel.dismiss(it.key) },
                onClick = { onManageGoals() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        AccountListContent(
            rows = state.rows,
            creditLimitVisible = state.creditLimitVisible,
            listState = listState,
            onAddChild = { parentId -> dialogError = null; addingChildParentId = parentId },
            onCreditClick = { creditDetailAccount = it },
            onBalanceClick = { dialogError = null; editingBalanceAccount = it },
            onEdit = { dialogError = null; editingSubAccount = it },
            onPickIcon = { dialogError = null; pickingIconAccount = it },
            onReset = { child ->
                dialogError = null
                resetPreview = null
                resettingAccount = child
                // 先查受影响清单（账单数 / 待还），查完再渲染弹窗正文
                viewModel.prepareReset(child.id) { recordCount, outstanding ->
                    resetPreview = ResetPreview(recordCount, outstanding)
                }
            },
            onDelete = { deletingAccount = it },
            onReorder = { parentId, ids -> viewModel.reorderChildren(parentId, ids) }
        )
        }

        // 返回顶部：位于「添加账户」FAB 正上方（不改动 FAB 位置）
        ScrollToTopButton(
            visible = showScrollToTop,
            onClick = { scrollScope.launch { listState.animateScrollToItem(0) } },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 84.dp)
        )
        }
    }
    }

    if (showAddDialog) {
        AddAccountDialog(
            errorText = dialogError,
            onDismiss = { showAddDialog = false; dialogError = null },
            onConfirmCustom = { name ->
                viewModel.addCustomParent(name) { error ->
                    if (error == null) {
                        showAddDialog = false
                        dialogError = null
                        showSaved("已添加账户「$name」")
                    } else {
                        dialogError = error
                    }
                }
            }
        )
    }
    addingChildParentId?.let { parentId ->
        AddSubAccountDialog(
            errorText = dialogError,
            onDismiss = { addingChildParentId = null; dialogError = null },
            onConfirm = { name, kind, initialBalance, creditLimit ->
                viewModel.addSubAccount(
                    parentId, name, kind, initialBalance, creditLimit
                ) { error ->
                    if (error == null) {
                        addingChildParentId = null
                        dialogError = null
                        showSaved("已添加子账户「$name」")
                    } else {
                        dialogError = error
                    }
                }
            }
        )
    }
    editingSubAccount?.let { account ->
        EditSubAccountDialog(
            account = account,
            errorText = dialogError,
            onDismiss = { editingSubAccount = null; dialogError = null },
            onConfirm = { name, kind, creditLimit ->
                // 2026-09-11 需求 D7（见 docs/archive/20260911-需求分析.md 第七节）：编辑子账户的提示按**实际改动的字段**
                // 生成（「已更新子账户名称」「已更新子账户名称与性质」）。
                // 弹窗内发起的三条出口：
                //   失败（error != null）→ 弹窗内就地提示（对话框会挡住应用级提示），保持打开便于改后重试；
                //   成功且有改动（message != null）→ 应用级居中提示后关闭；
                //   成功且无改动（message == null）→ 不写库、不提示，直接关闭弹窗（用户确认的口径）。
                viewModel.editSubAccount(account.id, name, kind, creditLimit) { error, message ->
                    when {
                        error != null -> dialogError = error
                        message != null -> {
                            editingSubAccount = null
                            dialogError = null
                            showSaved(message)
                        }
                        else -> {
                            editingSubAccount = null
                            dialogError = null
                        }
                    }
                }
            }
        )
    }
    editingBalanceAccount?.let { account ->
        BalanceDialog(
            account = account,
            errorText = dialogError,
            onDismiss = { editingBalanceAccount = null; dialogError = null },
            onConfirm = { balance ->
                // 2026-09-13 搭车项 1：提示按**实际改动的字段**生成（金额口径按账户性质取词），
                // 完全没改时 message 为 null → 不写库、不提示、直接关闭弹窗
                viewModel.setBalance(account.id, balance) { error, message ->
                    when {
                        error != null -> dialogError = error
                        message != null -> {
                            editingBalanceAccount = null
                            dialogError = null
                            showSaved(message)
                        }
                        else -> {
                            editingBalanceAccount = null
                            dialogError = null
                        }
                    }
                }
            }
        )
    }
    pickingIconAccount?.let { account ->
        IconPickerDialog(
            currentIcon = account.icon,
            currentColor = account.colorHex,
            // 落库失败在弹窗内就地提示（对话框是独立窗口，应用级居中提示会被挡住），弹窗保持打开
            errorText = dialogError,
            onDismiss = { pickingIconAccount = null; dialogError = null },
            onConfirm = { icon, colorHex ->
                viewModel.updateIconAndColor(account.id, icon, colorHex) { error ->
                    if (error == null) {
                        pickingIconAccount = null
                        dialogError = null
                        showSaved("已保存「${account.name}」的图标与颜色")
                    } else {
                        dialogError = error
                    }
                }
            }
        )
    }
    creditDetailAccount?.let { account ->
        CreditDetailDialog(
            account = account,
            creditLimitVisible = state.creditLimitVisible,
            onDismiss = { creditDetailAccount = null },
            onEditBalance = {
                creditDetailAccount = null
                editingBalanceAccount = account
            },
            onRepay = {
                creditDetailAccount = null
                repayingAccount = account
            }
        )
    }
    deletingAccount?.let { account ->
        val childCount = state.rows.firstOrNull { it.parent.id == account.id }?.children?.size ?: 0
        DeleteAccountConfirmDialog(
            account = account,
            childCount = childCount,
            onDismiss = { deletingAccount = null },
            onConfirm = {
                viewModel.deleteAccount(account) { error ->
                    if (error == null) showSaved("已删除「${account.name}」") else showError(error)
                }
                deletingAccount = null
            }
        )
    }
    resettingAccount?.let { account ->
        val preview = resetPreview
        // 说明区展开时，正文区上限相应调小（展开区占的是弹窗内部原有空间），
        // 这样对话框总高在展开前后基本不变，标题与叹号不会被父级重排推走（用户要求）。
        AlertDialog(
            onDismissRequest = { resettingAccount = null; resetPreview = null; dialogError = null },
            // 叹号与标题**同一行**（2026-09-12 用户要求：所有说明入口都跟着对应标题/标签）；
            // 点它弹出独立的说明弹窗，因此不会影响本弹窗的标题行与布局。
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("重置子账户")
                    InfoHint(
                        lines = if (preview != null && preview.recordCount > 0) {
                            listOf(
                                "该账户下还有 ${preview.recordCount} 笔账单，${totalAccountAmountLabel(account, preview.outstanding)}",
                                "重置后这些账目不再计入待还",
                                "账单都会保留：在账单页仍可见"
                            )
                        } else {
                            listOf(
                                "重置只清空余额 / 待还",
                                "该账户名下的账单都会保留",
                                "它们只是不再计入待还"
                            )
                        },
                        contentDescription = "重置后果说明",
                        dialogDepth = 1    // 所在弹窗是一级 → 本说明弹窗为二级（遮罩加深、卡片半透明）
                    )
                }
            },
            text = {
                DialogScrollColumn(errorBanner = dialogError) {
                    Text("将「${account.name}」重置为未激活，余额与待还金额将清空。")
                }
            },
            confirmButton = {
                AppCapsuleButton(
                    // 文案明确「只重置账户」，避免用户以为会连账单一起删除（B1-a 要求，危险色保留）
                    text = "仅重置账户",
                    enabled = !submitting && preview != null,
                    // 二次确认（2026-09-12）：本次打开重置弹窗后首次提交才弹提醒；已提醒过就直接重置
                    onClick = {
                        if (resetReminded) {
                            performReset(account)
                        } else {
                            resetReminded = true
                            pendingReset = account
                        }
                    },
                    isDanger = true
                )
            },
            dismissButton = {
                AppCapsuleButton(
                    text = "取消",
                    onClick = { resettingAccount = null; resetPreview = null; dialogError = null },
                    style = AppButtonStyle.OUTLINED
                )
            }
        )
    }
    repayingAccount?.let { account ->
        val sourceOptions = buildList {
            state.rows.forEach { row ->
                row.children
                    .filter { it.isActivated && it.kind != AccountKind.CREDIT }
                    .forEach { child -> add(child to "${row.parent.name}·${child.name}") }
            }
        }
        RepayDialog(
            account = account,
            sourceOptions = sourceOptions,
            errorText = repayDialogError,
            submitting = submitting,
            // R3：还款来源账户 chip 的三态从 ViewModel 状态传入，与记账页 / 账单页同源
            iconMode = state.iconDisplayMode,
            onDismiss = { repayingAccount = null; repayDialogError = null },
            onConfirm = { amount, sourceId ->
                val pending = PendingRepay(
                    account = account,
                    sourceId = sourceId,
                    sourceLabel = sourceOptions.firstOrNull { it.first.id == sourceId }?.second ?: "所选账户",
                    amount = amount
                )
                // 二次确认（2026-09-12）：本次打开弹窗后首次提交才弹提醒；已提醒过就直接扣款
                if (repayReminded) {
                    performRepay(pending)
                } else {
                    repayReminded = true
                    repayDialogError = null
                    pendingRepay = pending
                }
            }
        )
    }

    // ---- 强制提醒弹窗（2026-09-12 需求）：二级弹窗，叠在上面那层弹窗之上；取消即回到下层弹窗 ----
    pendingRepay?.let { pending ->
        ConfirmActionDialog(
            title = "确认还款",
            // 改后状态（2026-09-13 统一要求）：两端金额各自「现在 → 之后」，走公共行生成函数
            results = creditTransferLines(
                creditAccountName = pending.account.name,
                creditBalance = pending.account.balance ?: 0L,
                amount = pending.amount,
                sourceLabel = pending.sourceLabel,
                sourceBalance = sourceAccountOf(state.rows, pending.sourceId)?.balance
            ),
            lines = listOf(
                "从「${pending.sourceLabel}」还款 ¥${Formatters.formatAmount(pending.amount)} 到「${pending.account.name}」",
                "确认后立即扣减来源账户余额，并减少对应的信用待还金额",
                "同时写入一条转账记录，可在账单页查看或删除"
            ),
            confirmText = "确认还款",
            dialogDepth = 1,
            onConfirm = {
                pendingRepay = null
                performRepay(pending)
            },
            onDismiss = { pendingRepay = null }
        )
    }
    pendingReset?.let { account ->
        val preview = resetPreview
        ConfirmActionDialog(
            title = "确认重置子账户",
            results = listOf(
                ConfirmLine(
                    text = "「${account.name}」${accountAmountLabel(account, account.balance ?: 0L)}",
                    mark = ConfirmMark(text = "清零", symbol = ConfirmSymbol.CLOSE, danger = true)
                )
            ),
            lines = buildList {
                add("将「${account.name}」重置为未激活：余额 / 待还一并清零")
                if (preview != null && preview.recordCount > 0) {
                    add("该账户下还有 ${preview.recordCount} 笔账单，${totalAccountAmountLabel(account, preview.outstanding)}")
                    add("重置后这些账目不再计入待还")
                }
                add("账单都会保留：在账单页仍可见")
                add("此操作不可恢复")
            },
            confirmText = "确认重置",
            dialogDepth = 1,
            isDanger = true,
            onConfirm = {
                pendingReset = null
                performReset(account)
            },
            onDismiss = { pendingReset = null }
        )
    }
}
