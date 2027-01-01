package com.example.accountbook.ui.statistics


import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.StatisticsFilter
import com.example.accountbook.domain.model.matches
import com.example.accountbook.domain.model.Tag
import com.example.accountbook.domain.usecase.SummaryCalculator
import com.example.accountbook.ui.components.AccountChip
import com.example.accountbook.ui.components.AccountIcon
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.CategoryChip
import com.example.accountbook.ui.components.CategoryIcon
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.ContentChip
import com.example.accountbook.ui.components.DayRolloverEffect
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.RecordDetailDialog
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.sectionBorder
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.parseHexColor
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import com.example.accountbook.domain.usecase.AccountDonutSlice
import com.example.accountbook.domain.usecase.BudgetOverCapRow
import com.example.accountbook.domain.usecase.CategorySlice
import com.example.accountbook.domain.usecase.StatisticsState
import com.example.accountbook.ui.components.PlainSectionCard

/* 统计页的「汇总卡」：顶部汇总 / 洞察 / 预算超支行 / 汇总列与口径小工具。 */

/* 统计页的「卡」：汇总 / 洞察 / 各占比 / 趋势 / 预算 / TOP5 / 周期对比。 */


/**
 * 顶部汇总卡（2026-10-17 批次 32 从 StatisticsScreen 抽出：原先是那个 900 多行函数里最大的一块）。
 *
 * 卡体与抽取前**逐字一致**（金额口径一行没动）；卡内点击只产生「要看某项金额的明细」这一个请求，
 * 真正的弹窗状态由页面持有，这里用局部状态 + LaunchedEffect 桥接（把赋值当事件发出去），
 * 避免在搬运过程中顺手改掉赋值语义。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SummaryCard(state: StatisticsState, onIndicatorDetail: (IndicatorDetail) -> Unit) {
    var indicatorDetail by remember { mutableStateOf<IndicatorDetail?>(null) }
    LaunchedEffect(indicatorDetail) {
        indicatorDetail?.let { pending ->
            onIndicatorDetail(pending)
            indicatorDetail = null
        }
    }
        // 汇总（v5.1.0 起收支双口径）
        // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
        PlainSectionCard {
            // R2 指标分层（2026-10-17）：核心三个指标（总收入 / 总支出 / 结余或超支）用大字号，
            // 日均、笔数、环比降为一行小字次要信息。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // A1（2026-10-17 批次 30）：三列**等比**（weight），数值强制单行 + 字号自适应，
                // 否则任一数值过长都会把「本月结余」挤成两行
                SummaryColumn(
                    "总收入",
                    state.totalIncome,
                    appIncomeColor(),
                    emphasized = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        indicatorDetail = IndicatorDetail(
                            title = "总收入",
                            ruleLines = listOf(
                                "本月 1 日 00:00 至现在的**全部收入账单**金额合计",
                                "不含转账（转账只调余额、不计收支）"
                            ),
                            items = state.incomeSlices.map { it.category.name to it.amount },
                            footerLabel = "合计",
                            footerAmount = state.totalIncome
                        )
                    }
                )
                SummaryColumn(
                    "总支出",
                    state.totalExpense,
                    appExpenseColor(),
                    emphasized = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        indicatorDetail = IndicatorDetail(
                            title = "总支出",
                            ruleLines = listOf(
                                "本月 1 日 00:00 至现在的**全部支出账单**金额合计",
                                "不含收入与转账；含信用账户支出（记支出即累加待还）"
                            ),
                            items = state.slices.map { it.category.name to it.amount },
                            footerLabel = "合计",
                            footerAmount = state.totalExpense
                        )
                    }
                )
                // 2026-09-11 排查修复：结余为负时不再只靠红色表达，改为「本月超支 -¥X」
                // （颜色作为唯一语义载体对色觉障碍/强光环境不友好）。
                // 负号写在 `¥` 前面，与账单行的 `-¥12` 口径一致：不要把金额取正后再拼 `¥`，
                // 那样只剩「超支」两个字承担语义，与列表里的负数读法对不上。
                val monthBalance = state.totalIncome - state.totalExpense
                val overspent = state.totalIncome < state.totalExpense
                if (overspent) {
                    SummaryValueColumn(
                        label = "本月超支",
                        // 负值交给紧凑格式输出（-¥X），与账单行 `-¥12` 口径一致
                        value = Formatters.formatCompactAmount(monthBalance),
                        color = appExpenseColor(),
                        emphasized = true,
                        modifier = Modifier.weight(1f),
                        onClick = { indicatorDetail = balanceDetail(state) }
                    )
                } else {
                    SummaryColumn(
                        "本月结余",
                        monthBalance,
                        appIncomeColor(),
                        emphasized = true,
                        modifier = Modifier.weight(1f),
                        onClick = { indicatorDetail = balanceDetail(state) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            // 次要信息（R2 精简排布）：日均 / 笔数 / 环比统一降级为小字一行
            // A1：次要行改用 FlowRow —— 每项保持自然宽度（**不截断**），放不下就整行折到第二行，
            // 而不是让「较上月 ↑276.8%」这类长值被省略号吃掉
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 批次 31 补口：日均也是首区金额，同样点开明细（只解释派生算式，不按分类拆分）
                SummaryValueColumn(
                    label = "日均支出",
                    value = Formatters.formatCompactAmount(state.avgDailyExpense),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = {
                        indicatorDetail = avgDailyDetail(
                            label = "支出",
                            average = state.avgDailyExpense,
                            total = state.totalExpense,
                            days = state.month.lengthOfMonth()
                        )
                    }
                )
                SummaryValueColumn(
                    label = "日均收入",
                    value = Formatters.formatCompactAmount(state.avgDailyIncome),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = {
                        indicatorDetail = avgDailyDetail(
                            label = "收入",
                            average = state.avgDailyIncome,
                            total = state.totalIncome,
                            days = state.month.lengthOfMonth()
                        )
                    }
                )
                SummaryValueColumn("支出笔数", state.recordCount.toString(), MaterialTheme.colorScheme.onSurfaceVariant)
                SummaryValueColumn("收入笔数", state.incomeRecordCount.toString(), MaterialTheme.colorScheme.onSurfaceVariant)
                SummaryValueColumn(
                    label = "较上月",
                    value = momChangeText(state.momChangeRatio, "上月无"),
                    color = momChangeColor(state.momChangeRatio, risingIsBad = true)
                )
            }
            // 预算合计进度（R2）：各消费预算目标按**自己的周期**各自统计后合计
            val budgetsWithLimit = state.budgetRows.filter { it.limit != null && (it.limit ?: 0L) > 0L }
            if (budgetsWithLimit.isNotEmpty()) {
                val totalLimit = budgetsWithLimit.sumOf { it.limit ?: 0L }
                val totalSpent = budgetsWithLimit.sumOf { it.spent }
                Spacer(modifier = Modifier.height(10.dp))
                BudgetProgressLine(
                    // D（2026-10-17 批次 30）：名称与「目标」里的类型名一致（GoalKind.SPEND_CAP = 消费预算）
                    label = "消费预算合计",
                    hintLines = listOf(
                        "来自「目标」里的**消费预算**（不是分类预算，也不是储蓄目标）",
                        "每个消费预算按自己的周期（日 / 周 / 月 / 年 / 自定义）各自统计后合计",
                        "已用口径与首页「本月支出」一致（只含支出，不含转账与收入）"
                    ),
                    spent = totalSpent,
                    limit = totalLimit,
                    fraction = if (totalLimit > 0L) (totalSpent.toFloat() / totalLimit).coerceIn(0f, 1f) else 0f,
                    over = totalSpent > totalLimit
                )
            }
        }
}

/**
 * 本月洞察卡（2026-10-17 批次 32 从 StatisticsScreen 抽出）：零状态依赖，纯展示。
 */
