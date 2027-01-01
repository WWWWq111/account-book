package com.example.accountbook.ui.pending

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.ui.components.AccountChip
import com.example.accountbook.ui.components.CategoryChip
import com.example.accountbook.ui.components.ContentChip
import com.example.accountbook.ui.components.DialogLevel
import com.example.accountbook.ui.components.OverlayDialogShell
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor

/** 性质的展示词（快速选择与行内 chip 共用，纯函数便于 UI 与文案一致） */
internal fun typeLabel(type: RecordType): String = when (type) {
    RecordType.INCOME -> "收入"
    RecordType.TRANSFER -> "转账"
    else -> "支出"
}

/** 性质的语义色：收入绿 / 支出红 / 转账中性（一律走主题函数，禁止写死颜色） */
@Composable
internal fun typeAccentColor(type: RecordType): Color = when (type) {
    RecordType.INCOME -> appIncomeColor()
    RecordType.TRANSFER -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> appExpenseColor()
}

/**
 * 分类快速选择（2026-10-06 批次 25 / 用户要求）：二级弹层，叠在确认弹窗之上。
 * （2026-10-09：移除层内的「管理分类」入口——用户要求，分类维护走设置里的分类页。）
 *
 * 为什么必须二级：确认弹窗是一级弹窗，本层要显示在它之上 ⇒ 按 UI 硬规则走
 * [DialogLevel.forDepth]`(1)` + [OverlayDialogShell]（`usePlatformDefaultWidth = false`；
 * 点遮罩关闭，Dialog 是独立窗口，**不会**把下层确认弹窗一起关掉）。
 *
 * 「图标不能太大，别把弹窗撑大」：格子复用 [CategoryChip] 并把图标盒压到 24dp / 图标 14dp；
 * 分类多时**弹层内部滚动**（`heightIn(max = 240.dp)`），不随条数长高。
 * 三态由 [mode] 唯一决定（只图标 / 只文字 / 图标+文字），与记账页同一组件、同一口径。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PendingBillCategoryPicker(
    categories: List<Category>,
    selectedCategoryId: Long?,
    mode: IconDisplayMode,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    OverlayDialogShell(level = DialogLevel.forDepth(1), onDismiss = onDismiss) {
        Text(
            text = "选择分类",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (categories.isEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "当前性质下没有可用分类，先去「管理分类」新增一个",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Spacer(modifier = Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { category ->
                        CategoryChip(
                            category = category,
                            selected = category.id == selectedCategoryId,
                            mode = mode,
                            onClick = { onPick(category.id) },
                            textStyle = MaterialTheme.typography.bodySmall,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            iconBoxSize = 24.dp,
                            iconSize = 14.dp
                        )
                    }
                }
            }
        }
    }
}

/**
 * 性质快速选择（2026-10-06 批次 25；**2026-10-09 批次 26 加回「转账」**）。
 *
 * 转账的三件事已就位：草稿表有 `toAccountId`（DB v20）、行内会出现转出 / 转入两个账户 chip、
 * 确认入账走 `TransferManager`（两端余额联动 + 还款语义，绝不经 `RecordWriter`）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PendingBillTypePicker(
    current: RecordType,
    onPick: (RecordType) -> Unit,
    onDismiss: () -> Unit
) {
    OverlayDialogShell(level = DialogLevel.forDepth(1), onDismiss = onDismiss) {
        Text(
            text = "选择性质",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(10.dp))
        // 并排展示、宽度不够时才换行（用户 2026-10-09 要求）
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(RecordType.EXPENSE, RecordType.INCOME, RecordType.TRANSFER).forEach { type ->
                ContentChip(
                    selected = type == current,
                    onClick = { onPick(type) },
                    accentColor = typeAccentColor(type),
                    text = typeLabel(type),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "选「转账」后，该行会出现「转出 / 转入」两个账户按钮，各自点开选择",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
/**
 * 账户快速选择（2026-10-09 批次 26）：转出 / 转入各开一个，二级弹层。
 *
 * - 格子走公共 [AccountChip]（受三态控制，与记账页同一组件、同一口径；只图标时 desc 由图标自身承担）；
 * - [excludeAccountId] 用来排除另一端的账户——`TransferManager` 会拒绝「转出与转入账户不能相同」，
 *   与其让用户选到再报错，不如直接不给选；
 * - 账户多时**弹层内部滚动**，不把弹窗撑大（与分类层同一原则）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PendingBillAccountPicker(
    title: String,
    accounts: List<Account>,
    selectedAccountId: Long?,
    excludeAccountId: Long?,
    mode: IconDisplayMode,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val options = accounts.filter { it.id != excludeAccountId }
    OverlayDialogShell(level = DialogLevel.forDepth(1), onDismiss = onDismiss) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (options.isEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "没有可选的账户（先去「账户」页创建一个）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Spacer(modifier = Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    options.forEach { account ->
                        AccountChip(
                            account = account,
                            label = account.name,
                            selected = account.id == selectedAccountId,
                            mode = mode,
                            onClick = { onPick(account.id) },
                            textStyle = MaterialTheme.typography.bodySmall,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            iconBoxSize = 24.dp,
                            iconSize = 14.dp
                        )
                    }
                }
            }
        }
    }
}

