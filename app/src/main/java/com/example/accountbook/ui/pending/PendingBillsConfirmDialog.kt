package com.example.accountbook.ui.pending

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Undo
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.accountbook.data.notification.NotificationSourceLabels
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.matchesRecordType
import com.example.accountbook.domain.usecase.AccountOrdering
import com.example.accountbook.ui.components.AccountChip
import com.example.accountbook.ui.components.CategoryChip
import com.example.accountbook.ui.components.ContentChip
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.AppSourceRow
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.DeleteContainerColor
import com.example.accountbook.ui.components.SwipeAction
import com.example.accountbook.ui.components.SwipeActionsBox
import com.example.accountbook.ui.components.SwipeToDeleteBox
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor

/**
 * 账单确认弹窗（2026-10-06 批次 24 / R5）。
 *
 * - **一级弹窗**：系统 AlertDialog（遮罩由系统给），不自己写遮罩，不套 ConfirmActionDialog。
 * - **不可关闭**（D2）：不响应返回键与点击外部；唯一出口是「确认添加」或逐条左滑删空。
 * - 每行显示来源 / 金额 / 方向 / 分类 / 账户 / 时间 / 原文摘要；缺账户或分类**标红**。
 * - 失败提示走 [DialogErrorText]（弹窗内），**不用应用级 AppToast**。
 * - 列表区高度**固定上限 ≈ [VISIBLE_ROWS] 行**（2026-10-06 批次 25 / 用户要求）：第 6 条起只滚动，
 *   不靠加高弹窗；超过 5 条时显式写「共 N 条 · 上下滑动查看」，不做静默截断。
 * - [noticeText] 是保留期 / 上限清理的告知（同批要求：清理必须显式告知用户）。
 */
