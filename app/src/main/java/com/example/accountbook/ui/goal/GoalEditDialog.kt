package com.example.accountbook.ui.goal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Switch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.GoalDisplayMode
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.GoalPeriodType
import com.example.accountbook.domain.usecase.GoalCalculator
import com.example.accountbook.ui.components.AccountMultiSelectRow
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.CategoryChip
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.ContentChip
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.toggleAccountSelection
import com.example.accountbook.ui.components.clearInputTrailingIcon
import com.example.accountbook.util.accountLabelById
import com.example.accountbook.util.Formatters
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 目标编辑弹窗（一级弹窗，从目标管理页打开）。
 *
 * 保存前先走纯函数 validateGoal；落库失败也在这里就地展示（DialogErrorText），
 * 满足 AGENTS「弹窗内发起的操作失败必须在弹窗内提示」。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun GoalEditDialog(
    initial: Goal,
    accounts: List<Account>,
    /**
     * 账户选择三态（2026-09-24 批次 20 R2）：默认 = 图标+文字，
     * 既有调用点 / 单测不传也能编译且行为不变。
     */
    iconDisplayMode: IconDisplayMode = IconDisplayMode.DEFAULT,
    /**
     * 全部分类（2026-10-17 批次 29 / R2 二期「分类预算」）：只有 `SPEND_CAP` 目标会渲染
     * 「统计分类范围」多选；空列表时该区块整体不出现（既有调用点行为不变）。
     */
    categories: List<Category> = emptyList(),
    onSave: (Goal, (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(initial) }
    var amountText by remember {
        mutableStateOf(initial.targetAmount?.let { Formatters.formatAmountForInput(it) } ?: "")
    }
    var periodDaysText by remember {
        mutableStateOf(if (initial.periodDays > 0) initial.periodDays.toString() else "")
    }
    var remindText by remember { mutableStateOf(initial.remindEveryDays.toString()) }
    /** 字段级校验错误：提示渲染在对应表单旁边（2026-09-16 反馈：不再堆在弹窗底部） */
    var error by remember { mutableStateOf<GoalValidationError?>(null) }
    /** 落库失败文案：不是表单校验，放在保存按钮上方 */
    var saveError by remember { mutableStateOf<String?>(null) }
    var showStartPicker by remember { mutableStateOf(false) }
    var showDeadlinePicker by remember { mutableStateOf(false) }

    val labelById = remember(accounts) { accountLabelById(accounts) }
    val candidates = accounts.filter { account ->
        account.isActivated && when (draft.kind) {
            GoalKind.SAVINGS -> account.isBalanceLinked
            GoalKind.SPEND_CAP -> true
            GoalKind.TEXT -> false
        }
    }

    fun assembled(): Goal {
        val linkedBalances = accounts
            .filter { it.id in draft.accountIds && it.isActivated && it.isBalanceLinked }
            .sumOf { it.balance ?: 0L }
        // 储蓄目标「不包含已有金额」时报需要记下期初基数：新建或从「包含」切到「不包含」时取当前余额之和；
        // 一直保持「不包含」则沿用原基数（不因编辑其他字段而被重置）
        val baseline = when {
            draft.kind != GoalKind.SAVINGS || draft.includeExistingAmount -> 0L
            initial.id == 0L || initial.includeExistingAmount -> linkedBalances
            else -> draft.baselineAmount
        }
        return draft.copy(
            title = draft.title.trim(),
            note = draft.note?.trim()?.ifBlank { null },
            targetAmount = if (draft.kind == GoalKind.TEXT) null else Formatters.parseAmountToFen(amountText),
            // 保存时按「唯一来源」归一：自由目标一律回落数值（见 GoalCalculator.displayMode）
            displayMode = GoalCalculator.displayMode(draft),
            baselineAmount = baseline,
            periodDays = periodDaysText.trim().toIntOrNull() ?: 0,
            // 非空但解析不出数字时给 -1，让 validateGoal 在提醒频率字段旁报错（不静默当成 0）
            remindEveryDays = remindText.trim().toIntOrNull() ?: if (remindText.isBlank()) 0 else -1
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "新增目标" else "编辑目标") },
        text = {
            DialogScrollColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = {
                        draft = draft.copy(title = it)
                        error = null
                    },
                    trailingIcon = clearInputTrailingIcon(draft.title) {
                        draft = draft.copy(title = "")
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("名称") },
                    singleLine = true
                )
                DialogErrorText(error?.takeIf { it.field == GoalField.TITLE }?.message)

                Text("类型", style = MaterialTheme.typography.bodyMedium)
                // 历史自由目标：不再可选类型，只允许改名称 / 备注或删除（不静默丢数据）
                if (draft.kind == GoalKind.TEXT) {
                    Text(
                        text = "自由目标已停用（旧目标仍可查看 / 完成 / 删除），这里只能改名称与备注",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SELECTABLE_KINDS.forEach { kind ->
                        FilterChip(
                            selected = draft.kind == kind,
                            onClick = {
                                draft = draft.copy(
                                    kind = kind,
                                    targetAmount = if (kind == GoalKind.TEXT) null else draft.targetAmount,
                                    periodType = if (kind == GoalKind.SPEND_CAP) {
                                        draft.periodType.takeIf { it != GoalPeriodType.NONE } ?: GoalPeriodType.MONTH
                                    } else {
                                        draft.periodType
                                    }
                                )
                                error = null
                            },
                            label = { Text(kind.displayName) }
                        )
                    }
                }

                if (draft.kind != GoalKind.TEXT) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = Formatters.sanitizeAmountInput(it)
                            error = null
                        },
                        trailingIcon = clearInputTrailingIcon(amountText) {
                            amountText = Formatters.sanitizeAmountInput("")
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (draft.kind == GoalKind.SAVINGS) "目标金额（元）" else "消费上限（元）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    DialogErrorText(error?.takeIf { it.field == GoalField.AMOUNT }?.message)
                }

                if (draft.kind == GoalKind.SPEND_CAP) {
                    Text("统计周期", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoalPeriodType.entries.filter { it != GoalPeriodType.NONE }.forEach { period ->
                            FilterChip(
                                selected = draft.periodType == period,
                                onClick = {
                                    draft = draft.copy(periodType = period)
                                    error = null
                                },
                                label = { Text(period.displayName) }
                            )
                        }
                    }
                    DialogErrorText(error?.takeIf { it.field == GoalField.PERIOD }?.message)
                    if (draft.periodType == GoalPeriodType.CUSTOM) {
                        OutlinedTextField(
                            value = periodDaysText,
                            onValueChange = {
                                periodDaysText = it
                                error = null
                            },
                            trailingIcon = clearInputTrailingIcon(periodDaysText) {
                                periodDaysText = ""
                                error = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("自定义周期天数（1–" + GoalCalculator.MAX_CUSTOM_PERIOD_DAYS + "）") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        DialogErrorText(error?.takeIf { it.field == GoalField.PERIOD_DAYS }?.message)
                    }

                    Text("统计账户范围", style = MaterialTheme.typography.bodyMedium)
                    // 批次 20 遗留项：账户多选行收口到 AccountMultiSelectRow（与储蓄目标的「关联账户」同一实现）
                    AccountMultiSelectRow(
                        accounts = candidates,
                        selectedIds = draft.accountIds,
                        mode = iconDisplayMode,
                        onToggle = { id ->
                            draft = draft.copy(accountIds = toggleAccountSelection(draft.accountIds, id))
                            error = null
                        },
                        labelOf = { labelById[it.id] ?: it.name },
                        // 「全部账户」恒文字（与账单页「全部分类 / 加载更多 / 隐藏」同口径）：它不绑定具体账户、
                        // 不受三态控制，但仍走 ContentChip，避免与同一行里的账户 chip 在只图标模式下错位。
                        // 它是「不限定」开关而不是账户项，所以由页面作为前置槽传入，不进组件参数。
                        leading = {
                            ContentChip(
                                selected = draft.accountIds.isEmpty(),
                                onClick = {
                                    draft = draft.copy(accountIds = emptyList())
                                    error = null
                                },
                                accentColor = MaterialTheme.colorScheme.primary,
                                text = "全部账户"
                            )
                        }
                    )
                    DialogErrorText(error?.takeIf { it.field == GoalField.ACCOUNTS }?.message)

                    // 统计分类范围（2026-10-17 批次 29 / R2 二期「分类预算」）：
                    // 空 = 不限分类（默认，与改动前逐字一致）；选中若干分类即「按这些分类的预算」。
                    if (categories.isNotEmpty()) {
                        Text("统计分类范围", style = MaterialTheme.typography.bodyMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ContentChip(
                                selected = draft.categoryIds.isEmpty(),
                                onClick = {
                                    draft = draft.copy(categoryIds = emptyList())
                                    error = null
                                },
                                accentColor = MaterialTheme.colorScheme.primary,
                                text = "全部分类"
                            )
                            categories.forEach { category ->
                                CategoryChip(
                                    category = category,
                                    selected = category.id in draft.categoryIds,
                                    mode = iconDisplayMode,
                                    onClick = {
                                        // 与账户多选同一语义：保序增删（不重排已有选择）
                                        draft = draft.copy(
                                            categoryIds = if (category.id in draft.categoryIds) {
                                                draft.categoryIds - category.id
                                            } else {
                                                draft.categoryIds + category.id
                                            }
                                        )
                                        error = null
                                    }
                                )
                            }
                        }
                    }

                    SwitchRow(
                        title = "含信用账户支出",
                        checked = draft.includeCreditExpense,
                        onCheckedChange = {
                            draft = draft.copy(includeCreditExpense = it)
                            error = null
                        }
                    )
                }

                if (draft.kind == GoalKind.SAVINGS) {
                    // 全局规范（2026-10-17 批次 30）：标题不带括号解释，说明走标题右侧叹号
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("关联账户", style = MaterialTheme.typography.bodyMedium)
                        Spacer(modifier = Modifier.width(4.dp))
                        InfoHint(
                            lines = listOf(
                                "可多选：储蓄目标按所选账户余额之和算进度",
                                "一个都不选时该目标不显示进度数值"
                            ),
                            contentDescription = "关联账户说明"
                        )
                    }
                    // 与「统计账户范围」同一账户多选行（三态 + 最新公共样式 + 增减语义都在组件里）
                    AccountMultiSelectRow(
                        accounts = candidates,
                        selectedIds = draft.accountIds,
                        mode = iconDisplayMode,
                        onToggle = { id ->
                            draft = draft.copy(accountIds = toggleAccountSelection(draft.accountIds, id))
                            error = null
                        },
                        labelOf = { labelById[it.id] ?: it.name }
                    )
                    DialogErrorText(error?.takeIf { it.field == GoalField.ACCOUNTS }?.message)
                    SwitchRow(
                        title = "包含账户已有金额",
                        checked = draft.includeExistingAmount,
                        onCheckedChange = {
                            draft = draft.copy(includeExistingAmount = it)
                            error = null
                        }
                    )
                }

                HorizontalDivider()

                DateRow(
                    label = "起始日",
                    date = draft.startDate,
                    onPick = { showStartPicker = true },
                    onClear = { draft = draft.copy(startDate = null) }
                )
                DateRow(
                    label = "截止日（可选）",
                    date = draft.deadline,
                    onPick = { showDeadlinePicker = true },
                    onClear = { draft = draft.copy(deadline = null) }
                )
                DialogErrorText(error?.takeIf { it.field == GoalField.DATE }?.message)

                OutlinedTextField(
                    value = remindText,
                    onValueChange = {
                        remindText = it
                        error = null
                    },
                    trailingIcon = clearInputTrailingIcon(remindText) {
                        remindText = ""
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("提醒频率（天）") },
                    supportingText = { Text("0 = 不提醒；自起始日起每 N 天提醒一次，最大 " + GoalCalculator.MAX_REMIND_EVERY_DAYS + " 天") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                DialogErrorText(error?.takeIf { it.field == GoalField.REMIND }?.message)

                OutlinedTextField(
                    value = draft.note ?: "",
                    onValueChange = {
                        draft = draft.copy(note = it)
                        error = null
                    },
                    trailingIcon = clearInputTrailingIcon(draft.note ?: "") {
                        draft = draft.copy(note = "")
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("备注（可选）") },
                    minLines = 2
                )
                DialogErrorText(error?.takeIf { it.field == GoalField.NOTE }?.message)

                Text("首页显示", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GoalDisplayMode.entries.forEach { mode ->
                        FilterChip(
                            selected = GoalCalculator.displayMode(draft) == mode,
                            // 自由目标没有目标金额，进度条无意义 → 该选项禁用并就地说明（不是静默忽略）
                            enabled = mode != GoalDisplayMode.PROGRESS || draft.kind != GoalKind.TEXT,
                            onClick = {
                                draft = draft.copy(displayMode = mode)
                                error = null
                            },
                            label = { Text(mode.displayName) }
                        )
                    }
                }
                if (draft.kind == GoalKind.TEXT) {
                    Text(
                        text = "自由目标没有目标金额，只能用数值显示",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                SwitchRow(
                    title = "参与启动概览",
                    checked = draft.showOnLaunch,
                    onCheckedChange = {
                        draft = draft.copy(showOnLaunch = it)
                        error = null
                    }
                )

                // 落库失败（非表单校验）放在保存按钮上方
                DialogErrorText(saveError)
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "保存",
                onClick = {
                    val goal = assembled()
                    val localError = validateGoal(goal)
                    if (localError != null) {
                        error = localError
                        saveError = null
                    } else {
                        error = null
                        onSave(goal) { failure ->
                            if (failure == null) onDismiss() else saveError = failure
                        }
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )

    if (showStartPicker) {
        GoalDatePickerDialog(
            initial = draft.startDate,
            onConfirm = { picked ->
                draft = draft.copy(startDate = picked)
                showStartPicker = false
            },
            onDismiss = { showStartPicker = false }
        )
    }
    if (showDeadlinePicker) {
        GoalDatePickerDialog(
            initial = draft.deadline ?: draft.startDate,
            onConfirm = { picked ->
                draft = draft.copy(deadline = picked)
                showDeadlinePicker = false
            },
            onDismiss = { showDeadlinePicker = false }
        )
    }
}

/**
 * 可**新建**的目标类型（2026-09-16 需求 4 / D5）：自由目标（[GoalKind.TEXT]）已停用，
 * 历史数据仍按原样渲染、可完成 / 可删除，编辑时只允许改名称与备注。
 */
private val SELECTABLE_KINDS = listOf(GoalKind.SAVINGS, GoalKind.SPEND_CAP)

@Composable
private fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DateRow(
    label: String,
    date: LocalDate?,
    onPick: () -> Unit,
    onClear: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = date?.let { Formatters.formatDate(it) } ?: "未设置",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { onPick() }
        )
        if (date != null) {
            Spacer(Modifier.width(4.dp))
            // 图标化（2026-10-17 批次 29）：清除已选日期是「编辑类」行内动作，✕ 语义明确，
            // 文字「清除」在多语言/窄屏下反而占位；按钮保留 48dp 触摸区与中文 contentDescription。
            IconButton(onClick = onClear) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "清除已选日期",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 目标日期选择（UTC 口径，与记一笔/账单页一致，避免东八区差一天） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoalDatePickerDialog(
    initial: LocalDate?,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = (initial ?: LocalDate.now())
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            AppCapsuleButton(
                text = "确定",
                onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        onConfirm(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    ) {
        DatePicker(state = pickerState)
    }
}
