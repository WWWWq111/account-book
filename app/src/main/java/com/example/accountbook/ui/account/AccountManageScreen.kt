package com.example.accountbook.ui.account

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.Account
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.reorderableItem
import com.example.accountbook.ui.components.rememberReorderableList
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.launch

/**
 * 账户管理页（v5.1.0）：把「账户名称编辑」「账户删除（父账户）」「账户拖动排序」从账户页收拢到这里，
 * 账户页只保留日常查看与记账相关操作。拖动排序复用通用组件 `reorderableItem`。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AccountManageScreen(container: AppContainer, onBack: () -> Unit) {
    val viewModel: AccountViewModel = viewModel(factory = AccountViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toast = LocalAppToast.current

    var renamingParent by remember { mutableStateOf<Account?>(null) }
    var deletingParent by remember { mutableStateOf<Account?>(null) }
    /** 弹窗内错误提示（v5.4.0）：对话框是独立窗口，应用级居中提示会被它挡住，故失败在弹窗内显示 */
    var dialogError by remember { mutableStateOf<String?>(null) }

    fun showError(message: String?) {
        if (message != null) toast?.show(message, ToastSeverity.ERROR)
    }

    val rows = state.rows
    val listState = rememberLazyListState()
    // 返回顶部（2026-09-13 需求）：本页没有悬浮按钮，直接贴右下角
    // 父账户卡很高（约 2-3 张一屏），滚过约一屏即出现
    val showScrollToTop by rememberScrollToTopVisible(listState, thresholdItems = 2)
    val scrollScope = rememberCoroutineScope()
    // 拖动排序走通用组件：拖拽中重排预览列表 + 非拖拽项 animateItem（与子账户同一手感来源）
    val reorderState = rememberReorderableList(
        items = rows,
        keyOf = { it.parent.id },
        listState = listState,
        spacing = 12.dp
    ) { newRows ->
        viewModel.reorderParents(newRows.map { it.parent.id })
    }

    // 页面内容 + 悬浮「返回顶部」按钮共用一个 Box（按钮固定在右下角）
    Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("账户管理")
                    // 2026-09-12：原来平铺在列表上方的一行长说明收进叹号弹窗（页面内触发 → 一级）
                    InfoHint(
                        lines = listOf(
                            "长按卡片可拖动排序",
                            "重命名与删除在每张卡片右侧"
                        ),
                        contentDescription = "账户管理说明"
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
        )


        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // 底部留白 ≥ 悬浮按钮带（16–56dp）+ 间距，避免最后一张卡被按钮压住
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(reorderState.preview, key = { it.parent.id }) { row ->
                val dragging = reorderState.isDragging(row.parent.id)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (dragging) Modifier else Modifier.animateItem())
                        .reorderableItem(state = reorderState, item = row),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 拖动柄已移除（2026-09-10）：长按整张卡片即可拖动，见顶部提示文案
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.parent.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = buildString {
                                    append("子账户 ${row.children.size} 个")
                                    val balance = row.totalBalance
                                    if (balance != null) {
                                        append(" · 总余额 ¥${Formatters.formatAmount(balance)}")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { dialogError = null; renamingParent = row.parent }) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "重命名${row.parent.name}",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = { deletingParent = row.parent }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "删除${row.parent.name}",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    ScrollToTopButton(
        visible = showScrollToTop,
        onClick = { scrollScope.launch { listState.animateScrollToItem(0) } },
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(16.dp)
    )
    }

    renamingParent?.let { account ->
        RenameParentDialog(
            account = account,
            errorText = dialogError,
            onDismiss = { renamingParent = null; dialogError = null },
            onConfirm = { newName ->
                // 2026-09-12 需求 B2-3（见 docs/20260912-需求提出-3.md）：按 message 是否为空决定是否提示——
                // 名称没改动时 ViewModel 不写库且 message 为 null，界面**静默关闭**（此前恒弹「已重命名账户」是假成功）。
                viewModel.renameParent(account.id, newName) { error, message ->
                    when {
                        error != null -> dialogError = error
                        message != null -> {
                            renamingParent = null
                            dialogError = null
                            toast?.showOrIgnore(message, ToastSeverity.SUCCESS)
                        }
                        else -> {
                            renamingParent = null
                            dialogError = null
                        }
                    }
                }
            }
        )
    }

    deletingParent?.let { account ->
        val childCount = rows.firstOrNull { it.parent.id == account.id }?.children?.size ?: 0
        DeleteAccountConfirmDialog(
            account = account,
            childCount = childCount,
            onDismiss = { deletingParent = null },
            onConfirm = {
                viewModel.deleteAccount(account) { error ->
                    if (error == null) {
                        toast?.showOrIgnore("已删除账户", ToastSeverity.SUCCESS)
                    } else {
                        showError(error)
                    }
                }
                deletingParent = null
            }
        )
    }
}
