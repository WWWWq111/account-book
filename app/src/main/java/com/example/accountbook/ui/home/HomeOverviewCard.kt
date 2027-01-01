package com.example.accountbook.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.HomeSummaryItem
import com.example.accountbook.domain.model.HomeSummaryStat
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import com.example.accountbook.util.Formatters

@Composable
internal fun OverviewCard(
    state: HomeUiState,
    /** 卡片上要显示的金额统计（顺序 = 显示顺序；上限 4 ⇒ 永远最多 2 行，见 HomeSummaryConfig） */
    stats: List<HomeSummaryItem>,
    showAmounts: Boolean,
    onToggleAmounts: () -> Unit,
    onRefresh: () -> Unit,
    onShowBreakdown: (BreakdownSpec) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onShowBreakdown(balanceSpec(state)) }
                ) {
                    Text(
                        text = "账户总余额",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = maskedAmount(state.totalBalance, showAmounts),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                IconButton(onClick = onToggleAmounts) {
                    Icon(
                        imageVector = if (showAmounts) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showAmounts) "隐藏金额" else "显示金额"
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "刷新"
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            // 2 列栅格（2026-10-17 批次 29 / R4 轻档）：条目由配置决定，但**上限 4 ⇒ 永远最多 2 行**，
            // 每项 weight(1f)，因此宽度与高度都不随数量变化（这正是那条「不改变卡片宽度」要求的兑现）。
            // 2026-10-17 批次 32：自定义统计项要遍历全量账单，逐项在组合期算会随每次重组（滚动、
            // 切显示金额、跨天 tick）重扫全表 → 主线程掉帧。按「配置 + 数据」缓存一次，循环里只查表。
            // 2026-11-25：key 必须是整个 state —— 旧 key 只含账单/账户，跨天或把账单改到昨天后
            // todayExpense 等字段变了但 key 不变，卡片会一直显示旧值（刷新重发 state 也无效）。
            val amountById = remember(stats, state) {
                stats.associate { it.id to it.amountOf(state) }
            }
            stats.chunked(2).forEachIndexed { rowIndex, rowItems ->
                if (rowIndex > 0) Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    rowItems.forEachIndexed { index, item ->
                        if (index > 0) Spacer(modifier = Modifier.width(12.dp))
                        SummaryItem(
                            label = item.label,
                            amount = amountById[item.id] ?: 0L,
                            color = item.colorOf(),
                            showAmounts = showAmounts,
                            modifier = Modifier.weight(1f),
                            onClick = { onShowBreakdown(item.specOf(state)) }
                        )
                    }
                    // 单数行时右侧留白与另一项等宽，保证该项仍是半宽（不会被拉成整行）
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.width(12.dp))
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * 一条统计项 → 首页汇总卡上的金额：全部预设项都直接取 [HomeUiState] 已算好的值
 * （2026-11-27 批次 37 / B7 删除自定义项后不再有组合期重算）。
 */
internal fun HomeSummaryItem.amountOf(state: HomeUiState): Long = when (stat) {
    HomeSummaryStat.MONTH_EXPENSE -> state.monthExpense
    HomeSummaryStat.TODAY_EXPENSE -> state.todayExpense
    HomeSummaryStat.MONTH_BALANCE -> state.monthBalance
    HomeSummaryStat.MONTH_INCOME -> state.monthIncome
    HomeSummaryStat.CREDIT_DUE -> state.creditDue
}

/** 统计项 → 语义色：口径里的「支出类」用支出色，「收入/结余类」用收入色 */
@Composable
internal fun HomeSummaryItem.colorOf(): Color {
    val income = stat == HomeSummaryStat.MONTH_INCOME || stat == HomeSummaryStat.MONTH_BALANCE
    return if (income) appIncomeColor() else appExpenseColor()
}

/** 一条统计项 → 明细弹窗内容（标题 + 计算规则 + 明细行 + 合计） */
internal fun HomeSummaryItem.specOf(state: HomeUiState): BreakdownSpec {
    val ruleLines = ruleLines()
    // 2026-10-17 批次 32 修：系统项改成**穷尽 when(stat)**。原先是一串 `stat == X` 的 when，
    // 新增一个 HomeSummaryStat 条目时编译器不会报错，明细会静默落到下面的兜底（¥0 + 空列表）——
    // 实测时就出现过「点开是 0」。现在漏一个分支直接编译失败。
    return when (stat) {
        HomeSummaryStat.MONTH_EXPENSE ->
            BreakdownSpec("本月支出", ruleLines, state.monthExpenseBreakdown, "合计", state.monthExpense)

        HomeSummaryStat.TODAY_EXPENSE ->
            BreakdownSpec("今日支出", ruleLines, state.todayExpenseBreakdown, "合计", state.todayExpense)

        HomeSummaryStat.MONTH_BALANCE -> BreakdownSpec(
            "本月结余",
            ruleLines,
            listOf(
                AmountBreakdownItem("本月收入", state.monthIncome),
                AmountBreakdownItem("本月支出", -state.monthExpense)
            ),
            "本月结余",
            state.monthBalance
        )

        HomeSummaryStat.MONTH_INCOME ->
            BreakdownSpec("本月收入", ruleLines, state.monthIncomeBreakdown, "合计", state.monthIncome)

        HomeSummaryStat.CREDIT_DUE -> BreakdownSpec(
            "待还合计（全部欠款）",
            ruleLines,
            state.creditDueBreakdown,
            "合计",
            state.creditDue
        )
    }
}

/** 账户总余额的明细（汇总卡顶部那一块，不属于任何一条统计项） */
internal fun balanceSpec(state: HomeUiState): BreakdownSpec = BreakdownSpec(
    "账户总余额",
    listOf(
        "全部**已激活**资产 / 储蓄子账户的余额之和",
        "信用账户（待还）不计入总余额，单独在「待还合计」里看",
        "未激活的账户不计入"
    ),
    state.balanceBreakdown,
    "合计",
    state.totalBalance
)

@Composable
internal fun SummaryItem(
    label: String,
    amount: Long,
    color: androidx.compose.ui.graphics.Color,
    showAmounts: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(modifier = modifier.clickable(onClick = onClick)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
        )
        Text(
            text = maskedAmount(amount, showAmounts),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

/**
 * 金额隐藏时以星号掩码显示，避免开屏泄露。
 *
 * 负数（本月结余为负）必须把负号放到 `¥` **前面**：`¥${formatAmount(-1200)}` 会渲染成
 * 「¥-1200」，读起来像「￥ 减 1200」，与账单行的 `-¥12` 口径也不一致。
 */
internal fun maskedAmount(amount: Long, showAmounts: Boolean): String = when {
    !showAmounts -> "¥****"
    amount < 0 -> "-¥${Formatters.formatAmount(-amount)}"
    else -> "¥${Formatters.formatAmount(amount)}"
}

/**
 * 首页明细弹窗的内容（2026-10-17 批次 30）：标题 + **计算规则**（标题旁叹号）+ 明细行 + 合计。
 * 系统项与自定义项都收敛成这一个结构，弹窗只有一套实现。
 */
internal data class BreakdownSpec(
    val title: String,
    /** 这笔金额怎么算的（详情弹窗标题旁的叹号） */
    val ruleLines: List<String>,
    val items: List<AmountBreakdownItem>,
    val footerLabel: String,
    val footerAmount: Long,
    /** 明细为空时的说明（区分「真的没有账单」与「这个口径不按分类拆分」） */
    val emptyHint: String = "暂无明细"
)

/**
 * 组成明细弹窗：逐项展示金额组成 + 底部合计。
 *
 * 2026-09-11 排查修复：金额显隐（[showAmounts]）必须延续到弹窗内——弹窗过去无脑渲染真实金额，
 * 首页掩码形同虚设（点开汇总卡就能看到所有明细数字）。隐藏时行标题仍可见，仅金额换成掩码；
 * 标题行保留与首页同款的 👁 开关（复用同一份状态与 [onToggleAmounts] 回调）。
 */
@Composable
internal fun BreakdownDialog(
    title: String,
    /** 计算规则（标题旁的叹号，2026-10-17 批次 30）：做到「这笔数怎么来的」可查 */
    ruleLines: List<String>,
    items: List<AmountBreakdownItem>,
    footerLabel: String,
    footerAmount: Long,
    emptyHint: String = "暂无明细",
    showAmounts: Boolean,
    onToggleAmounts: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, modifier = Modifier.weight(1f))
                // 2026-10-17 批次 30：标题后加叹号，写明这笔金额的计算规则（系统项 / 自定义项都有）
                if (ruleLines.isNotEmpty()) {
                    InfoHint(
                        lines = ruleLines,
                        contentDescription = "计算规则",
                        dialogDepth = 1
                    )
                }
                IconButton(onClick = onToggleAmounts) {
                    Icon(
                        imageVector = if (showAmounts) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showAmounts) "隐藏金额" else "显示金额"
                    )
                }
            }
        },
        text = {
            Column {
                if (items.isEmpty()) {
                    Text(emptyHint, style = MaterialTheme.typography.bodyMedium)
                } else {
                    items.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = maskedSignedAmount(item.amount, showAmounts),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (item.amount < 0) appExpenseColor() else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(footerLabel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(
                        text = maskedSignedAmount(footerAmount, showAmounts),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = { AppCapsuleButton(text = "关闭", onClick = onDismiss) }
    )
}

internal fun signedAmount(amount: Long): String =
    if (amount < 0) "-¥${Formatters.formatAmount(-amount)}" else "¥${Formatters.formatAmount(amount)}"

/** 明细弹窗金额：隐藏时与首页汇总卡同一掩码，不泄露任何真实数字（含正负号） */
internal fun maskedSignedAmount(amount: Long, showAmounts: Boolean): String =
    if (showAmounts) signedAmount(amount) else "¥****"
