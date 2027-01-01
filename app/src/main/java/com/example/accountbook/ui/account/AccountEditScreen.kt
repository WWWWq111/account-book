package com.example.accountbook.ui.account

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.domain.model.Account
import com.example.accountbook.ui.components.AccountIcon
import com.example.accountbook.ui.components.EmptyState
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.ReorderableListState
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.reorderableItem
import com.example.accountbook.ui.components.rememberReorderableList
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.showOrIgnore
import kotlinx.coroutines.launch

/**
 * 「编辑账户」页（2026-09-24 批次 17 R5 / D8）——从记账页账户区标题行的「编辑账户」进入。
 *
 * 职责**只有两件**：① 控制账户在**记账页账户选择器**里的显示 / 隐藏；② 拖动调整顺序。
 * 不提供账户名 / 图标 / 余额的编辑（那是「账户」页与账户管理页的事），
 * 因此与 AccountManageScreen 是两个不同职责的页面，不合并。
 *
 * 关键口径：
 * - **顺序与账户页完全一致**：数据源同为 AccountRepository.observeAll() + AccountViewModel.groupParents，
 *   排序键同为「父级 sortOrder → 子级 sortOrder, id」；拖动松手走 AccountViewModel.reorderChildren，
 *   与账户页写入同一套 sortOrder，因此不存在第二套排序。
 * - 拖动只在**所属父账户内**调整：账户页的展示顺序是父级优先，跨父级拖动无法用同一个 sortOrder 表达，
 *   强行落库会让两页顺序分叉；这也是通用组件 rememberReorderableList 的槽位语义（预览列表即所属父级子账户）。
 * - 显隐落库到 DataStore 偏好 hiddenAccountIds，**只影响记账页选择器**，账户页 / 统计页照旧展示全部账户。
 * - 与 R4 同一口径：**无拖动柄**，长按整行拖动；用法收进标题右侧的 InfoHint。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AccountEditScreen(onBack: () -> Unit) {
    val viewModel: AccountViewModel = viewModel(factory = AccountViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toast = LocalAppToast.current

    // 只展示「已激活子账户」：与记账页选择器的候选集相同（未激活账户本来就不在选择器里）
    val groups: List<Pair<Account, List<Account>>> = state.rows.mapNotNull { row ->
        val children = row.children.filter { it.isActivated }
        if (children.isEmpty()) null else row.parent to children
    }

    val listState = rememberLazyListState()
    val showScrollToTop by rememberScrollToTopVisible(listState, thresholdItems = 2)
    val scrollScope = rememberCoroutineScope()

    // 每个父级一个独立的拖动状态：顺序键是「父级内子账户 sortOrder」，落库走与账户页同一个 reorderChildren
    val reorderStates: List<ReorderableListState<Account>> = groups.map { (parent, children) ->
        key(parent.id) {
            rememberReorderableList(
                items = children,
                keyOf = { it.id },
                // 本页是整页可滚动的 LazyColumn：必须传共享的 listState，组件才能做交换后的
                // 视口语义校正（按住原视口 / 被拖项越出视口时跟随），否则长列表拖到边缘不跟随。
                // 2026-09-25：组件已改为按 key 反查真实全局索引（不再把 preview 局部索引当全局索引），
                // 本页「每个父级前有分组标题」造成的偏移因此被正确换算，原先的已知近似已消除。
                listState = listState,
                spacing = 8.dp
            ) { ordered ->
                viewModel.reorderChildren(parent.id, ordered.map { it.id })
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("编辑账户")
                        InfoHint(
                            lines = listOf(
                                "开关控制账户是否出现在记账页的账户选择里；账户页与统计页始终显示全部账户",
                                "长按整行可拖动排序，只在所属父账户内调整，顺序与账户页一致",
                                "这里不能改名 / 换图标 / 改余额，那些在「账户」页操作"
                            ),
                            contentDescription = "编辑账户说明"
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )

            if (groups.isEmpty()) {
                EmptyState("暂无可设置的账户，请到「账户」页设置余额")
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    groups.forEachIndexed { index, (parent, _) ->
                        item(key = "parent_${parent.id}") {
                            Text(
                                text = parent.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        val reorder = reorderStates[index]
                        items(reorder.preview, key = { it.id }) { account ->
                            val dragging = reorder.isDragging(account.id)
                            AccountVisibilityRow(
                                account = account,
                                visible = account.id !in state.hiddenAccountIds,
                                onVisibleChange = { visible ->
                                    viewModel.setAccountHidden(account.id, !visible) { error ->
                                        if (error != null) {
                                            toast?.show(error, ToastSeverity.ERROR)
                                        } else {
                                            toast?.showOrIgnore(
                                                if (visible) "已显示「${account.name}」" else "已隐藏「${account.name}」",
                                                ToastSeverity.SUCCESS
                                            )
                                        }
                                    }
                                },
                                modifier = (if (dragging) Modifier else Modifier.animateItem())
                                    .reorderableItem(state = reorder, item = account)
                            )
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
}

/**
 * 一行账户：图标 + 名称 + 显示开关；整行长按可拖动。
 * **无拖动柄**（2026-09-24 批次 17 R4 / R5 同一口径），只读展示，不提供任何编辑入口。
 */
@Composable
private fun AccountVisibilityRow(
    account: Account,
    visible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AccountIcon(account = account, boxSize = 36.dp, iconSize = 20.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = account.name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = visible, onCheckedChange = onVisibleChange)
    }
}
