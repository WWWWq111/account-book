package com.example.accountbook.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.usecase.SummaryCalculator
import com.example.accountbook.ui.components.AccountChip
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.clearInputTrailingIcon
import com.example.accountbook.util.Formatters
import com.example.accountbook.util.RepayAmounts

/**
 * 设置余额 / 待还金额。2026-09-24 批次 17：只改一个数字（还款日 / 出账日随信贷周期下线），
 * 清空输入并确定 = 取消激活（balance 落 null）。
 */
@Composable
internal fun BalanceDialog(
    account: Account,
    onDismiss: () -> Unit,
    /** 确认回调：null = 清空输入（取消激活，balance 落 null） */
    onConfirm: (balance: Long?) -> Unit,
    /** 落库失败提示：弹窗内就地显示，见 [DialogErrorText] */
    errorText: String? = null
) {
    var text by remember(account.id) {
        mutableStateOf(account.balance?.let(Formatters::formatAmountForInput).orEmpty())
    }
    var missingText by remember(account.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    account.isCredit -> "设置「${account.name}」待还金额"
                    account.isSavings -> "设置「${account.name}」储蓄余额"
                    else -> "设置「${account.name}」余额"
                }
            )
        },
        text = {
            DialogScrollColumn(errorBanner = missingText ?: errorText) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = Formatters.sanitizeAmountInput(it) },
                    trailingIcon = clearInputTrailingIcon(text) { text = Formatters.sanitizeAmountInput("") },
                    label = { Text(if (account.isCredit) "待还金额（元）" else "余额（元）") },
                    placeholder = { Text("0.00") },
                    prefix = { Text("¥") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                // 2026-09-12 需求（说明文字改为圆框叹号）：字段口径说明收进气泡，
                // 正文只留一行「清空即取消激活」这条与当前操作直接相关的提示。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "清空输入并确定后取消激活",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    InfoHint(
                        lines = when {
                            account.isCredit -> listOf(
                                "待还金额就是当前的剩余待还，可随时手动维护",
                                "信用消费自动累加待还，还款后自动扣减"
                            )
                            account.isSavings -> listOf(
                                "储蓄余额手动维护，不随记账变化",
                                "该余额计入父级总余额"
                            )
                            else -> listOf(
                                "余额是初始起点",
                                "记账支出将自动扣减"
                            )
                        },
                        contentDescription = "余额字段说明",
                        dialogDepth = 1    // 所在弹窗是一级 → 本说明弹窗为二级（遮罩加深、卡片半透明）
                    )
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确定",
                onClick = {
                    val parsed = if (text.isBlank()) null else Formatters.parseAmountToFen(text)
                    if (text.isNotBlank() && parsed == null) {
                        missingText = "请填写：金额格式"
                    } else {
                        onConfirm(parsed)
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}

/**
 * 信用账户详情弹窗（2026-09-24 批次 17，信用彻底简化·路线①）。
 *
 * 信用只有一个数字——**剩余待还 = [SummaryCalculator.creditOutstanding]（accounts.balance）**；
 * 弹窗只保留「待还合计 / 可用额度 / 设置待还 / 还款」。本期应还、期初基数、已还、次期、
 * 出账日 / 还款日、逾期、分期与出账快照等随信贷周期与分期功能整体下线。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreditDetailDialog(
    account: Account,
    /** 「可用额度」显示开关（设置 →「显示与提醒」，2026-09-13） */
    creditLimitVisible: Boolean = true,
    onDismiss: () -> Unit,
    onEditBalance: () -> Unit,
    onRepay: () -> Unit
) {
    val outstanding = SummaryCalculator.creditOutstanding(account.balance)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("「${account.name}」信用详情")
                Spacer(modifier = Modifier.width(4.dp))
                InfoHint(
                    lines = listOf(
                        "待还金额由你手动维护：记支出会累加、还款会扣减",
                        "只有还款才会产生记录，可在账单页查看或删除",
                        "待还不计入账户总余额"
                    ),
                    contentDescription = "信用待还说明",
                    dialogDepth = 1    // 所在弹窗是一级 → 本说明弹窗为二级（遮罩加深、卡片半透明）
                )
            }
        },
        text = {
            DialogScrollColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "待还合计",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "¥${Formatters.formatAmount(outstanding)}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "不计入总余额",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // 可用额度（2026-09-13 B3）：额度为空时整行不出现（老账户行为不变）
                // 2026-09-13 追加：设置里关掉开关后同样不显示
                if (creditLimitVisible) account.creditLimit?.let { limit ->
                    val overLimit = account.overLimitAmount
                    Text(
                        text = if (overLimit > 0L) {
                            "可用额度 ¥0 / ¥${Formatters.formatAmount(limit)} · 已超额 ¥${Formatters.formatAmount(overLimit)}"
                        } else {
                            "可用额度 ¥${Formatters.formatAmount(account.availableCredit ?: 0L)} / ¥${Formatters.formatAmount(limit)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            // 「设置待还」与「还款」并排放一行，沿用文字胶囊按钮（子账户弹窗不改图标）
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppCapsuleButton(
                    text = "设置待还",
                    onClick = onEditBalance,
                    style = AppButtonStyle.OUTLINED
                )
                AppCapsuleButton(text = "还款", onClick = onRepay, isDanger = true)
            }
        }
    )
}

