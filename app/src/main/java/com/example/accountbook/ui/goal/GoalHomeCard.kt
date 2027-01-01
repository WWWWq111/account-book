package com.example.accountbook.ui.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.GoalDisplayMode
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.usecase.GoalCalculator
import com.example.accountbook.ui.components.needsVerticalScroll

/**
 * 首页目标卡（2026-09-16 需求 2 / D5；2026-09-23 批次 15 修复不再截断；2026-09-24 批次 17 R3 调整样式与撑满策略）。
 *
 * 固定在首页汇总卡与「最近账单」之间，**渲染全部进行中目标**——原实现 `take(maxRows)` + 「还有 X 个目标」
 * 会把目标藏起来，用户明确要求不隐藏任何进行中目标。轮播里这一页高于容器时由 `AppCarousel` 挂
 * 页内纵向滚动，上下滑动即可看全，左右翻页不受影响；调用方负责在 `active` 为空时不渲染本卡。
 *
 * **不显示「我的目标」这类卡片标题**（2026-09-16 反馈）：直接列目标名。
 *
 * ## 样式与布局（批次 17 R3）
 *
 * - 目标名用 `titleMedium + SemiBold`（与首页「最近账单」、目标管理页卡片标题同级，不新造字号常量）；
 * - 「管理目标」图标放在**第一个目标的名称行右侧**（[onManage]）——它就是某一行的一部分，
 *   随页内滚动滚走是可接受的，因此不再需要 `AppCarousel` 的固定层 / 宽度占位；
 * - 进度条（及其剩余文案）在名称行**下方独占整行全宽**，不再被 48dp 图标占位挤短；
 * - 每张卡内不会出现两个「管理目标」图标。
 *
 * ## 撑满策略（批次 17 R3.3 / R3.4；批次 18 R1 修订为「装得下才撑满，装不下就滚动」）
 *
 * - [shouldFillHeight] 为真（进行中目标 ≤ [MAX_FILLED_GOALS] 个、拿到了锚定容器高度、且**装得下**）时：
 *   卡片用 `heightIn(min = 容器高)` 从下方兜底、内部 Column 用 `Arrangement.SpaceBetween` 把行距撑开，
 *   **不触发页内滚动**；
 * - 目标更多、或内容自然高真的超过容器时：不撑满，按自然高度 + 固定 6dp 行距排版，
 *   自然高 > 容器高才页内滚动（[shouldScroll]）——**绝不再静默裁掉文字**；
 * - 不能用 `fillMaxHeight()` 实现撑满：本卡是在 `wrapContentHeight(unbounded = true)`（父约束高无穷）
 *   下测量的，撑满必须依赖调用方（`AppCarousel`）回传的锚定容器高度 [containerHeight]；
 * - **不能用 `Modifier.height(containerHeight)` 施加强制高度**：那样卡片被压成容器高后，
 *   `AppCarousel` 量到的「自然高」恒等于容器高，溢出永远判不出来（见 [shouldFillHeight] 注释）。
 *   这里改用 `heightIn(min = …)` 只从下方兜底，内容装不下时卡片仍会长到真实自然高。
 *
 * @param containerHeight 轮播锚定容器高度（`AppCarousel` 的 content 第二参数）；0 表示还没量到 / 单页退化，此时不撑满
 */
