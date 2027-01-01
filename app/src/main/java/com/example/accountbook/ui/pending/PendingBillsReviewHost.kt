package com.example.accountbook.ui.pending

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.ui.record.RecordScreen
import kotlinx.coroutines.awaitCancellation

/**
 * 待确认账单确认弹窗宿主（2026-10-06 批次 24 / R5）：挂在 AppRoot 的页面层。
 *
 * - 触发：应用进入前台（RESUMED，含冷启动与从后台返回）且 pending_bills 非空；
 *   状态来源只能是 Room，因此进程被杀重开同样会弹。
 * - **编辑层（2026-10-06 批次 25 / D1，修订批次 24 的 D6）**：编辑页不再是 nav 路由，而是
 *   覆盖在确认弹窗之上的**全屏弹层**；两者都是独立窗口、允许并存，但编辑层必须完整覆盖其上。
 *   这样确认弹窗**不被卸载** ⇒ 从编辑层返回时没有「消失 → 再次弹出」的重建闪烁，
 *   宿主状态（errorText / confirming / 滚动位置）也全部保留。
 */
@Composable
fun PendingBillsReviewHost(
    container: AppContainer,
    /** 编辑层里的「管理分类 / 编辑账户」入口（与记账页同款；**行内快速选择层里已没有这个入口**） */
    onManageCategories: (RecordType) -> Unit,
    onEditAccounts: () -> Unit
) {
    val viewModel: PendingBillsReviewViewModel =
        viewModel(factory = PendingBillsReviewViewModel.factory(container))
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    // 快速选择用：已启用分类（弹层里再按该行性质筛）+ 图标显示三态（行内分类 chip 受它控制）
    val categories by viewModel.enabledCategories.collectAsStateWithLifecycle()
    val accounts by viewModel.enabledAccounts.collectAsStateWithLifecycle()
    val prefs by container.preferencesRepository.preferences.collectAsStateWithLifecycle(initialValue = null)
    val iconMode: IconDisplayMode = prefs?.iconDisplayMode ?: IconDisplayMode.DEFAULT
    // 排除清单（2026-10-17 批次 29 / R1）：子开关开启时才显示「排除」按钮与左滑的「移入排除清单」
    val exclusionEnabled = prefs?.notificationExclusionEnabled == true
    val excludedIds by viewModel.excludedIds.collectAsStateWithLifecycle()
    // 批量选择（N5）：勾选态来自 ViewModel（默认全选）
    val selectedIds by viewModel.selectedIds.collectAsStateWithLifecycle()
    val editingId by container.pendingBillEditId.collectAsStateWithLifecycle()
    val toast = LocalAppToast.current
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    // 保留期 / 上限清理的告知文案（2026-10-06 批次 25）：有清理就一定显示，不许静默
    var noticeText by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            resumed = true
            // 每次进入前台先按「7 天 / 50 条」清一次（覆盖「进程没重启但草稿已过期」），结果显式告知
            viewModel.expireStaleDrafts()?.let { noticeText = it }
            try {
                awaitCancellation()
            } finally {
                resumed = false
            }
        }
    }

    // D1：编辑层激活时**不再**让位 —— 确认弹窗保持挂载，编辑层叠在它之上
    if (!resumed || rows.isEmpty()) return

    PendingBillsConfirmDialog(
        rows = rows,
        errorText = errorText,
        noticeText = noticeText,
        confirming = confirming,
        categories = categories,
        accounts = accounts,
        iconMode = iconMode,
        exclusionEnabled = exclusionEnabled,
        excludedIds = excludedIds,
        onToggleExcluded = { id -> viewModel.toggleExcluded(id) },
        // 批量选择（2026-10-22 批次 35 / N5）：默认全选，未勾选的行不入账、原样留在待确认
        selectedIds = selectedIds,
        onToggleSelected = { id -> viewModel.toggleSelected(id) },
        onSetAllSelected = { all -> viewModel.setAllSelected(rows.map { it.id }, all) },
        onRowClick = { id ->
            errorText = null
            // 打开覆盖式编辑层（不再离开本页）；pendingBillEditId 仍是唯一信号
            container.pendingBillEditId.value = id
        },
        onDelete = { id -> viewModel.delete(id) { error -> errorText = error } },
        // 快速选择：失败同样就地提示（走弹窗内的 DialogErrorText，不用应用级提示）
        onPickCategory = { id, categoryId -> viewModel.updateCategory(id, categoryId) { errorText = it } },
        onPickType = { id, type -> viewModel.updateType(id, type) { errorText = it } },
        onPickFromAccount = { id, accountId -> viewModel.updateAccount(id, accountId) { errorText = it } },
        onPickToAccount = { id, accountId -> viewModel.updateToAccount(id, accountId) { errorText = it } },
        onConfirm = {
            confirming = true
            viewModel.confirmAll { result ->
                confirming = false
                errorText = result.error
                // R5：告知入账与暂存各几条——暂存不是静默失败，用户在账单页能看到并处理。
                // 2026-12-03 审查 W12：即使整体报错，也要把「已经成功的那部分」说出来，否则用户会重复确认。
                var done = if (result.suspendedCount > 0) {
                    "已入账 ${result.bookedCount} 条，暂存 ${result.suspendedCount} 条（原因见账单页）"
                } else {
                    "已添加 ${result.bookedCount} 条账单"
                }
                // C2（2026-12-06）：内容重复的草稿被跳过时必须说出来，不许静默消失
                if (result.duplicateCount > 0) {
                    done = done + "；" + result.duplicateCount + " 条与已有暂存账单重复，未重复入账"
                }

                when {
                    result.error == null -> toast?.showOrIgnore(done, ToastSeverity.SUCCESS)
                    result.bookedCount > 0 || result.suspendedCount > 0 ->
                        toast?.showOrIgnore("$done；另有部分未处理：${result.error}", ToastSeverity.ERROR)
                    else -> Unit // 整体失败：错误已在弹窗内就地显示
                }
            }
        }
    )

    // 编辑层（D1）：全屏弹层，覆盖在确认弹窗之上；两个窗口并存，确认弹窗不被卸载
    editingId?.let { id ->
        PendingBillEditOverlay(
            container = container,
            pendingBillId = id,
            onDone = { container.pendingBillEditId.value = null },
            onManageCategories = onManageCategories,
            onEditAccounts = onEditAccounts
        )
    }
}

/**
 * 待确认账单编辑层（2026-10-06 批次 25 / D1）：把记账页表单整体放进**铺满全屏的 Dialog**。
 *
 * 为什么不是 nav 路由：路由会离开本页 ⇒ 确认弹窗被卸载，返回时重建（视觉「消失又弹出」、宿主状态丢失）。
 * 全屏 Dialog 与确认弹窗一样是独立窗口，**后创建者在上**，因此天然「叠在确认弹窗之上」且不关掉它。
 * 返回键与点击外部都走 [onDone]（等同记账页的「返回」，不保存草稿改动）。
 */
@Composable
internal fun PendingBillEditOverlay(
    container: AppContainer,
    pendingBillId: Long,
    onDone: () -> Unit,
    onManageCategories: (RecordType) -> Unit,
    onEditAccounts: () -> Unit
) {
    Dialog(
        onDismissRequest = onDone,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            RecordScreen(
                container = container,
                recordId = 0L,
                pendingBillId = pendingBillId,
                onDone = onDone,
                onManageCategories = onManageCategories,
                onEditAccounts = onEditAccounts
            )
        }
    }
}