/**
 * 还款金额快捷按钮（v5.3.0）：按当前待还直接填 1/4、1/2 或全部。
 * 待还为 0（或未激活）时整行禁用；比例按分四舍五入，不会超过待还。
 */
@Composable
internal fun RepayAmountShortcuts(
    due: Long,
    onPick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val enabled = due > 0L
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(
            "1/4" to RepayAmounts.quarter(due),
            "1/2" to RepayAmounts.half(due),
            "全部" to RepayAmounts.full(due)
        ).forEach { (label, value) ->
            AssistChip(
                onClick = { onPick(value) },
                enabled = enabled,
                label = { Text(label) }
            )
        }
    }
}

/** 信用账户还款弹窗：从已激活资产 / 储蓄子账户还款，减少信用待还 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepayDialog(
    account: Account,
    sourceOptions: List<Pair<Account, String>>,
    onDismiss: () -> Unit,
    onConfirm: (amount: Long, sourceAccountId: Long) -> Unit,
    title: String = "还款「${account.name}」",
    /** 弹窗内错误提示（如「余额不足」）：对话框是独立窗口，应用级居中提示会被它挡住，故错误在弹窗内显示 */
    errorText: String? = null,
    /** 提交中（单飞）：禁用确认按钮，避免连点两次产生两条转账 / 还款记录 */
    submitting: Boolean = false,
    /**
     * 还款来源账户 chip 的三态（2026-09-24 批次 20 R3）：默认 = 图标+文字，
     * 既有调用点 / 单测不传也能编译且行为不变。
     */
    iconMode: IconDisplayMode = IconDisplayMode.DEFAULT,
) {
    var amountText by remember(account.id) { mutableStateOf("") }
    var sourceAccountId by remember(account.id) {
        mutableStateOf(sourceOptions.firstOrNull()?.first?.id)
    }
    val amount = Formatters.parseAmountToFen(amountText)
    val repayable = amount != null && amount > 0L && sourceAccountId != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            DialogScrollColumn(errorBanner = errorText) {
                Text(
                    text = "当前待还 ¥${Formatters.formatAmount(SummaryCalculator.creditOutstanding(account.balance))}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.height(12.dp))
                // 快捷比例：按当前待还填 1/4、1/2 或全部（待还为 0 时不可用）
                RepayAmountShortcuts(
                    due = SummaryCalculator.creditOutstanding(account.balance),
                    onPick = { amountText = Formatters.formatAmountForInput(it) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = Formatters.sanitizeAmountInput(it) },
                    trailingIcon = clearInputTrailingIcon(amountText) { amountText = Formatters.sanitizeAmountInput("") },
                    label = { Text("还款金额（元）") },
                    prefix = { Text("¥") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text("还款来源", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(4.dp))
                if (sourceOptions.isEmpty()) {
                    Text(
                        text = "暂无已激活资产或储蓄账户可用于还款",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                } else {
                    // 2026-09-18 修（与 CategoryMigrationDialog 同一类问题）：Column 只会纵向堆叠，
                    // 每个「还款来源」chip 会各自独占一行；改用 FlowRow 让它们并排 + 自动换行。
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        sourceOptions.forEach { (source, label) ->
                            // 批次 20 R3：还款来源是「选一个账户绑定到本次还款」，与记账页账户选择同一封装；
                            // AccountIcon 28/16、accent 取该账户 colorHex，只图标时 desc 由图标承担。
                            AccountChip(
                                account = source,
                                label = label,
                                selected = sourceAccountId == source.id,
                                mode = iconMode,
                                onClick = { sourceAccountId = source.id }
                            )
                        }
                    }
                }
                // 还款历史已移除（v5.4.0）：每笔还款本身就是一条「转账」记录，
                // 账单页 / 首页可见、可左滑删除（回滚两端余额逻辑一致），弹窗内不再重复列出
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "还款",
                onClick = {
                    sourceAccountId?.let { sourceId ->
                        val a = amount
                        if (a != null) onConfirm(a, sourceId)
                    }
                },
                enabled = repayable && !submitting,
                isDanger = true
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}
