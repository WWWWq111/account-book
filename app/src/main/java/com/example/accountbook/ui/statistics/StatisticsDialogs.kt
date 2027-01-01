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
import com.example.accountbook.ui.components.clearInputTrailingIcon
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import com.example.accountbook.domain.usecase.AccountDonutSlice
import com.example.accountbook.domain.usecase.BudgetOverCapRow
import com.example.accountbook.domain.usecase.CategorySlice
import com.example.accountbook.domain.usecase.StatisticsState

/* 统计页的弹窗：账单明细、全局筛选、指标明细。 */

/**
 * 账单明细弹窗（R2）：下钻与「本期明细」共用。
 *
 * 分页与账单页一致：每批 [DETAIL_PAGE_SIZE] 条，页尾「已显示 X / Y 条」+「点击加载更多」，
 * **不静默截断**；点任意一行打开该账单详情。
 */
@Composable
internal fun StatisticsRecordsDialog(
    title: String,
    records: List<Record>,
    categoryById: Map<Long, Category>,
    /** 点某一行 → 交给页面打开**只读详情**（参数是整条记录，不再只传 id） */
    onOpenRecord: (Record) -> Unit,
    onDismiss: () -> Unit
) {
    var visibleCount by remember(title, records.size) { mutableStateOf(DETAIL_PAGE_SIZE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (records.isEmpty()) {
                Text(
                    text = "这一范围内没有账单",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    records.take(visibleCount).forEach { record ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenRecord(record) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = (categoryById[record.categoryId]?.name ?: "未分类") +
                                        (record.remark?.takeIf { it.isNotBlank() }?.let { " · " + it } ?: ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = Formatters.formatDate(record.recordTime),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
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
                    if (visibleCount < records.size) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { visibleCount += DETAIL_PAGE_SIZE }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "已显示 " + visibleCount + " / " + records.size + " 条",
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
                    } else {
                        Text(
                            text = "已显示 " + records.size + " 条 · 没有更多了",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(text = "知道了", onClick = onDismiss)
        }
    )
}


/**
 * 筛选弹窗里的小节标题 + 口径叹号（2026-10-17 批次 30）。
 * 弹窗本身是**一级**，所以这里的说明弹窗是**二级**：`dialogDepth = 1`。
 */
@Composable
internal fun FilterSectionTitle(
    title: String,
    hintLines: List<String>,
    contentDescription: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.width(4.dp))
        InfoHint(lines = hintLines, contentDescription = contentDescription, dialogDepth = 1)
    }
}


/**
 * 全局筛选弹窗（R2 + 2026-10-17 批次 30）：账户 / 分类 / 标签多选 + 单笔金额区间。
 *
 * - 多选同一维度内是 OR，维度之间是 AND（过滤在 ViewModel 的 matches 里统一实现）。
 * - 每个维度都有「全选」前置 chip：与「不选」等价（= 不限），默认即全选。
 * - 金额输入复用 Formatters.sanitizeAmountInput，校验失败就地提示，不静默丢弃。
 * - 说明一律走标题右侧叹号，标题不再带括号补充（全局规范）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatisticsFilterDialog(
    initial: StatisticsFilter,
    accounts: List<Account>,
    categories: List<Category>,
    /** 标签候选（2026-10-17 批次 29 / R2 二期）：空列表时标签区块整体不出现 */
    tags: List<Tag>,
    iconMode: IconDisplayMode,
    onConfirm: (StatisticsFilter) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(initial) }
    var minText by remember {
        mutableStateOf(initial.minAmountFen?.let { Formatters.formatAmountForInput(it) } ?: "")
    }
    var maxText by remember {
        mutableStateOf(initial.maxAmountFen?.let { Formatters.formatAmountForInput(it) } ?: "")
    }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("筛选") },
        text = {
            DialogScrollColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                // 批次 32：校验失败走**滚动区之外**的顶部横幅（原来放在滚动内容末尾——
                // 分类 chip 一多就滚出视口，点「确认」后屏幕上什么都看不到，违反硬规则④）
                errorBanner = error
            ) {
                // 批次 32：金额区间提到最上面。原先在滚动区最末尾，默认视口只到它的小标题，
                // 两个输入框**整个被裁在视口外**（用户实测「边框被隐藏」），必须滚到底才看得见。
                // 单位「（元）」保留，其余说明移进叹号（2026-10-17 批次 30）
                FilterSectionTitle(
                    title = "单笔金额区间（元）",
                    hintLines = listOf(
                        "留空 = 不限（只填一侧也可以）",
                        "按**单笔金额**比较，含端点"
                    ),
                    contentDescription = "金额区间筛选说明"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minText,
                        onValueChange = { minText = Formatters.sanitizeAmountInput(it) },
                        trailingIcon = clearInputTrailingIcon(minText) { minText = Formatters.sanitizeAmountInput("") },
                        label = { Text("最低") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        // 批次 32 修：原先用 Modifier.height(48.dp) 硬压高度，导致描边下沿被裁、
                        // 未聚焦时又比聚焦态矮一截（用户反馈「聚焦时的尺寸才是想要的」）。
                        // 现在交回 M3 的默认最小高度（56dp）——聚焦 / 未聚焦同高、四边描边完整。
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxText,
                        onValueChange = { maxText = Formatters.sanitizeAmountInput(it) },
                        trailingIcon = clearInputTrailingIcon(maxText) { maxText = Formatters.sanitizeAmountInput("") },
                        label = { Text("最高") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
                // 2026-10-17 批次 30：标题不再带括号说明（一律改成叹号），并补「全选」前置 chip
                FilterSectionTitle(
                    title = "账户",
                    hintLines = listOf(
                        "不选任何账户 = 全部账户（默认）",
                        "「全选」与不选等价：它会清空账户维度的筛选",
                        "同一维度内多选是「或」，不同维度之间是「且」"
                    ),
                    contentDescription = "账户筛选说明"
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 默认「全选」：未选任何账户即视为全部，点它就回到默认
                    ContentChip(
                        selected = draft.accountIds.isEmpty(),
                        onClick = { draft = draft.copy(accountIds = emptySet()) },
                        accentColor = MaterialTheme.colorScheme.primary,
                        text = "全选"
                    )
                    accounts.forEach { account ->
                        AccountChip(
                            account = account,
                            label = account.name,
                            selected = account.id in draft.accountIds,
                            mode = iconMode,
                            onClick = { draft = draft.copy(accountIds = toggleId(draft.accountIds, account.id)) },
                            textStyle = MaterialTheme.typography.bodySmall,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            iconBoxSize = 20.dp,
                            iconSize = 14.dp
                        )
                    }
                }
                FilterSectionTitle(
                    title = "分类",
                    hintLines = listOf(
                        "不选任何分类 = 全部分类（默认）",
                        "「全选」与不选等价：它会清空分类维度的筛选"
                    ),
                    contentDescription = "分类筛选说明"
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ContentChip(
                        selected = draft.categoryIds.isEmpty(),
                        onClick = { draft = draft.copy(categoryIds = emptySet()) },
                        accentColor = MaterialTheme.colorScheme.primary,
                        text = "全选"
                    )
                    categories.forEach { category ->
                        CategoryChip(
                            category = category,
                            selected = category.id in draft.categoryIds,
                            mode = iconMode,
                            onClick = { draft = draft.copy(categoryIds = toggleId(draft.categoryIds, category.id)) },
                            textStyle = MaterialTheme.typography.bodySmall,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            iconBoxSize = 20.dp,
                            iconSize = 14.dp
                        )
                    }
                }
                if (tags.isNotEmpty()) {
                    FilterSectionTitle(
                        title = "标签",
                        hintLines = listOf(
                            "不选任何标签 = 全部标签（默认）",
                            "一笔账单只命中其中一个标签即算命中（同一维度内是「或」）",
                            "「全选」与不选等价：它会清空标签维度的筛选"
                        ),
                        contentDescription = "标签筛选说明"
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ContentChip(
                            selected = draft.tagIds.isEmpty(),
                            onClick = { draft = draft.copy(tagIds = emptySet()) },
                            accentColor = MaterialTheme.colorScheme.primary,
                            text = "全选"
                        )
                        tags.forEach { tag ->
                            // 标签没有图标，走通用内容 chip（不受图标显示三态控制）
                            ContentChip(
                                selected = tag.id in draft.tagIds,
                                onClick = { draft = draft.copy(tagIds = toggleId(draft.tagIds, tag.id)) },
                                accentColor = MaterialTheme.colorScheme.primary,
                                text = tag.name
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确认",
                onClick = {
                    val min = minText.takeIf { it.isNotBlank() }?.let { Formatters.parseAmountToFen(it) }
                    val max = maxText.takeIf { it.isNotBlank() }?.let { Formatters.parseAmountToFen(it) }
                    error = when {
                        minText.isNotBlank() && min == null -> "最低金额格式不正确"
                        maxText.isNotBlank() && max == null -> "最高金额格式不正确"
                        min != null && max != null && min > max -> "最低金额不能大于最高金额"
                        else -> null
                    }
                    if (error == null) {
                        onConfirm(draft.copy(minAmountFen = min, maxAmountFen = max))
                    }
                }
            )
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppCapsuleButton(
                    text = "重置",
                    onClick = {
                        draft = StatisticsFilter()
                        minText = ""
                        maxText = ""
                        error = null
                    },
                    style = AppButtonStyle.OUTLINED
                )
                Spacer(modifier = Modifier.width(8.dp))
                AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
            }
        }
    )
}


/** 首区金额明细弹窗（一级）：与首页汇总卡的明细弹窗同款结构，标题旁带规则叹号 */
@Composable
internal fun IndicatorDetailDialog(detail: IndicatorDetail, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = detail.title, modifier = Modifier.weight(1f))
                InfoHint(
                    lines = detail.ruleLines,
                    contentDescription = detail.title + "计算规则",
                    dialogDepth = 1
                )
            }
        },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                if (detail.items.isEmpty()) {
                    Text(
                        text = "这个口径不按分类拆分，见标题旁的说明",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    detail.items.forEach { (label, amount) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = Formatters.formatCompactAmount(amount),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = detail.footerLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = Formatters.formatCompactAmount(detail.footerAmount),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = { AppCapsuleButton(text = "知道了", onClick = onDismiss) }
    )
}