@Composable
fun PendingBillsConfirmDialog(
    rows: List<PendingBillRow>,
    errorText: String?,
    confirming: Boolean,
    /** 已启用分类（宿主传入；弹层里再按该行性质用 matchesRecordType 筛） */
    categories: List<Category>,
    /** 账户列表（**原始全量**；选择层内部按 AccountOrdering 收口成「已激活子账户」） */
    accounts: List<Account>,
    /** 图标显示三态：行内分类 chip 与选择弹层都受它控制（唯一判定入口 CategoryChip / IconTextChip） */
    iconMode: IconDisplayMode,
    noticeText: String? = null,
    /** 排除清单子开关（2026-10-17 批次 29 / R1）：关闭时**不显示**「排除」按钮，左滑也只有删除 */
    exclusionEnabled: Boolean = false,
    /** 当前被标记为「已移除」的行 id（本地草稿态；点「确认添加」时才写入排除清单并丢弃这些草稿） */
    excludedIds: Set<Long> = emptySet(),
    onToggleExcluded: (Long) -> Unit = {},
    /** 已勾选的草稿（2026-10-22 批次 35 / N5）：默认全选，未勾选的不入账 */
    selectedIds: Set<Long> = rows.map { it.id }.toSet(),
    onToggleSelected: (Long) -> Unit = {},
    onSetAllSelected: (Boolean) -> Unit = {},
    onRowClick: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onPickCategory: (Long, Long) -> Unit,
    onPickType: (Long, RecordType) -> Unit,
    /** 转出账户（转账行）/ 转入账户各自的选择回调 */
    onPickFromAccount: (Long, Long) -> Unit,
    onPickToAccount: (Long, Long) -> Unit,
    onConfirm: () -> Unit
) {
    // 快速选择层的目标行（null = 未打开）。两个选择层渲染在 AlertDialog **之外** → 独立窗口、叠在其上
    var pickingCategoryFor by remember { mutableStateOf<Long?>(null) }
    var pickingTypeFor by remember { mutableStateOf<Long?>(null) }
    var pickingFromFor by remember { mutableStateOf<Long?>(null) }
    var pickingToFor by remember { mutableStateOf<Long?>(null) }

    AlertDialog(
        onDismissRequest = { /* 不可关闭：返回键与点击外部都不关 */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        title = { Text("待确认账单") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                noticeText?.let { notice ->
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = "以下账单来自通知栏，确认后才计入账单并联动账户余额",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (rows.size > VISIBLE_ROWS) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "共 " + rows.size + " 条 · 上下滑动查看",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // 批量选择（N5）：默认全选；未勾选的行点「确认添加」后仍留在待确认里
                if (rows.size > 1) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "已选 " + selectedIds.size + " / 共 " + rows.size,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        val allSelected = selectedIds.size == rows.size
                        TextButton(onClick = { onSetAllSelected(!allSelected) }) {
                            Text(if (allSelected) "全不选" else "全选")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                // 列表区固定上限 ≈ 5 行：超过就滚动，弹窗不再随条数变高
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = ROWS_MAX_HEIGHT)
                        .verticalScroll(rememberScrollState())
                ) {
                    rows.forEach { row ->
                        val excluded = row.id in excludedIds
                        if (exclusionEnabled) {
                            // 两个操作项：移入排除清单（中性色）/ 删除（警示红）。
                            // 已移除的行，左滑第一项改为「恢复」（同一个回调，语义由标签表达）。
                            SwipeActionsBox(
                                actions = listOf(
                                    SwipeAction(
                                        icon = if (excluded) Icons.Filled.Undo else Icons.Filled.Block,
                                        label = if (excluded) "恢复" else "移入排除清单",
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        onClick = { onToggleExcluded(row.id) }
                                    ),
                                    SwipeAction(
                                        icon = Icons.Filled.Delete,
                                        label = "删除",
                                        containerColor = DeleteContainerColor,
                                        iconTint = Color.White,
                                        onClick = { onDelete(row.id) }
                                    )
                                )
                            ) {
                                PendingBillRowView(
                                    row = row,
                                    mode = iconMode,
                                    excluded = excluded,
                                    selected = row.id in selectedIds,
                                    onToggleSelected = { onToggleSelected(row.id) },
                                    exclusionEnabled = true,
                                    onToggleExcluded = { onToggleExcluded(row.id) },
                                    onClick = { onRowClick(row.id) },
                                    onCategoryClick = { pickingCategoryFor = row.id },
                                    onTypeClick = { pickingTypeFor = row.id },
                                    onFromAccountClick = { pickingFromFor = row.id },
                                    onToAccountClick = { pickingToFor = row.id }
                                )
                            }
                        } else {
                            SwipeToDeleteBox(onDelete = { onDelete(row.id) }) {
                                PendingBillRowView(
                                    row = row,
                                    mode = iconMode,
                                    excluded = false,
                                    selected = row.id in selectedIds,
                                    onToggleSelected = { onToggleSelected(row.id) },
                                    exclusionEnabled = false,
                                    onToggleExcluded = {},
                                    onClick = { onRowClick(row.id) },
                                    onCategoryClick = { pickingCategoryFor = row.id },
                                    onTypeClick = { pickingTypeFor = row.id },
                                    onFromAccountClick = { pickingFromFor = row.id },
                                    onToAccountClick = { pickingToFor = row.id }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
                // 失败提示放在滚动区**之外**：条数再多也一定看得见（弹窗内失败必须就地可见）
                DialogErrorText(errorText)
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = when {
                    confirming -> "正在添加…"
                    selectedIds.isEmpty() -> "确认添加"
                    else -> "确认添加（" + selectedIds.size + "）"
                },
                onClick = onConfirm,
                enabled = rows.isNotEmpty() && selectedIds.isNotEmpty() && !confirming
            )
        }
    )

    // 二级弹层（分类 / 性质快速选择）：Dialog 是独立窗口，叠在确认弹窗之上且不会把它关掉
    pickingCategoryFor?.let { rowId ->
        rows.firstOrNull { it.id == rowId }?.let { row ->
            PendingBillCategoryPicker(
                categories = categories.filter { it.matchesRecordType(row.type) },
                selectedCategoryId = row.category?.id,
                mode = iconMode,
                onPick = { categoryId ->
                    onPickCategory(rowId, categoryId)
                    pickingCategoryFor = null
                },
                onDismiss = { pickingCategoryFor = null }
            )
        }
    }

    pickingTypeFor?.let { rowId ->
        rows.firstOrNull { it.id == rowId }?.let { row ->
            PendingBillTypePicker(
                current = row.type,
                onPick = { type ->
                    onPickType(rowId, type)
                    pickingTypeFor = null
                },
                onDismiss = { pickingTypeFor = null }
            )
        }
    }

    // 转账的转出 / 转入账户选择层（互相排除对方，避免「转出与转入不能相同」的无效选择）
    pickingFromFor?.let { rowId ->
        rows.firstOrNull { it.id == rowId }?.let { row ->
            PendingBillAccountPicker(
                title = if (row.type == RecordType.TRANSFER) "选择转出账户" else "选择账户",
                // 2026-10-10 批次 28 / R2：候选集收口到 AccountOrdering（**唯一口径**）——只给已激活子账户，
                // 且收入 / 转账的转出不给信用账户。此前这里手写过滤、漏了「父账户与未激活」，选中后要么
                // 报「账户未激活」，要么（支出 / 收入）静默产生「有账单、没余额变化」。
                accounts = AccountOrdering.selectableAccounts(accounts, row.type),
                selectedAccountId = row.accountId,
                excludeAccountId = row.toAccountId,
                mode = iconMode,
                onPick = { accountId ->
                    onPickFromAccount(rowId, accountId)
                    pickingFromFor = null
                },
                onDismiss = { pickingFromFor = null }
            )
        }
    }

    pickingToFor?.let { rowId ->
        rows.firstOrNull { it.id == rowId }?.let { row ->
            PendingBillAccountPicker(
                title = "选择转入账户",
                accounts = AccountOrdering.transferTargets(accounts, row.accountId),
                selectedAccountId = row.toAccountId,
                excludeAccountId = row.accountId,
                mode = iconMode,
                onPick = { accountId ->
                    onPickToAccount(rowId, accountId)
                    pickingToFor = null
                },
                onDismiss = { pickingToFor = null }
            )
        }
    }
}

/**
 * 列表区能"看到"的行数阈值：超过就出现「共 N 条 · 上下滑动查看」。
 *
 * **实测依据**（emulator-5554 / 1080×1920 / density 3，2026-10-06 批次 25）：弹窗里留给列表的
 * 高度约 **387dp**，而单行约 **134dp**（每行 5 段：来源+金额 / 分类+性质 chip / 账户 / 时间 / 原文摘要）
 * ⇒ 完整可见 **2 行**、第 3 行部分可见，再往下必须滚动。故阈值取 3。
 * 想把「完整 5 行」做出来只能把行瘦到 2 段（时间与原文移出弹窗）——用户 2026-10-06 拍板不改行内容（甲案）。
 */
private const val VISIBLE_ROWS = 3

/**
 * 行内 chip 的最小高度（2026-10-09 用户反馈「性质按钮与分类 / 账户按钮一大一小」）：
 * 分类与账户 chip 带 24dp 图标盒 ⇒ 自然高 ≈ 36dp，而性质 chip 没有图标槽 ⇒ 只有约 30dp。
 * 统一给「无图标槽的 chip」设最小高度，三种按钮就等高（图标盒 24 + 上下内边距 6+6）。
 */
private val CHIP_MIN_HEIGHT = 36.dp

/**
 * 行内账户槽：有账户 → [AccountChip]（受三态控制，图标盒 24dp / 图标 14dp 与分类 chip 一致）；
 * 没账户 → 错误色 [ContentChip] 提示去选（**不静默**：缺账户必须一眼可见）。
 */
@Composable
private fun AccountSlot(
    account: Account?,
    label: String,
    mode: IconDisplayMode,
    onClick: () -> Unit,
    modifier: Modifier
) {
    if (account != null) {
        AccountChip(
            account = account,
            label = label,
            selected = false,
            mode = mode,
            onClick = onClick,
            textStyle = MaterialTheme.typography.bodySmall,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            iconBoxSize = 24.dp,
            iconSize = 14.dp,
            modifier = modifier.heightIn(min = CHIP_MIN_HEIGHT)
        )
    } else {
        ContentChip(
            selected = false,
            onClick = onClick,
            accentColor = MaterialTheme.colorScheme.error,
            text = label,
            textStyle = MaterialTheme.typography.bodySmall,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = modifier.heightIn(min = CHIP_MIN_HEIGHT)
        )
    }
}

/**
 * 列表区高度上限（= 上面测到的可用高度）：**固定值，不随条数增长**，
 * 超出部分内部滚动；取值略小于可用空间以免被平台裁剪。
 * 将来改行高 / 弹窗结构要重新量一次并同步 [VISIBLE_ROWS]。
 */
private val ROWS_MAX_HEIGHT = 380.dp

@Composable
private fun PendingBillRowView(
    row: PendingBillRow,
    mode: IconDisplayMode,
    /** 是否被勾选（N5 批量确认）；点勾选框不触发整行的编辑跳转 */
    selected: Boolean = true,
    onToggleSelected: () -> Unit = {},
    /** 已被标记「已移除」：整行转淡，并显示「恢复」入口（2026-10-17 批次 29 / R1） */
    excluded: Boolean = false,
    /** 只在该开关开启时才渲染「排除 / 恢复」入口 */
    exclusionEnabled: Boolean = false,
    onToggleExcluded: () -> Unit = {},
    onClick: () -> Unit,
    onCategoryClick: () -> Unit,
    onTypeClick: () -> Unit,
    onFromAccountClick: () -> Unit,
    onToAccountClick: () -> Unit
) {
    // 名称口径与「排除清单」一致：系统应用名优先，取不到再回落内置名单 / 包名（2026-12-07）
    val context = LocalContext.current
    val sourceName = remember(row.sourcePackage) {
        NotificationSourceLabels.resolve(context, row.sourcePackage) ?: row.sourceLabel
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(8.dp)
            // 「已移除」= 淡色样式（纯 alpha，不加底色——遵循「背景风格 = 纯留白」）
            .alpha(if (excluded) 0.6f else 1f)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 勾选框（N5）：默认全选；取消勾选的行走「不入账、留在待确认」路径
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggleSelected() },
                modifier = Modifier.padding(end = 4.dp)
            )
            // 应用图标 + 来源名：统一走 AppSourceRow（图标尺寸 / 间距 / 取不到时的退化都在组件里）
            AppSourceRow(
                packageName = row.sourcePackage,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = sourceName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = when (row.type) {
                    RecordType.INCOME -> "+¥"
                    RecordType.TRANSFER -> "¥"
                    else -> "-¥"
                } + row.amountText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = typeAccentColor(row.type)
            )
        }
        // 依据（N5）：说明账户 / 分类为什么是它——展示时重算，不落库
        row.basis?.let { basis ->
            Text(
                text = basis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 分类：受三态控制的 chip（唯一入口 CategoryChip）；还没分类时用错误色提示「请选择分类」
            if (row.category != null) {
                CategoryChip(
                    category = row.category,
                    selected = false,
                    mode = mode,
                    onClick = onCategoryClick,
                    textStyle = MaterialTheme.typography.bodySmall,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    iconBoxSize = 24.dp,
                    iconSize = 14.dp
                )
            } else {
                ContentChip(
                    selected = false,
                    onClick = onCategoryClick,
                    accentColor = MaterialTheme.colorScheme.error,
                    text = "请选择分类",
                    textStyle = MaterialTheme.typography.bodySmall,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = CHIP_MIN_HEIGHT)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            // 性质：同款 chip（支出红 / 收入绿），点击打开性质选择层
            ContentChip(
                selected = false,
                onClick = onTypeClick,
                accentColor = typeAccentColor(row.type),
                text = typeLabel(row.type),
                textStyle = MaterialTheme.typography.bodySmall,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = CHIP_MIN_HEIGHT)
            )
        }
        // 账户行与上面的 chip 行之间留一点呼吸（2026-10-09 用户反馈「没有留白」）
        Spacer(modifier = Modifier.height(6.dp))
        if (row.type == RecordType.TRANSFER) {
            // 转账：转出 / 转入各占一半（2026-10-09 批次 26 / 用户要求）。
            // 左滑删除由外层 SwipeToDeleteBox 承担 ⇒ 一次滑动删掉**整条**草稿（转出 + 转入一起），
            // 不要拆成两个可删项。
            Row(verticalAlignment = Alignment.CenterVertically) {
                AccountSlot(
                    account = row.account,
                    label = row.accountLabel ?: "请选择转出账户",
                    mode = mode,
                    onClick = onFromAccountClick,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                AccountSlot(
                    account = row.toAccount,
                    label = row.toAccountLabel ?: "请选择转入账户",
                    mode = mode,
                    onClick = onToAccountClick,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            // 支出 / 收入也支持直接选账户（2026-10-09 用户要求）：同款 chip，点开同一个账户选择层
            Row(verticalAlignment = Alignment.CenterVertically) {
                AccountSlot(
                    account = row.account,
                    label = row.accountLabel ?: "请选择账户",
                    mode = mode,
                    onClick = onFromAccountClick,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Text(
            text = row.timeText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (row.mergedSources.isNotEmpty()) {
            // R1：让用户看得见「这条已经合并了哪些来源」，误合并可自行删除或改账户
            Text(
                text = "已合并同笔通知：" + row.mergedSources.joinToString(" / "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = row.rawText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (exclusionEnabled) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ContentChip(
                    selected = false,
                    onClick = onToggleExcluded,
                    accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = if (excluded) "恢复" else "排除（不是账单）",
                    textStyle = MaterialTheme.typography.bodySmall,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = CHIP_MIN_HEIGHT)
                )
                if (excluded) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "已移除，不会入账",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
