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

/* 统计页的「零件」：图例、对比行、粒度 chip 等小件。 */


/**
 * 分类占比的「其他 N 项」（R2）：默认一行汇总，**点击展开**列出剩余分类（每行可继续下钻）。
 * 汇总行的金额与占比口径与展开后的明细一致（都是这些项之和）。
 */
@Composable
internal fun OtherLegendSection(
    rest: List<CategorySlice>,
    iconMode: IconDisplayMode,
    onClick: (CategorySlice) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    if (rest.isEmpty()) return
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp)
        ) {
            Text(
                text = "仅显示占比前 $MAX_LEGEND_ROWS · 其他 ${rest.size} 项合计",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "¥" + Formatters.formatAmount(rest.sumOf { it.amount }) + "（" +
                    String.format(Locale.CHINA, "%.1f%%", rest.fold(0f) { acc, s -> acc + s.ratio } * 100) + "）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "收起其他分类" else "展开其他分类",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        if (expanded) {
            rest.forEach { slice ->
                Box(modifier = Modifier.padding(start = 12.dp)) {
                    LegendRow(slice, iconMode) { onClick(slice) }
                }
            }
        }
    }
}


/** 周期对比表头（R2 二期）：项目 / 本月 / 上月 */
@Composable
internal fun ComparisonHeaderRow() {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = "项目",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.2f)
        )
        Text(
            text = "本月",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "上月",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}


/**
 * 周期对比的一行（R2 二期）：本月值用语义色，上月值统一弱化——
 * 并排的目的是「一眼看出这月比上月多花了多少」，而不是让两个数字抢注意力。
 */
@Composable
internal fun ComparisonRow(
    label: String,
    current: Long,
    previous: Long,
    color: Color,
    /** 笔数行：显示「N 笔」而不是金额 */
    isCount: Boolean = false
) {
    val render: (Long) -> String = { value ->
        if (isCount) value.toString() + " 笔" else "¥" + Formatters.formatAmount(value)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.2f))
        Text(
            text = render(current),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = render(previous),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}


/** 集合里增删一个 id（筛选多选的纯逻辑） */
internal fun toggleId(ids: Set<Long>, id: Long): Set<Long> = if (id in ids) ids - id else ids + id


@Composable
internal fun LegendDot(color: androidx.compose.ui.graphics.Color, label: String) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .background(color, CircleShape)
    )
    Spacer(modifier = Modifier.width(6.dp))
    Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}


/**
 * 账户图例一行（C1，2026-10-17 批次 30）：**账户图标 + 名称** + （第二行）金额 · 占比。
 * 与分类 / 标签图例同一套两行式；不再有「展开子账户」——环图与图例都按子账户直列。
 */
@Composable
internal fun AccountLegendRow(
    slice: AccountDonutSlice,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AccountIcon(account = slice.account, boxSize = 24.dp, iconSize = 14.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = slice.label,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        // 金额与占比放第二行（R2）：账户图例列很窄，与「名称 + 箭头」挤一行会把名称压成省略号
        Text(
            text = Formatters.formatCompactAmount(slice.amount) + " · " +
                String.format(Locale.CHINA, "%.1f%%", slice.ratio * 100),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth().padding(start = 32.dp)
        )
    }
}


@Composable
internal fun LegendRow(
    slice: CategorySlice,
    mode: IconDisplayMode,
    /** 点条目下钻：打开该分类的账单（R2） */
    onClick: () -> Unit
) {
    // B1（2026-10-17 批次 30）：图例改**两行式** —— 第一行图标 + 名称（独占整行宽度），
    // 第二行右对齐「¥金额 · 占比」。此前金额与名称挤一行，金额一长名称就被压成省略号。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
        // 批次 18 R4-1 / D5：只有「只文字」隐藏分类图标；「只图标」**不**隐藏下面的分类名
        // （图例的价值是「名称 ↔ 标识」对应）。账户占比 / 趋势图色点不受本判定控制。
        if (showsCategoryLegendIcon(mode)) {
            CategoryIcon(category = slice.category, boxSize = 24.dp, iconSize = 14.dp)
            Spacer(modifier = Modifier.width(8.dp))
        }
            Text(
                text = slice.category.name,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        // B2：金额用紧凑格式 + 单行不折行，右对齐独占一行
        Text(
            text = Formatters.formatCompactAmount(slice.amount) + " · " +
                String.format(Locale.CHINA, "%.1f%%", slice.ratio * 100),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth().padding(start = 32.dp)
        )
    }
}


/**
 * 图例最多展示的条目数（2026-09-11 需求：只显示占比前五，见 `docs/archive/20260911-需求分析.md` 第 2 节）。
 *
 * 为什么是 5 而不是 6：环形图右侧的图例列宽度有限（约 140dp），6 行时文字会把内容挤出容器；
 * 收敛到前五后，超出的条目由 [OtherLegendRow] 汇总成一行小字，宽度与百分比口径同时保住。
 */
internal const val MAX_LEGEND_ROWS = 5


/**
 * 「仅显示占比前五 · 其他 N 项合计 ¥X（Y%）」脚注行
 * （2026-09-11 需求 + 2026-09-11 审计修复，见 `docs/archive/20260911-需求分析.md` 第 2 节）。
 *
 * 为什么必须保留这行：环形图是按**全部分片**绘制的（不会跟着图例一起截断），图例只取前五时，
 * 被截掉的那几项如果不合计出来，图例百分比之和就会小于 100%，与环形图口径对不上
 * （差额被静默隐藏）——这是 2026-09-11 审计的结论，属于不能回退的修复。
 * 因此截断的同时用这行小字说明「只显示前五」，并把其余项的金额与占比合计出来。
 */
@Composable
internal fun OtherLegendRow(labels: List<String>, amounts: List<Long>, ratios: List<Float>) {
    if (labels.isEmpty()) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        Text(
            text = "仅显示占比前 $MAX_LEGEND_ROWS · 其他 ${labels.size} 项合计",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "¥${Formatters.formatAmount(amounts.sum())}（" +
                String.format(Locale.CHINA, "%.1f%%", ratios.sum() * 100) + "）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

