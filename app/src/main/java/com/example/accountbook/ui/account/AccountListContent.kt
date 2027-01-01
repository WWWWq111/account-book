package com.example.accountbook.ui.account

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Account
import com.example.accountbook.ui.components.EmptyState
import com.example.accountbook.ui.components.rememberReorderableList
import com.example.accountbook.ui.components.ReorderableListState

/**
 * 账户页的分组列表（2026-11-27 从 [AccountScreen] 抽出，P2-2）。
 *
 * 只负责「父账户分组 + 子账户行 + 拖动排序 + 分组边框」的布局；所有弹窗状态仍由
 * [AccountScreen] 持有，这里通过回调上报点击，避免列表与弹窗互相耦合。
 */
@Composable
internal fun AccountListContent(
    rows: List<ParentAccountRow>,
    creditLimitVisible: Boolean,
    listState: LazyListState,
    onAddChild: (Long) -> Unit,
    onCreditClick: (Account) -> Unit,
    onBalanceClick: (Account) -> Unit,
    onEdit: (Account) -> Unit,
    onPickIcon: (Account) -> Unit,
    onReset: (Account) -> Unit,
    onDelete: (Account) -> Unit,
    onReorder: (Long, List<Long>) -> Unit
) {
    if (rows.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize()) {
            EmptyState(text = "暂无账户，点击右下角添加")
        }
        return
    }
    Column(modifier = Modifier.fillMaxSize()) {
        // 父账户分组只做展示与日常操作；名称编辑/删除/拖动排序统一在「账户管理」页（右上角管理入口）
        // 每个父级一份拖动状态（与编辑账户页同一写法）。子账户行摊平成 LazyColumn 的独立 item 后，
        // 「其它行让位」由这些 item 上的 Modifier.animateItem() 提供（与分类管理 / 账户管理同一套机制）。
        // listState 必须传：子账户行散布在整页列表里，拖出视口时需要视口跟随；
        // 组件内部按 key 反查真实全局索引，故分组标题造成的偏移不会算错。
        val childReorders: List<ReorderableListState<Account>> = rows.map { row ->
            key(row.parent.id) {
                rememberReorderableList(
                    items = row.children,
                    keyOf = { it.id },
                    listState = listState,
                    spacing = 0.dp
                ) { ordered ->
                    onReorder(row.parent.id, ordered.map { it.id })
                }
            }
        }

        // 分组边框的「槽位范围」（静态覆盖层用）：每个分组 = 标题 item .. 组尾 item。
        // 子账户拖动只改 preview 的顺序、不改 item 数量，因此拖动全程这些索引范围恒定。
        val groupRanges = buildList {
            var slotIndex = 0
            rows.forEach { row ->
                val contentCount = if (row.children.isEmpty()) 1 else row.children.size
                val start = slotIndex
                slotIndex += 1 + contentCount + 1
                add(start until slotIndex)
            }
        }
        val borderColor = MaterialTheme.colorScheme.outlineVariant
        // 列表左右/顶部内边距：覆盖层画分组边框时必须与它对齐
        // （左右 = 边框到视口边缘的距离；top 不计入 LazyListItemInfo.offset，绘制时要补上）
        val listSidePadding = 16.dp
        val listTopPadding = 16.dp

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                // 分组细线边框画在内容之上、几何按「槽位」取（标题 item 顶边 → 组尾 item 顶边）：
                // 这两个 item 都不带 animateItem()，所以拖动换位 / 放大 3% 时边框逐帧不动、也不被盖住。
                .drawWithContent {
                    drawContent()
                    drawGroupBorders(
                        groupRanges = groupRanges,
                        visibleItems = listState.layoutInfo.visibleItemsInfo,
                        color = borderColor,
                        widthPx = GroupBorderWidth.toPx(),
                        cornerPx = GroupBorderCorner.toPx(),
                        horizontalInsetPx = listSidePadding.toPx(),
                        verticalOffsetPx = listTopPadding.toPx()
                    )
                },
            // 底部留白 ≥ 悬浮按钮带（84–124dp）+ 间距，避免最后一个分组被按钮压住
            contentPadding = PaddingValues(
                start = listSidePadding,
                end = listSidePadding,
                top = listTopPadding,
                bottom = 140.dp
            )
        ) {
            rows.forEachIndexed { index, row ->
                val reorder = childReorders[index]
                // 分组标题（父账户名 + 总余额 + ➕）：2026-09-25 用户否决吸顶 ⇒ 普通 item，随分组滚走
                item(key = "parent_${row.parent.id}") {
                    ParentAccountHeaderItem(
                        row = row,
                        onAddChild = { onAddChild(row.parent.id) }
                    )
                }
                if (reorder.preview.isEmpty()) {
                    item(key = "empty_${row.parent.id}") { EmptyChildrenItem() }
                } else {
                    itemsIndexed(reorder.preview, key = { _, child -> child.id }) { childIndex, child ->
                        val dragging = reorder.isDragging(child.id)
                        ChildAccountItem(
                            child = child,
                            reorder = reorder,
                            // 非被拖项挂 LazyItemScope 的 animateItem()（框架布局动画 = 「其它行让位」）；
                            // 被拖项**刻意不加**，否则会与跟手位移补偿叠加
                            modifier = if (dragging) Modifier else Modifier.animateItem(),
                            onClick = {
                                if (child.isCredit) onCreditClick(child) else onBalanceClick(child)
                            },
                            onEdit = { onEdit(child) },
                            onPickIcon = { onPickIcon(child) },
                            onReset = { onReset(child) },
                            onDelete = { onDelete(child) },
                            creditLimitVisible = creditLimitVisible,
                            // 组内最后一行承担「内容 ↔ 下边框」的共享留白
                            isLastInGroup = childIndex == reorder.preview.lastIndex
                        )
                    }
                }
                // 分组末行：批次 22 方案 A 起是纯留白 —— 组间 24dp（组内行距 0），最后一个分组传 0
                item(key = "tail_${row.parent.id}") {
                    GroupTailItem(gapAfter = if (index < rows.lastIndex) 24.dp else 0.dp)
                }
            }
        }
    }
}