@Composable
fun GoalHomeCard(
    rows: List<GoalRow>,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
    containerHeight: Dp = 0.dp
) {
    // 纯逻辑兜底：这里永远渲染最全的一份（见 [goalCardRows]，禁止再引入 take）
    val allRows = goalCardRows(rows)
    val density = LocalDensity.current
    // 卡片**测量到的高度**（px）：`heightIn(min = …)` 已生效，所以它是 max(内容自然高, 容器高)，
    // **不是**「不受约束的自然高」。撑满时它恰好等于容器高，因此 [shouldFillHeight] 的比较必须用 `<=`
    // ——收紧成 `<` 会静默失效（详见 [shouldFillHeight] 的实情说明）。
    var naturalHeightPx by remember(allRows.size) { mutableIntStateOf(0) }
    val containerHeightPx = with(density) { containerHeight.roundToPx() }
    val fillHeight = shouldFillHeight(allRows.size, naturalHeightPx, containerHeightPx)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { naturalHeightPx = it.height }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (fillHeight) Modifier.heightIn(min = containerHeight) else Modifier)
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 12.dp),
            // 撑满时把多余空间分摊到各行之间；不撑满时保持顶对齐 + 行内固定 6dp 间距
            verticalArrangement = if (fillHeight) Arrangement.SpaceBetween else Arrangement.Top
        ) {
            allRows.forEachIndexed { index, row ->
                if (index > 0) Spacer(modifier = Modifier.height(6.dp))
                // 每个目标 = 名称行（含管理入口）+ 独占整行的进度 / 说明
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = row.goal.title.ifBlank { "未命名目标" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            // 目标名是用户自由输入：限一行、超出省略，避免把卡片撑高
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        // 管理入口只挂在第一个目标的名称行右侧：图标是行的一部分，滚动时随之滚走；
                        // 进度条在下一行起独占整行，不受这里 48dp 触摸区影响
                        if (index == 0) {
                            GoalManageButton(onClick = onManage)
                        }
                    }
                    // 展示方式由目标自己决定（2026-09-16 需求 3）；
                    // 自由目标已在 GoalCalculator.displayMode 里回落「数值」，这里不用再判类型
                    val target = row.summary.target
                    if (GoalCalculator.displayMode(row.goal) == GoalDisplayMode.PROGRESS &&
                        target != null && target > 0L
                    ) {
                        // 进度条前留白 4dp → 2dp（批次 18 R1 / D9 压缩）
                        Spacer(modifier = Modifier.height(2.dp))
                        GoalProgressBar(
                            fraction = GoalCalculator.barFraction(row.summary),
                            tone = if (row.goal.kind == GoalKind.SPEND_CAP) {
                                GoalProgressTone.CAP
                            } else {
                                GoalProgressTone.SAVINGS
                            },
                            state = when {
                                row.over -> GoalProgressState.OVER
                                row.achieved -> GoalProgressState.ACHIEVED
                                else -> GoalProgressState.NORMAL
                            }
                        )
                        val label = GoalCalculator.remainingLabel(row.goal, row.summary)
                        if (label != null) {
                            // 文案前留白 2dp → 0（批次 18 R1 / D9 压缩）
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (row.over) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        // 数值模式：合并「金额 / 目标额 · 剩余」成一行（批次 18 R1 / D1，文案唯一来源）
                        // 单行 + 省略号：超出宽度是**显式**截断（用户 2026-09-24 明确接受），
                        // 与「列表条数不静默截断」硬规则不冲突（用户看得见省略号）。
                        // 自由目标 / 没有目标金额（valueSummaryLabel == null）回落备注或「进行中」。
                        val valueLabel = GoalCalculator.valueSummaryLabel(row.goal, row.summary)
                        Text(
                            text = valueLabel
                                ?: (row.goal.note?.takeIf { it.isNotBlank() } ?: "进行中"),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (row.over) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * 撑满容器高度的**最大目标数**（批次 17 R3.4 定稿常量）。
 *
 * 进行中目标 ≤ 本值 → 撑满锚定容器且不滚动；> 本值 → 正常间距、超出容器才页内滚动。
 */
internal const val MAX_FILLED_GOALS = 3

/**
 * 目标页是否**撑满容器高度**（**纯函数**，便于 JVM 单测；批次 18 R1 修订）。
 *
 * 三个条件**全部成立**才撑满：① 进行中目标 1..[MAX_FILLED_GOALS] 个（0 个时调用方不渲染本卡）；
 * ② 已拿到锚定容器高（[containerHeightPx] > 0）；③ **装得下**——[naturalHeightPx] 还没量到（≤ 0）
 * 或 ≤ 容器高。
 *
 * **`naturalHeightPx` 的实情（2026-09-24 复核纠正）**：它是卡片在 `heightIn(min = 容器高)`
 * 生效后量到的高度，即 **max(内容自然高, 容器高)**，**不是**「不受约束的自然高」。撑满时内容不高于
 * 容器，该值恰好**等于**容器高，所以条件③必须写成 `<=`——**收紧成 `<` 会立刻静默失效**
 * （第二次测量起恒为容器高、判据恒假，撑满反复开关、高度抖动）。
 *
 * **强制高度的陷阱（批次 17 兜底失效的原因，改这里前必读）**：若改用
 * `Modifier.height(containerHeight)` 把卡片**强制**成容器高，量到的值就**恒等于**容器高
 * （连「内容更高」都量不出来），溢出判断彻底失效。因此本卡只从下方兜底
 * （`heightIn(min = …)`）：装得下时卡片=容器高（可 SpaceBetween 分摊），装不下时卡片仍长到真实
 * 自然高，由 [shouldScroll] 让 `AppCarousel` 挂页内滚动——**任何情况下都不再静默裁字**。
 */
internal fun shouldFillHeight(goalCount: Int, naturalHeightPx: Int, containerHeightPx: Int): Boolean =
    goalCount in 1..MAX_FILLED_GOALS &&
        containerHeightPx > 0 &&
        (naturalHeightPx <= 0 || naturalHeightPx <= containerHeightPx)

/**
 * 目标页是否需要**页内纵向滚动**（**纯函数**，便于 JVM 单测；批次 18 R1 修订）：
 * 判据只剩「内容自然高**严格高于**容器高」——不再看目标数。
 *
 * 撑满（[shouldFillHeight]）时卡片=容器高，自然高 ≤ 容器高，本函数自然为 false，用户要的
 * 「装得下就刚好铺满、不能滑」不变；≤ [MAX_FILLED_GOALS] 个目标**真的装不下**时也必须滚动，
 * 不允许再静默裁掉「距离目标」那一行。容器高未量到（0）时不滚，与 [needsVerticalScroll] 一致。
 */
internal fun shouldScroll(naturalHeightPx: Int, containerHeightPx: Int): Boolean =
    needsVerticalScroll(naturalHeightPx, containerHeightPx)

/**
 * 首页目标卡要渲染的目标行（**纯函数**，便于 JVM 单测）：原样返回全部进行中目标。
 *
 * 存在的唯一目的就是把这个「不许截断」的不变量钉成可测代码：历史缺陷是 `take(2)` 把多余目标藏起来
 * 并显示「还有 X 个目标」。任何想在这里加 `take` / 过滤的改动都会让 `GoalHomeCardRowsTest` 失败。
 */
internal fun goalCardRows(rows: List<GoalRow>): List<GoalRow> = rows

/** 管理目标图标按钮：只挂在第一个目标的名称行右侧 */
@Composable
private fun GoalManageButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            imageVector = Icons.Filled.Tune,
            contentDescription = "管理目标",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