@Composable
internal fun InsightsCard(state: StatisticsState) {
    PlainSectionCard {
        Text("本月洞察", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(8.dp))
        if (state.insights.isEmpty()) {
            Text(
                text = "本月暂无支出数据",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            state.insights.forEach { insight ->
                Text(
                    text = if (insight.risk) "⚠ " + insight.text else "· " + insight.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (insight.risk) appExpenseColor() else MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

/**
 * 标签支出占比卡（2026-10-17 批次 32 从页内抽出，并**解除对账户占比的依赖**）。
 *
 * 标签可重叠（一笔账单可打多个标签），所以这里只做图例式占比、不画环形图——环图各扇区互斥，
 * 会与「可重叠」的口径冲突。抽出的另一个收益：页内那个 970 行的组合函数少了一层嵌套。
 */
@Composable
internal fun TagShareCard(state: StatisticsState, onTagClick: (tagId: Long, title: String) -> Unit) {
    Spacer(modifier = Modifier.height(24.dp))
    PlainSectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "标签支出占比",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.width(4.dp))
            InfoHint(
                lines = listOf(
                    "一笔账单可以打多个标签，所以各项金额之和可能大于本月总支出（不是重复计算，是标签重叠）",
                    "占比分母是本月总支出，与分类占比同一分母，便于横向比较",
                    "点条目看该标签下的支出账单"
                ),
                contentDescription = "标签支出占比口径"
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        state.tagSlices.forEach { slice ->
            // B1：与分类图例同一套两行式（名称独占一行、金额与占比另起一行右对齐）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTagClick(slice.tag.id, slice.tag.name + " 的支出账单") }
                    .padding(vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 标签没有图标，图例只用一个色点（颜色来自标签自身的 colorHex）
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(parseHexColor(slice.tag.colorHex), CircleShape)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = slice.tag.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = Formatters.formatCompactAmount(slice.amount) +
                        " · " + String.format(Locale.CHINA, "%.1f%%", slice.ratio * 100),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth().padding(start = 18.dp)
                )
            }
        }
        if (state.filteredMonthRecords.any { state.recordTags[it.id].orEmpty().isEmpty() }) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "未打标签的支出不计入本卡（占比之和通常小于 100%）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}


/** 粒度切换 chip（R2）：复用公共 ContentChip，选中态由调用方给 */
@Composable
internal fun TrendGranularityChip(text: String, selected: Boolean, onClick: () -> Unit) {
    ContentChip(
        selected = selected,
        onClick = onClick,
        accentColor = MaterialTheme.colorScheme.primary,
        text = text,
        textStyle = MaterialTheme.typography.bodySmall,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    )
}


/** 超支日期明细每批显示的天数（与账单页「每批 20 条」同款显式加载，2026-09-18 用户要求每批 5 条） */
internal const val OVER_CAP_DETAIL_PAGE_SIZE = 5


/**
 * 预算的统计范围文案（R2 二期，**纯函数**）：空范围（既不限分类也不限账户）返回 null，界面不占位。
 */
internal fun budgetScopeText(
    goal: Goal,
    accounts: List<Account>,
    categories: List<Category>
): String? {
    val categoryNames = goal.categoryIds.mapNotNull { id -> categories.firstOrNull { it.id == id }?.name }
    val accountNames = goal.accountIds.mapNotNull { id -> accounts.firstOrNull { it.id == id }?.name }
    if (categoryNames.isEmpty() && accountNames.isEmpty()) return null
    return buildList {
        if (categoryNames.isNotEmpty()) add("分类：" + categoryNames.joinToString(" / "))
        if (accountNames.isNotEmpty()) add("账户：" + accountNames.joinToString(" / "))
    }.joinToString(" · ")
}


/**
 * 「消费上限」分区的一行：摘要 + 点击展开超支日期明细（2026-09-16 需求 4）。
 *
 * 明细**每批 5 天**，页尾显示「已显示 X / Y 天」+「点击加载更多」（与账单页 LoadMoreFooter 同款交互，
 * 2026-09-18 用户要求）：一次不列完，也不静默截断。
 */
@Composable
internal fun BudgetOverCapRowView(
    row: BudgetOverCapRow,
    /** 统计范围文案（分类 / 账户）；null = 不限，不显示这一行 */
    scopeText: String? = null
) {
    var expanded by remember(row.goal.id) { mutableStateOf(false) }
    var visibleCount by remember(row.goal.id) { mutableStateOf(OVER_CAP_DETAIL_PAGE_SIZE) }
    val over = row.days.isNotEmpty()
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.goal.title.ifBlank { "未命名目标" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "日均上限 ¥" + Formatters.formatAmount(row.cap) +
                        if (over) " · 最长连续 " + row.longestStreak + " 天" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                scopeText?.let { scope ->
                    Text(
                        text = scope,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            // 批次 18 R4-2：展开 / 收起只挂在右侧「超出 N 天 + 箭头」这一组上，
            // 左侧「日均上限 ¥X · 最长连续 N 天」不再可点（字号 / 颜色 / 图标 / 间距全未改）。
            Row(
                modifier = Modifier.clickable(enabled = over, role = Role.Button) {
                    expanded = !expanded
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (over) "超出 " + row.days.size + " 天" else "本月未超出",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (over) appExpenseColor() else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (over) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "收起超支明细" else "展开超支明细",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (expanded) {
            val sorted = row.days.sortedDescending()
            sorted.take(visibleCount).forEach { date ->
                val amount = row.amounts[date] ?: 0L
                Text(
                    text = Formatters.formatDate(date) + " 支出 ¥" + Formatters.formatAmount(amount) +
                        "（超 ¥" + Formatters.formatAmount(amount - row.cap) + "）",
                    style = MaterialTheme.typography.bodySmall,
                    color = appExpenseColor()
                )
            }
            if (visibleCount < sorted.size) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // 批次 18 R4-2：命中区只覆盖「已显示 X / Y 天」+「点击加载更多」文字本身
                    // （原来整行宽都可点）；Box 仍 fillMaxWidth 居中，视觉一行未改。
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { visibleCount += OVER_CAP_DETAIL_PAGE_SIZE }
                    ) {
                        Text(
                            text = "已显示 " + visibleCount + " / " + sorted.size + " 天",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "点击加载更多",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else {
                Text(
                    text = "已显示 " + sorted.size + " 天 · 没有更多了",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}


@Composable
internal fun SummaryColumn(
    label: String,
    amount: Long,
    color: androidx.compose.ui.graphics.Color,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    // A2：整数位 ≥ 8 位时才缩写成「万 / 亿」，平时与 formatAmount 逐字一致
    SummaryValueColumn(label, Formatters.formatCompactAmount(amount), color, emphasized, modifier, onClick)
}


/**
 * 指标数值的字号自适应（A1，2026-10-17 批次 30）：位数越多降一档，配合 maxLines = 1 +
 * softWrap = false 保证**永不换行**。超过阈值时 [Formatters.formatCompactAmount] 已缩写成万/亿，
 * 因此这里只需要两三档。
 */
@Composable
internal fun indicatorValueStyle(text: String, emphasized: Boolean) = when {
    emphasized -> when {
        text.length <= 10 -> MaterialTheme.typography.headlineSmall
        text.length <= 13 -> MaterialTheme.typography.titleLarge
        else -> MaterialTheme.typography.titleMedium
    }
    text.length <= 10 -> MaterialTheme.typography.titleSmall
    text.length <= 14 -> MaterialTheme.typography.bodyMedium
    else -> MaterialTheme.typography.bodySmall
}


/**
 * 汇总卡的一个数值列。[emphasized] = true 用于**核心指标**（R2 指标分层）：
 * 标签与数值同时放大加粗，次要信息保持小字。
 */
@Composable
internal fun SummaryValueColumn(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    /** 点数值打开明细弹窗（2026-10-17 批次 31）；null = 不可点 */
    onClick: (() -> Unit)? = null
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = if (onClick == null) modifier else modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = if (emphasized) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            style = indicatorValueStyle(value, emphasized),
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.SemiBold,
            color = color,
            // A1：**强制单行**——宁可缩字号，也不允许数值折行
            maxLines = 1,
            softWrap = false
        )
    }
}


/** 结余 / 超支的明细：收入 − 支出 */
internal fun balanceDetail(state: StatisticsState): IndicatorDetail {
    val balance = state.totalIncome - state.totalExpense
    return IndicatorDetail(
    title = if (balance < 0L) "本月超支" else "本月结余",
    ruleLines = listOf(
        "本月**收入合计 − 支出合计**",
        "为负时这里显示「本月超支」并标红；不含转账"
    ),
    items = listOf(
        "本月收入" to state.totalIncome,
        "本月支出" to -state.totalExpense
    ),
    footerLabel = "本月结余",
    footerAmount = balance
    )
}


/**
 * 日均的明细（2026-10-17 批次 31）：**派生均值**，只解释算式、不按分类拆分。
 *
 * 口径与 [StatisticsState.avgDailyExpense] 完全一致：当月总额 ÷ **当月自然天数**（整月天数，
 * 不是「已过天数」）；口径本身没有分类维度，硬拆会得到「各自的日均之和 ≠ 日均」的伪明细。
 */
internal fun avgDailyDetail(label: String, average: Long, total: Long, days: Int): IndicatorDetail =
    IndicatorDetail(
        title = "日均" + label,
        ruleLines = listOf(
            "本月" + label + "合计 " + Formatters.formatCompactAmount(total) +
                " ÷ 本月**自然天数 " + days + " 天**（整月天数，不是已过天数）",
            "日均是**派生均值**，没有分类维度，所以这里不做拆分；口径同「总" + label + "」"
        ),
        items = emptyList(),
        footerLabel = "日均" + label,
        footerAmount = average
    )


/** 环比文案（+ 表示上升）；null（上月无数据）显示 [emptyText] */
internal fun momChangeText(ratio: Float?, emptyText: String): String = ratio?.let {
    if (it > 0f) {
        String.format(Locale.CHINA, "↑%.1f%%", it * 100)
    } else {
        String.format(Locale.CHINA, "↓%.1f%%", -it * 100)
    }
} ?: emptyText


/**
 * 环比数值色：支出上升 = 警示、下降 = 正常；[risingIsBad] 控制方向语义（支出用 true、收入用 false）。
 */
@Composable
internal fun momChangeColor(ratio: Float?, risingIsBad: Boolean): Color = when {
    ratio == null -> MaterialTheme.colorScheme.onSurfaceVariant
    (ratio > 0f) == risingIsBad -> appExpenseColor()
    else -> appIncomeColor()
}


/**
 * 预算进度一行（R2）：「标签 + 已用 / 额度」+ 进度条；超限时数值与进度用警示色。
 *
 * 口径说明收进标题右侧叹号（长文案不收进叹号的四类例外与本行无关）。
 */
@Composable
internal fun BudgetProgressLine(
    label: String,
    spent: Long,
    limit: Long,
    fraction: Float,
    over: Boolean,
    hintLines: List<String> = emptyList()
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (hintLines.isNotEmpty()) {
                InfoHint(lines = hintLines, contentDescription = label + "口径")
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = "¥" + Formatters.formatAmount(spent) + " / ¥" + Formatters.formatAmount(limit) +
                    if (over) " · 已超支" else "",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = if (over) appExpenseColor() else MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth(),
            color = if (over) appExpenseColor() else MaterialTheme.colorScheme.primary
        )
    }
}


/** 收支趋势图例：红=支出（柱下半段）、绿=收入（柱上半段） */
@Composable
internal fun TrendLegendRow() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LegendDot(color = appExpenseColor(), label = "支出")
        Spacer(modifier = Modifier.width(16.dp))
        LegendDot(color = appIncomeColor(), label = "收入")
    }
}

/**
 * 统计页分区卡（2026-10-22 从 `StatisticsScreen` 原样抽出：卡体逐字未改，只把外层的赋值改成回调）。
 */
