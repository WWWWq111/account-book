package com.example.accountbook.ui.account

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.usecase.SummaryCalculator
import com.example.accountbook.ui.components.AccountIcon
import com.example.accountbook.ui.components.ReorderableListState
import com.example.accountbook.ui.components.reorderableDragGesture
import com.example.accountbook.ui.components.reorderableItemVisuals
import com.example.accountbook.ui.components.SwipeToDeleteBox
import com.example.accountbook.util.Formatters

/**
 * 账户页分组的三个积木（2026-09-25 批次 21「摊平」重构 + 批次 22 方案 A「纯留白」）。
 *
 * 摊平（批次 21）：父账户标题行、每个子账户行、分组末行都是 LazyColumn 的独立 item，
 * 子账户拖动换位时其它行走 `Modifier.animateItem()` 平滑让位。
 *
 * 纯留白（批次 22 方案 A）：**行与标题一律不设底色、不设阴影**，子行与页面同底色；
 * 分组只由两件事表达 —— 组标题的字号字重、组间 24dp vs 组内 0dp 的留白差。
 * 2026-09-25 用户否决「标题吸顶」（丑源 = 吸顶那条不透明色带）⇒ 标题是普通 Lazy item，随分组滚走。
 *
 * 细线边框（2026-09-25 追加口径）：每一组「标题 + 它的内容行」整体套一层 1dp 描边（无填充、无阴影），
 * 颜色 = 主题中性线色 `outlineVariant`、圆角只在整组四个角上。分组已摊平，边框由 AccountScreen 在
 * LazyColumn 之上按「槽位」统一绘制（[drawGroupBorders]），不再由每个 item 各画一段。
 *
 * 边框内上下留白取齐（2026-09-25 追加硬要求）：标题 top 与组内最后一行的 bottom 都用同一个
 * [GroupInnerPadding]（16dp），保证「内容 ↔ 上边框」= 「内容 ↔ 下边框」。
 */

/** 分组边框线宽：固定 1dp */
internal val GroupBorderWidth = 1.dp

/**
 * 边框内「内容 ↔ 上/下边框」的**共享**内边距（2026-09-25 用户硬要求：边框内上下留白必须相等）。
 *
 * 同一常量只用在两处、不许各写一个数字：① 分组标题的 top padding；
 * ② 组内**最后一个内容行**的 bottom padding（子账户行 / 空分组空态行）。组内行与行之间仍是
 * [RowVerticalPadding]，不动。
 */
private val GroupInnerPadding = 16.dp

/** 组内子账户行的上下内边距（既有值；只有组的最后一行把 bottom 换成 [GroupInnerPadding]） */
private val RowVerticalPadding = 6.dp

/** 分组边框圆角：只在整组的四个角上出现 */
internal val GroupBorderCorner = 12.dp

/** 画一段 90° 圆角；[radius] 已按线宽内缩，使描边外沿正好落在 item 边缘上。 */
private fun DrawScope.drawGroupCorner(
    color: Color,
    cx: Float,
    cy: Float,
    radius: Float,
    strokeWidth: Float,
    startAngle: Float
) {
    drawArc(
        color = color,
        startAngle = startAngle,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(cx - radius, cy - radius),
        size = Size(radius * 2f, radius * 2f),
        style = Stroke(width = strokeWidth)
    )
}

/**
 * 分组细线边框的**静态覆盖层**（2026-10-05 真机反馈修复）：画在 LazyColumn 内容之上。
 *
 * 摊平后一个分组 = 「标题 item + 内容 item(s) + 组尾 item」。若让每个 item 各画自己那一段边框，
 * 边框就会跟着 `Modifier.animateItem()` 的放置动画（以及拖动位移）一起走 —— 换位瞬间两侧竖线会在
 * 被让出的那个槽位处裂开一段、再随动画合拢，真机看到的就是「边框随拖动改变」。因此改为按**槽位**
 * 统一绘制：
 * - 组矩形 = 「标题 item 顶边」→「组尾 item 顶边」，这两个 item 都不带 `animateItem()`，
 *   拖动时槽位固定 ⇒ 边框逐帧不动；
 * - 画在 `drawContent()` 之后 ⇒ 被拖行（zIndex 上浮）也盖不住它，3% 缩放同样带不歪它；
 * - 标题 / 组尾滚出视口时对应的横边不画，竖线一直画到视口边缘（按槽位裁剪）。
 *
 * 竖线 / 横边一律用实心矩形（不是 Stroke），宽度正好 1dp；四角用 [drawGroupCorner] 补 12dp 圆角。
 */
