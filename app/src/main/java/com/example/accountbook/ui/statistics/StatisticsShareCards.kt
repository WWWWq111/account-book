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

/* 统计页的「占比与走势卡」：账户环 / 分类占比 / 收入分类 / 趋势 / 预算上限 / TOP5 / 周期对比 / 标签。 */

@Composable
internal fun AccountDonutCard(state: StatisticsState, onDrilldown: (DrilldownTarget) -> Unit) {
if (state.accountDonut.isNotEmpty()) {

    // 批次 23 追加：分区卡之间统一 24dp（与设置页一致）
    Spacer(modifier = Modifier.height(24.dp))
    // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
    PlainSectionCard {
        // R2：明确口径为「支出占比」（本卡一直只统计支出，标题原先没说清）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("账户支出占比", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.width(4.dp))
            InfoHint(
                lines = listOf(
                    "只统计支出，不含收入与转账",
                    "按**子账户**统计（只列本月有支出的账户），与分类 / 标签占比同一口径",
                    "分母是各账户支出之和（未关联账户的金额单独在下方列出）",
                    "点图例或扇区看该账户的支出账单"
                ),
                contentDescription = "账户支出占比口径"
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DonutChart(
                slices = state.accountDonut.map { DonutSlice(it.amount, it.account.colorHex) },
                modifier = Modifier.size(140.dp),
                // C1：点扇区下钻该**子账户**的支出明细
                onSliceClick = { index ->
                    state.accountDonut.getOrNull(index)?.let { slice ->
                        onDrilldown(DrilldownTarget.ByAccounts(
                            accountIds = setOf(slice.account.id),
                            title = slice.label + " 的支出账单"
                        ))
                    }
                }
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                state.accountDonut.take(MAX_LEGEND_ROWS).forEach { slice ->
                    AccountLegendRow(slice) {
                        onDrilldown(DrilldownTarget.ByAccounts(
                            accountIds = setOf(slice.account.id),
                            title = slice.label + " 的支出账单"
                        ))
                    }
                }
            }
        }
        // 脚注放在图表行**下方**用满卡片宽度（2026-09-11 实现备注）：图例列只剩约 140dp，
        // 一行 13 个字的脚注会被折成 2~4 行并撑高整卡；放到整卡宽后才是「一行小字」。
        // 百分比分母必须与环形图一致（= 各分片金额之和）：账户占比的分片只含**已关联账户**，
        // 用「本月总支出」当分母会在存在未关联金额时系统性低估，脚注与环形图就对不上了。
        val accountSliceTotal = state.accountDonut.sumOf { it.amount }
        val restAccounts = state.accountDonut.drop(MAX_LEGEND_ROWS)
        OtherLegendRow(
            labels = restAccounts.map { it.label },
            amounts = restAccounts.map { it.amount },
            ratios = restAccounts.map { slice ->
                if (accountSliceTotal > 0L) {
                    slice.amount.toFloat() / accountSliceTotal
                } else {
                    0f
                }
            }
        )
        if (state.unassignedAccountAmount > 0L) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "另有 ¥${Formatters.formatAmount(state.unassignedAccountAmount)} 未关联账户，未计入占比",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
}

/**
 * 统计页分区卡（2026-10-22 从 `StatisticsScreen` 原样抽出：卡体逐字未改，只把外层的赋值改成回调）。
 */
@Composable
internal fun CategoryShareCard(state: StatisticsState, onDrilldown: (DrilldownTarget) -> Unit) {
// 分类占比（支出）
// 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
PlainSectionCard {
    Text("支出分类占比", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Spacer(modifier = Modifier.height(12.dp))
    if (state.slices.isEmpty()) {
        Text(
            text = "本月暂无支出数据",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryDonutChart(
                slices = state.slices,
                modifier = Modifier.size(140.dp),
                // R2：点扇区下钻该分类的账单
                onSliceClick = { index ->
                    state.slices.getOrNull(index)?.let { slice ->
                        onDrilldown(DrilldownTarget.ByCategory(
                            categoryId = slice.category.id,
                            title = slice.category.name + " 的账单"
                        ))
                    }
                }
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                state.slices.take(MAX_LEGEND_ROWS).forEach { slice ->
                    LegendRow(slice, state.iconDisplayMode) {
                        onDrilldown(DrilldownTarget.ByCategory(
                            categoryId = slice.category.id,
                            title = slice.category.name + " 的账单"
                        ))
                    }
                }
            }
        }
        // 「其他」可点击展开（R2）；展开后每行同样可下钻
        OtherLegendSection(
            rest = state.slices.drop(MAX_LEGEND_ROWS),
            iconMode = state.iconDisplayMode,
            onClick = { slice ->
                onDrilldown(DrilldownTarget.ByCategory(
                    categoryId = slice.category.id,
                    title = slice.category.name + " 的账单"
                ))
            }
        )
    }
}
}

/**
 * 统计页分区卡（2026-10-22 从 `StatisticsScreen` 原样抽出：卡体逐字未改，只把外层的赋值改成回调）。
 */
@Composable
internal fun IncomeCategoryCard(state: StatisticsState, onDrilldown: (DrilldownTarget) -> Unit) {
if (state.incomeSlices.isNotEmpty()) {
    // 批次 23 追加：分区卡之间统一 24dp（与设置页一致）
    Spacer(modifier = Modifier.height(24.dp))
    // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
    PlainSectionCard {
        Text(
            text = "收入分类占比",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryDonutChart(
                slices = state.incomeSlices,
                modifier = Modifier.size(140.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                state.incomeSlices.take(MAX_LEGEND_ROWS).forEach { slice ->
                    LegendRow(slice, state.iconDisplayMode) {
                        onDrilldown(DrilldownTarget.ByCategory(
                            categoryId = slice.category.id,
                            title = slice.category.name + " 的账单"
                        ))
                    }
                }
            }
        }
        // 脚注移到图表行下方（同上）
        val restIncome = state.incomeSlices.drop(MAX_LEGEND_ROWS)
        OtherLegendRow(
            labels = restIncome.map { it.category.name },
            amounts = restIncome.map { it.amount },
            ratios = restIncome.map { it.ratio }
        )
    }
}
}

/**
 * 统计页分区卡（2026-10-22 从 `StatisticsScreen` 原样抽出：卡体逐字未改，只把外层的赋值改成回调）。
 */
@Composable
internal fun TrendCard(state: StatisticsState, trendGranularity: TrendGranularity, onGranularityChange: (TrendGranularity) -> Unit, onOpenTrend: (TrendDetail) -> Unit) {
PlainSectionCard {
    Text(
        text = "每日收支趋势",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(modifier = Modifier.height(6.dp))
    TrendLegendRow()
    // 日 / 周粒度切换（R2）
    Spacer(modifier = Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TrendGranularityChip("按日", trendGranularity == TrendGranularity.DAY) {
            onGranularityChange(TrendGranularity.DAY)
        }
        TrendGranularityChip("按周", trendGranularity == TrendGranularity.WEEK) {
            onGranularityChange(TrendGranularity.WEEK)
        }
    }
    Spacer(modifier = Modifier.height(12.dp))
    val bars = remember(state.dailyTrend, state.incomeDailyTrend, state.weeklyTrend, trendGranularity) {
        if (trendGranularity == TrendGranularity.WEEK) {
            state.weeklyTrend.map { DailyBar(date = it.date, expense = it.expense, income = it.income) }
        } else {
            val incomeByDate = state.incomeDailyTrend.toMap()
            state.dailyTrend.map { (date, expense) ->
                DailyBar(date = date, expense = expense, income = incomeByDate[date] ?: 0L)
            }
        }
    }
    val reference = if (trendGranularity == TrendGranularity.WEEK) {
        state.avgWeeklyExpense
    } else {
        state.avgDailyExpense
    }
    if (bars.none { it.expense > 0L || it.income > 0L }) {
        // 与分类占比空态文案统一：无数据时不再展示空白图表
        Text(
            text = "本月暂无收支数据",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        DailyStackedBarChart(
            data = bars,
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp),
            expenseColor = appExpenseColor(),
            incomeColor = appIncomeColor(),
            // 参考虚线（R2）：日粒度 = 日均支出，周粒度 = 周均支出
            referenceLine = reference.takeIf { it > 0L },
            onBarClick = { bar ->
                onOpenTrend(if (trendGranularity == TrendGranularity.WEEK) {
                    val lastDay = minOf(bar.date.plusDays(6), state.month.atEndOfMonth())
                    TrendDetail(
                        start = bar.date,
                        endExclusive = bar.date.plusDays(7),
                        label = "第 " + bar.date.dayOfMonth + "–" + lastDay.dayOfMonth + " 天"
                    )
                } else {
                    TrendDetail(
                        start = bar.date,
                        endExclusive = bar.date.plusDays(1),
                        label = Formatters.formatDate(bar.date)
                    )
                })
            }
        )
        if (reference > 0L) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "虚线：" + (if (trendGranularity == TrendGranularity.WEEK) "周均支出" else "日均支出") +
                    " ¥" + Formatters.formatAmount(reference),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        state.maxDay?.let { (date, amount) ->
            Text(
                text = "单日最高支出：${Formatters.formatDate(date)} ¥${Formatters.formatAmount(amount)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
}

/**
 * 统计页分区卡（2026-10-22 从 `StatisticsScreen` 原样抽出：卡体逐字未改，只把外层的赋值改成回调）。
 */
@Composable
internal fun BudgetCapCard(state: StatisticsState) {
if (state.budgetRows.isNotEmpty()) {
    // 批次 23 追加：分区卡之间统一 24dp（与设置页一致；与卡片同属一个 if，卡不在时一起消失）
    Spacer(modifier = Modifier.height(24.dp))
    // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
    PlainSectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                // D：与目标里的「消费预算」同名，避免同一概念两个叫法
        text = "消费预算",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.width(4.dp))
            // 口径说明收进叹号（2026-09-18 用户要求）：一个要点一行，不把卡片撑高
            InfoHint(
                lines = listOf(
                    "按「周期上限 ÷ 周期天数」折算成日均上限比对",
                    "当天支出恰好等于上限不算超出"
                ),
                contentDescription = "消费上限口径"
            )
        }
        state.budgetRows.forEach { row ->
            BudgetOverCapRowView(
                row = row,
                // 范围（R2 二期）：分类预算是新增能力，必须让用户看见这条预算统计的是哪些分类 / 账户
                scopeText = budgetScopeText(row.goal, state.accounts, state.categories)
            )
            // R2：预算进度（已用 / 额度 + 进度条）——只有设了金额的目标才有进度
            row.progress?.let { fraction ->
                BudgetProgressLine(
                    label = "本周期已用",
                    spent = row.spent,
                    limit = row.limit ?: 0L,
                    fraction = fraction,
                    over = row.overLimit
                )
            }
        }
    }
}
}

/**
 * 统计页分区卡（2026-10-22 从 `StatisticsScreen` 原样抽出：卡体逐字未改，只把外层的赋值改成回调）。
 */
@Composable
internal fun TopExpenseCard(state: StatisticsState, categoryById: Map<Long, Category>, onOpenRecord: (Record) -> Unit) {
if (state.topExpenseRecords.isNotEmpty()) {
    PlainSectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "本期大额支出 TOP5",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.width(4.dp))
            InfoHint(
                lines = listOf(
                    "本期金额最高的 5 笔支出（含信用账户支出，不含转账与收入）",
                    "点任意一行可打开该账单详情"
                ),
                contentDescription = "大额支出 TOP5 口径"
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        state.topExpenseRecords.forEach { record ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // E：TOP5 同样只打开只读详情
                    .clickable { onOpenRecord(record) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = (categoryById[record.categoryId]?.name ?: "未分类") +
                        " · " + Formatters.formatDate(record.recordTime),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "-¥" + Formatters.formatAmount(record.amount),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = appExpenseColor()
                )
            }
        }
    }
    Spacer(modifier = Modifier.height(24.dp))
}
}

/**
 * 统计页分区卡（2026-10-22 从 `StatisticsScreen` 原样抽出：卡体逐字未改，只把外层的赋值改成回调）。
 */
@Composable
internal fun PeriodComparisonCard(state: StatisticsState) {
Spacer(modifier = Modifier.height(24.dp))
PlainSectionCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "周期对比（本月 vs 上月）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.width(4.dp))
        InfoHint(
            lines = listOf(
                "两列都按当前筛选统计（改筛选会同时刷新两列）",
                "结余 = 收入 − 支出；日均 = 各月总额 ÷ 该月自然天数"
            ),
            contentDescription = "周期对比口径"
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    ComparisonHeaderRow()
    ComparisonRow("总收入", state.totalIncome, state.lastMonthIncome, appIncomeColor())
    ComparisonRow("总支出", state.totalExpense, state.lastMonthExpense, appExpenseColor())
    val balance = state.totalIncome - state.totalExpense
    val lastBalance = state.lastMonthIncome - state.lastMonthExpense
    ComparisonRow(
        label = "结余",
        current = balance,
        previous = lastBalance,
        color = if (balance < 0L) appExpenseColor() else appIncomeColor()
    )
    ComparisonRow(
        label = "支出笔数",
        current = state.recordCount.toLong(),
        previous = state.lastMonthRecordCount.toLong(),
        color = MaterialTheme.colorScheme.onSurface,
        isCount = true
    )
    val lastMonthAvg = if (state.lastMonthRecordCount > 0) {
        state.lastMonthExpense / state.month.minusMonths(1).lengthOfMonth()
    } else {
        0L
    }
    ComparisonRow(
        label = "日均支出",
        current = state.avgDailyExpense,
        previous = lastMonthAvg,
        color = appExpenseColor()
    )
}
}

