package com.example.accountbook.ui.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.accountbook.data.preferences.HomeCarousel
import com.example.accountbook.data.preferences.HomeCarouselConfig
import com.example.accountbook.data.preferences.UserPreferences
import com.example.accountbook.data.preferences.toHomeCarousel
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.reorderableItem
import com.example.accountbook.ui.components.rememberReorderableList

/**
 * 「首页卡片」设置弹窗（2026-09-23 批次 15 / 阶段 2；批次 17 R3 移除自动播放与切换间隔）。
 *
 * - 页面打开、屏幕上只有它一层 → **一级弹窗**（系统 `AlertDialog`）；
 * - **草稿态 + 「确认」生效**：勾选 / 排序都只落本地草稿，取消或点弹窗外部直接丢弃；
 * - **本项不改任何金额，因此不需要强制提醒弹窗**（与「未改动则静默关闭」的既有口径一致）；
 * - 超过 5 张 / 想取消最后一张 → **拒绝 + 就地提示**（[HomeCarouselConfig.toggle] 的返回值），
 *   复选框状态随之回退，不静默丢用户的勾选（AGENTS 硬规则④）；
 * - 轮播不自动播放、也没有切换间隔，所以弹窗里只剩「卡片勾选 + 显示顺序」两组设置。
 *
 * 滚动容器（2026-09-24 批次 22）：**内容整体就是一个 `LazyColumn`**（原 `DialogScrollColumn`
 * 内部的 `verticalScroll` 换成 Lazy 列表，不再同方向嵌套滚动）。
 * 「显示顺序」各行必须是 LazyColumn 的 item，才能给**非拖拽项**挂
 * `LazyItemScope.animateItem()`——那正是分类管理页 / 账户管理页 / 编辑账户页三处「其它行让位」
 * 动画的唯一来源（框架布局动画），本弹窗因此与它们**同一套机制**，没有新增任何自绘动画 / 参数。
 * 上半部分（卡片勾选 + 说明 + 分隔线 + 小标题）原样收进单个 header item，内部仍是原尺寸、
 * 原 `spacedBy(12.dp)` 的普通 `Column`；header 末尾补 4dp，使「8dp(LazyColumn 间距) + 4dp」
 * 等于改动前 header 与顺序列表之间的 12dp，视觉零变化。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeCardsDialog(
    preferences: UserPreferences,
    onConfirm: (HomeCarousel) -> Unit,
    onDismiss: () -> Unit
) {
    // 已保存值（用于「没改动就静默关闭」的比较）与草稿：打开时从已保存值起步
    val saved = remember(preferences) { preferences.toHomeCarousel() }
    var draft by remember { mutableStateOf(saved) }
    /** 就地校验提示（null = 无） */
    var inputError by remember { mutableStateOf<String?>(null) }

    // 排序复用通用长按拖动组件。滚动容器已从 verticalScroll 改为 LazyColumn，
    // 故必须传入 listState：交换后由通用组件校正视口锚点（与分类管理页同一处理）。
    // spacing 须与下方 LazyColumn 的 verticalArrangement 一致，供槽位/换位阈值换算。
    val listState = rememberLazyListState()
    val reorder = rememberReorderableList(
        items = draft.cards,
        keyOf = { it.name },
        listState = listState,
        spacing = 8.dp
    ) { ordered -> draft = draft.copy(cards = ordered) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("首页卡片") },
        text = {
            LazyColumn(
                state = listState,
                // 与 DialogScrollColumn 的默认 maxHeight 一致（弹窗标题与按钮位置固定，只滚内容）
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 上半部分原样收进单个 header item：内部 Column 的间距 / 行高 / 字号一律不变。
                // 末尾 4dp 补足「LazyColumn 的 8dp 间距」到原有 12dp 的差值（视觉零变化）。
                item(key = "home_cards_settings") {
                    Column(
                        modifier = Modifier.padding(bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "卡片（最多 " + HomeCarouselConfig.MAX_CARDS + " 张）",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        HomeCarouselConfig.CANDIDATES.forEach { card ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = card in draft.cards,
                                    onCheckedChange = {
                                        val result = HomeCarouselConfig.toggle(draft.cards, card)
                                        draft = draft.copy(cards = result.cards)
                                        inputError = result.error
                                    }
                                )
                                // R4①（2026-10-17 批次 29）：卡片名**最多两行**，超出用省略号——
                                // 勾选框与文字仍在同一排，短名（如「总余额」）永远单行，
                                // 只有内容超出行上限才换行，且不会把勾选框挤走或把弹窗撑破。
                                Text(
                                    text = card.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        DialogErrorText(inputError)
                        Text(
                            text = "「目标」在目标功能关闭或没有进行中目标时自动跳过，不占位置",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        HorizontalDivider()

                        Text(text = "显示顺序（长按拖动）", style = MaterialTheme.typography.bodyLarge)
                    }
                }

                itemsIndexed(reorder.preview, key = { _, card -> card.name }) { index, card ->
                    val dragging = reorder.isDragging(card.name)
                    // 拖动中的表现**刻意与「账户页拖动子账户」一致**（2026-09-24 批次 20 R5）：
                    // 只用通用组件自带的 visuals（按补偿量平移 + 拖动中放大 3% + 置顶），
                    // 不再额外叠阴影 / 主色描边 / 淡色底——上一轮那套被判定为"脱离预期"。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            // 非拖拽项挂 LazyItemScope 的 animateItem()：与分类管理页同款「其它行让位」；
                            // 被拖项**刻意不加**（会与跟手位移补偿叠加）
                            .then(if (dragging) Modifier else Modifier.animateItem())
                            // reorderableItem 必须挂在**行最外层**：位移 / 缩放才会连背景一起移动
                            .reorderableItem(reorder, card)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = (index + 1).toString() + ". " + card.label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        // 拖动柄已移除（2026-09-24 批次 17 R4）：长按整行即可拖动，
                        // 用法由上方标题「显示顺序（长按拖动）」说明（与账户管理页先例一致）。
                    }
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确认",
                onClick = {
                    // 未改动 → 静默关闭，不写库、不提示（与功能开关同一口径）
                    if (draft == saved) onDismiss() else onConfirm(draft)
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}