internal fun DrawScope.drawGroupBorders(
    groupRanges: List<IntRange>,
    visibleItems: List<LazyListItemInfo>,
    color: Color,
    widthPx: Float,
    cornerPx: Float,
    horizontalInsetPx: Float,
    /** LazyColumn 的 contentPadding.top：`LazyListItemInfo.offset` 不含它，绘制前要补上 */
    verticalOffsetPx: Float
) {
    if (visibleItems.isEmpty()) return
    val x0 = horizontalInsetPx
    val x1 = size.width - horizontalInsetPx
    val viewportH = size.height
    val w = widthPx
    val r = cornerPx
    groupRanges.forEach { range ->
        val ofGroup = visibleItems.filter { it.index in range }
        if (ofGroup.isEmpty()) return@forEach
        val header = ofGroup.firstOrNull { it.index == range.first }
        val tail = ofGroup.firstOrNull { it.index == range.last }
        val topY = header?.offset?.toFloat()?.plus(verticalOffsetPx)
        val bottomY = tail?.offset?.toFloat()?.plus(verticalOffsetPx)
        val yStart = (if (topY != null) topY + r else 0f).coerceIn(0f, viewportH)
        val yEnd = (if (bottomY != null) bottomY - r else viewportH).coerceIn(0f, viewportH)
        if (yEnd > yStart) {
            drawRect(color, topLeft = Offset(x0, yStart), size = Size(w, yEnd - yStart))
            drawRect(color, topLeft = Offset(x1 - w, yStart), size = Size(w, yEnd - yStart))
        }
        if (topY != null && topY + w > 0f && topY < viewportH) {
            drawRect(color, topLeft = Offset(x0 + r, topY), size = Size(x1 - x0 - r * 2f, w))
            drawGroupCorner(color, x0 + r, topY + r, r - w / 2f, w, 180f)
            drawGroupCorner(color, x1 - r, topY + r, r - w / 2f, w, 270f)
        }
        if (bottomY != null && bottomY > 0f && bottomY - w < viewportH) {
            drawRect(color, topLeft = Offset(x0 + r, bottomY - w), size = Size(x1 - x0 - r * 2f, w))
            drawGroupCorner(color, x0 + r, bottomY - r, r - w / 2f, w, 90f)
            drawGroupCorner(color, x1 - r, bottomY - r, r - w / 2f, w, 0f)
        }
    }
}

/**
 * 分组首行（父账户标题行）：**普通 Lazy item**，随分组一起滚走（不吸顶、无遮盖层）。
 *
 * 内边距 = start/end 16dp + top [GroupInnerPadding] + bottom 8dp（分组标题 → 组内首行 8dp 不变）。
 */
