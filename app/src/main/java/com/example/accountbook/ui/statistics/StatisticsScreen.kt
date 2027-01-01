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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StatisticsScreen(
    container: AppContainer
) {
    val viewModel: StatisticsViewModel = viewModel(factory = StatisticsViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 大额 TOP5 行点击跳详情用：分类 id → 分类（名称与图标）
    val categoryById = remember(state.categories) { state.categories.associateBy { it.id } }
    // E（2026-10-17 批次 30）：统计页**只读** —— 点账单弹出与账单页一致的详情弹窗，
    // 不跳编辑页、不提供任何操作按钮（用户明确要求统计页只允许查看）
    var detailRecord by remember { mutableStateOf<Record?>(null) }
    /** 首区金额的明细弹窗（2026-10-17 批次 31，参考首页汇总卡的做法） */
    var indicatorDetail by remember { mutableStateOf<IndicatorDetail?>(null) }
    // 趋势图粒度（R2）：日 / 周切换与「点柱看该时段账单」的弹窗目标
    var trendGranularity by remember { mutableStateOf(TrendGranularity.DAY) }
    var trendDetail by remember { mutableStateOf<TrendDetail?>(null) }
    // 全局筛选弹窗（R2）
    var showFilterDialog by remember { mutableStateOf(false) }
    // 账单明细下钻（R2）：某分类 / 某账户 / 本期全部
    var drilldown by remember { mutableStateOf<DrilldownTarget?>(null) }

    // 2026-09-11 排查修复：页面常驻前台跨过零点时不重建，展示月份会停在旧日期。
    // 进入/恢复可见时立即校正一次（覆盖「早上从后台切回来」），之后每 30s 一次；
    // syncToday 内部是纯日期比较，日期没变时不做任何重算（见 DayRolloverEffect）。
    DayRolloverEffect { viewModel.syncToday() }

    // 页面内容 + 悬浮「返回顶部」按钮共用一个 Box（按钮固定在右下角，见本块末尾）
    val scrollState = rememberScrollState()
    val showScrollToTop by rememberScrollToTopVisible(scrollState)
    val scrollScope = rememberCoroutineScope()
    Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("统计") })

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
        ) {
            // 月份切换
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { viewModel.moveMonth(-1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上个月")
                }
                Text(
                    text = Formatters.formatMonth(state.month),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { viewModel.moveMonth(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下个月")
                }
            }

            // 全局筛选入口（R2）：账户 / 分类 / 金额区间；有筛选时所有图表联动刷新
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppCapsuleButton(
                    text = if (state.filter.activeCount > 0) {
                        "筛选 · " + state.filter.activeCount
                    } else {
                        "筛选"
                    },
                    onClick = { showFilterDialog = true },
                    style = AppButtonStyle.OUTLINED
                )
                Spacer(modifier = Modifier.width(8.dp))
                AppCapsuleButton(
                    text = "本期明细 · " + state.filteredMonthRecords.size + " 笔",
                    onClick = { drilldown = DrilldownTarget.All },
                    style = AppButtonStyle.OUTLINED
                )
                if (!state.filter.isEmpty) {
                    Spacer(modifier = Modifier.width(4.dp))
                    // 图标化（2026-10-17 批次 29）：清除筛选是行内动作，✕ + 中文 desc 更紧凑
                    IconButton(onClick = { viewModel.setFilter(StatisticsFilter()) }) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "清除筛选",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 顶部汇总卡（批次 32 抽成 SummaryCard，卡体逐字未改）
            SummaryCard(state) { indicatorDetail = it }

            // 标签支出占比（R2 二期）：与账户占比**互不依赖**（2026-10-17 批次 32 修：
            // 原先把这张卡嵌在「账户占比非空」里，本月只有收入、或支出全部未关联账户时整块消失）。
            if (state.tagSlices.isNotEmpty()) {
                TagShareCard(state = state) { tagId, title ->
                    drilldown = DrilldownTarget.ByTag(tagId = tagId, title = title)
                }
            }

            AccountDonutCard(state) { drilldown = it }

            // 批次 23 追加：分区卡之间统一 24dp（与设置页一致；只改卡与卡之间，卡内间距不动）
            Spacer(modifier = Modifier.height(24.dp))

            CategoryShareCard(state) { drilldown = it }

            IncomeCategoryCard(state) { drilldown = it }

            // 批次 23 追加：分区卡之间统一 24dp（与设置页一致）
            Spacer(modifier = Modifier.height(24.dp))

            TrendCard(
                state = state,
                trendGranularity = trendGranularity,
                onGranularityChange = { trendGranularity = it },
                onOpenTrend = { trendDetail = it }
            )

            BudgetCapCard(state)

            // 批次 23 追加：分区卡之间统一 24dp（与设置页一致）—— **无条件**：没有消费上限目标时
            // 它是「趋势卡 → 洞察卡」的间距；有目标时它是「上限卡 → 洞察卡」的间距（与修复前逐像素一致）。
            Spacer(modifier = Modifier.height(24.dp))

            TopExpenseCard(state, categoryById) { detailRecord = it }

            InsightsCard(state)

            PeriodComparisonCard(state)

            // 末尾留白 ≥ 悬浮按钮带（16–56dp）+ 间距
            Spacer(modifier = Modifier.height(88.dp))
        }
    }

    // 返回顶部：本页没有悬浮按钮，直接贴右下角
    ScrollToTopButton(
        visible = showScrollToTop,
        onClick = { scrollScope.launch { scrollState.animateScrollTo(0) } },
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(16.dp)
    )

    drilldown?.let { target ->
        val records = when (target) {
            is DrilldownTarget.All -> state.filteredMonthRecords
            is DrilldownTarget.ByCategory -> state.filteredMonthRecords.filter { it.categoryId == target.categoryId }
            // 标签卡是**支出**口径，下钻同样只看支出（与卡片口径一致）
            is DrilldownTarget.ByTag -> state.filteredMonthRecords.filter {
                it.type == RecordType.EXPENSE && state.recordTags[it.id].orEmpty().contains(target.tagId)
            }
            // 账户占比卡是**支出**口径，下钻也只看支出（与卡片口径一致）
            is DrilldownTarget.ByAccounts -> state.filteredMonthRecords.filter {
                it.type == RecordType.EXPENSE && it.accountId != null && it.accountId in target.accountIds
            }
        }
        StatisticsRecordsDialog(
            title = target.title,
            records = records,
            categoryById = categoryById,
            // 只读详情：先关掉明细列表，再打开详情弹窗（不回退、不跳页）
            onOpenRecord = { record ->
                // 2026-10-17 批次 31：**不关掉上一级弹窗**——详情叠在明细之上，
                // 关掉详情就回到刚才那份明细，不用重新点一遍
                detailRecord = record
            },
            onDismiss = { drilldown = null }
        )
    }

    // 首区金额明细（2026-10-17 批次 31）
    indicatorDetail?.let { detail ->
        IndicatorDetailDialog(detail) { indicatorDetail = null }
    }

    // 只读账单详情（E）：与账单页同一个弹窗组件，但不传编辑 / 删除回调 → 一个按钮都不出现
    detailRecord?.let { record ->
        RecordDetailDialog(
            record = record,
            category = categoryById[record.categoryId],
            accountLabel = state.accounts.firstOrNull { it.id == record.accountId }?.name,
            toAccountLabel = state.accounts.firstOrNull { it.id == record.toAccountId }?.name,
            onDismiss = { detailRecord = null }
        )
    }

    if (showFilterDialog) {
        StatisticsFilterDialog(
            initial = state.filter,
            accounts = state.accounts,
            categories = state.categories,
            tags = state.tags,
            iconMode = state.iconDisplayMode,
            onConfirm = {
                viewModel.setFilter(it)
                showFilterDialog = false
            },
            onDismiss = { showFilterDialog = false }
        )
    }

    // 点柱子看该时段账单（R2）：日粒度看当天、周粒度看那一周；列全部条目（滚动区有上限，不静默截断）
    trendDetail?.let { detail ->
        val zone = ZoneId.systemDefault()
        val records = state.allRecords.filter { record ->
            val date = record.recordTime.atZone(zone).toLocalDate()
            !date.isBefore(detail.start) && date.isBefore(detail.endExclusive)
        }.sortedByDescending { it.amount }
        AlertDialog(
            onDismissRequest = { trendDetail = null },
            title = { Text(detail.label) },
            text = {
                if (records.isEmpty()) {
                    Text("这一时段没有账单", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        records.forEach { record ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = (categoryById[record.categoryId]?.name ?: "未分类") +
                                        (record.remark?.takeIf { it.isNotBlank() }?.let { " · " + it } ?: ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = when (record.type) {
                                        RecordType.INCOME -> "+¥"
                                        RecordType.TRANSFER -> "¥"
                                        else -> "-¥"
                                    } + Formatters.formatAmount(record.amount),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = when (record.type) {
                                        RecordType.INCOME -> appIncomeColor()
                                        RecordType.TRANSFER -> MaterialTheme.colorScheme.onSurfaceVariant
                                        else -> appExpenseColor()
                                    }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                AppCapsuleButton(text = "知道了", onClick = { trendDetail = null })
            }
        )
    }
    }
}


/** 明细列表每批条数（R2）：与账单页「每批 20 条」同款显式分页，不静默截断 */
internal const val DETAIL_PAGE_SIZE = 20


/** 账单明细下钻目标（R2） */
internal sealed interface DrilldownTarget {
    val title: String

    /** 本期全部（已应用全局筛选） */
    data object All : DrilldownTarget {
        override val title: String = "本期账单明细"
    }

    /** 某分类的账单 */
    data class ByCategory(val categoryId: Long, override val title: String) : DrilldownTarget

    /** 某个标签的**支出**账单（2026-10-17 批次 29 / R2 二期） */
    data class ByTag(val tagId: Long, override val title: String) : DrilldownTarget

    /** 某账户（含其子账户）的**支出**账单 */
    data class ByAccounts(val accountIds: Set<Long>, override val title: String) : DrilldownTarget
}


/** 趋势图粒度（R2）：按日 / 按周 */
internal enum class TrendGranularity { DAY, WEEK }


/** 「点柱看账单」的弹窗目标（R2）：[start, endExclusive) 覆盖该柱代表的时段 */
internal data class TrendDetail(
    val start: LocalDate,
    val endExclusive: LocalDate,
    val label: String
)


/** 首区金额的明细内容（2026-10-17 批次 31）：标题 + 计算规则 + 按分类/按项拆分 + 合计 */
internal data class IndicatorDetail(
    val title: String,
    val ruleLines: List<String>,
    val items: List<Pair<String, Long>>,
    val footerLabel: String,
    val footerAmount: Long
)