@Composable
internal fun ParentAccountHeaderItem(
    row: ParentAccountRow,
    onAddChild: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            // 2026-09-25 用户否决吸顶（「太丑」，丑源就是吸顶那条不透明色带）⇒ 标题是普通 Lazy item，
            // 随分组一起滚走：无底色、无阴影；分组边框由 AccountScreen 的静态覆盖层统一画（见 drawGroupBorders）。
            // 顶上留白 = 共享常量 GroupInnerPadding（与组内最后一行的 bottom 同值）
            .padding(start = 16.dp, end = 16.dp, top = GroupInnerPadding, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 2026-09-24 批次 19 R1：父账户标题只是分组标题（名称 / 总余额 / 添加子账户），
            // 没有需要展示或更换图标的场景；图标与颜色编辑只保留给子账户（下方 [ChildAccountItem]）。
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.parent.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (row.totalBalance == null) {
                    Text(
                        text = "未激活",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "总余额 ¥${Formatters.formatAmount(row.totalBalance)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(onClick = onAddChild) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "添加子账户",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 子账户行（摊平后的 Lazy item）：**完全透明** —— 不设底色、不设阴影，左右各 16dp 与改前卡片内边距一致。
 *
 * 拖动的表现拆成两层（与改前一致）：负责位移 / 尺寸的 [reorderableItemVisuals]（尺寸必须取整行高度），
 * 真正的长按手势挂在 [ChildAccountRow] 内的行上（中间夹着左滑容器，手势挂最内层才不会与左滑抢事件）。
 *
 * 2026-10-05 真机反馈修复：行**不再自己画边框**（那样会跟着 `animateItem()` 的放置动画一起走），
 * 改为由 AccountScreen 在 LazyColumn 之上按槽位统一画静态边框，见 [drawGroupBorders]。
 */
@Composable
internal fun ChildAccountItem(
    child: Account,
    reorder: ReorderableListState<Account>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onReset: () -> Unit,
    onPickIcon: () -> Unit,
    onDelete: () -> Unit,
    /** 「可用额度」显示开关（关闭后额度行整行不渲染，2026-09-13） */
    creditLimitVisible: Boolean = true,
    /** 是否是组内最后一个内容行（决定「内容 ↔ 下边框」的留白，2026-09-25） */
    isLastInGroup: Boolean = false
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(Modifier.reorderableItemVisuals(reorder, child))
    ) {
        ChildAccountRow(
            child = child,
            onClick = onClick,
            onEdit = onEdit,
            onReset = onReset,
            onPickIcon = onPickIcon,
            onDelete = onDelete,
            modifier = Modifier.padding(horizontal = 16.dp),
            dragModifier = Modifier.reorderableDragGesture(reorder, child),
            creditLimitVisible = creditLimitVisible,
            // 组的最后一行承担「内容 ↔ 下边框」的留白 = 共享常量；其余行保持 6dp（组内行距不变）
            bottomContentPadding = if (isLastInGroup) GroupInnerPadding else RowVerticalPadding
        )
    }
}

/**
 * 分组没有子账户时的空态行：**不设底色、不设阴影**，只保留 16dp 左右内边距。
 *
 * 文案自带的 `padding(vertical = 8.dp)` 原样保留（批次 22 D2 把纵向留白归入「组内」= 0；
 * 这 8dp 是文案自身的行内边距、不是行距，故未改，见验收报告）。
 */
@Composable
internal fun EmptyChildrenItem(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = "暂无子账户",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
            // 空分组里这一行就是组的最后一个内容行 ⇒ 底内边距用共享常量
            modifier = Modifier.padding(top = 8.dp, bottom = GroupInnerPadding)
        )
    }
}

/**
 * 分组末行：**纯留白** —— 改前的「16dp 底色方块 + 1dp 阴影 + 12dp 间距」全部换成 [gapAfter] 高度的
 * `Spacer`，非末组由调用方传 24dp（组间距）、最后一个分组传 0.dp（参数语义不变：底部由列表留白承担）。
 */
@Composable
internal fun GroupTailItem(gapAfter: Dp, modifier: Modifier = Modifier) {
    Spacer(modifier = modifier.fillMaxWidth().height(gapAfter))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChildAccountRow(
    child: Account,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onReset: () -> Unit,
    onPickIcon: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    dragModifier: Modifier = Modifier,
    /** 「可用额度」显示开关（关闭后额度行整行不渲染，2026-09-13） */
    creditLimitVisible: Boolean = true,
    /** 内容底 ↔ 行底的内边距：组的最后一行传 [GroupInnerPadding]，其余行 [RowVerticalPadding] */
    bottomContentPadding: Dp = RowVerticalPadding
) {
    Box(modifier = modifier) {
        SwipeToDeleteBox(
            enabled = true,
            onDelete = onDelete
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // 行高固定：文案过长换行会让同一行高度与相邻行不一致，拖动槽位换算（按行高 × 位移）
                    // 就会错位，故保留 heightIn(min = 56.dp) + 文案单行省略。
                    // 2026-09-11 起外层容器不再写死高度，这里只用于保证行高一致与触摸目标够大。
                    .heightIn(min = 56.dp)
                    .clickable(onClick = onClick)
                    .then(dragModifier)
                    // 左 / 右 padding、行高、48dp 图标触摸区一律不动：只把「行底内边距」参数化
                    .padding(top = RowVerticalPadding, bottom = bottomContentPadding),
                verticalAlignment = Alignment.CenterVertically
            ) {
            // 2026-09-11 排查修复：原先 clickable 直接包在 28dp 的图标上，触摸区只有 28dp
            // （远小于 48dp 建议值，手指容易点不中）。改为外层 48dp 触摸区（可视化仍居中 28dp）：
            // CircleShape 裁剪保留在 48dp 外层上，点击涟漪覆盖整个触摸区，视觉不变。
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onPickIcon),
                contentAlignment = Alignment.Center
            ) {
                AccountIcon(account = child, boxSize = 28.dp, iconSize = 16.dp)
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = child.name, style = MaterialTheme.typography.bodyMedium)
                if (child.isCredit) {
                    // 2026-09-24 批次 17（信用彻底简化，路线①）：信用只有一个数字——剩余待还，
                    // 行内固定「信用 · 待还 ¥X」（未激活显示「信用 · 未激活」）。
                    // 不再有信用类型 / 分期 / 出账日 / 还款日 / 逾期 / 剩余天数 / 本期次期。
                    val statusLabel = if (child.isActivated) {
                        "待还 ¥${Formatters.formatAmount(SummaryCalculator.creditOutstanding(child.balance))}"
                    } else {
                        "未激活"
                    }
                    Text(
                        text = "${child.kind.displayName} · $statusLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // 可用额度（2026-09-13 B3）：**额度为空时整行不出现**，老账户展示与 v5.4.0 逐字一致
                    // 2026-09-13 追加：用户在设置 →「显示与提醒」里关掉后，即使填了额度也不显示
                    if (creditLimitVisible && child.creditLimit != null) {
                        val limit = child.creditLimit!!
                        val available = child.availableCredit ?: 0L
                        val overLimit = child.overLimitAmount
                        Text(
                            text = if (overLimit > 0L) {
                                "可用额度 ¥0 / ¥${Formatters.formatAmount(limit)} · 已超额 ¥${Formatters.formatAmount(overLimit)}"
                            } else {
                                "可用额度 ¥${Formatters.formatAmount(available)} / ¥${Formatters.formatAmount(limit)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        text = if (child.isActivated) {
                            "${child.kind.displayName} · 余额 ¥${Formatters.formatAmount(child.balance ?: 0L)}"
                        } else {
                            "${child.kind.displayName} · 未激活"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (child.isActivated) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.outline
                        }
                    )
                }
            }
            if (child.isActivated) {
                IconButton(onClick = onReset) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "重置为未激活",
                        tint = MaterialTheme.colorScheme.outline
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "编辑${child.name}",
                    tint = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
    }
}
