package com.example.accountbook.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.ui.components.ACCOUNT_ICON_CHOICES
import com.example.accountbook.ui.components.accountImageVector
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.ColorPaletteRow
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.IconChoiceGrid
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.clearInputTrailingIcon
import com.example.accountbook.util.DefaultAccounts
import com.example.accountbook.util.Formatters

@Composable
internal fun AddAccountDialog(
    onDismiss: () -> Unit,
    onConfirmCustom: (String) -> Unit,
    /** 落库失败提示（如同名父账户）：弹窗内就地显示，见 [DialogErrorText] */
    errorText: String? = null
) {
    var customName by remember { mutableStateOf("") }
    var missingText by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加账户") },
        text = {
            DialogScrollColumn(errorBanner = missingText ?: errorText) {
                Text(
                    text = "自定义父账户：",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it; missingText = null },
                    trailingIcon = clearInputTrailingIcon(customName) { customName = ""; missingText = null },
                    label = { Text("父账户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确定",
                onClick = {
                    if (customName.trim().isEmpty()) {
                        missingText = "请填写：名称"
                    } else {
                        onConfirmCustom(customName)
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(
                text = "取消",
                onClick = onDismiss,
                style = AppButtonStyle.OUTLINED
            )
        }
    )
}

/**
 * 图标与颜色选择器：只从**已激活子账户行**的图标入口弹出——批次 19 起父账户标题行
 * （`ParentAccountHeaderItem`）已无图标 / 颜色入口（见 `ui/AGENTS.md` 的账户地图），
 * 因此它不再是「父子账户都开放」；选中后点击确认才持久化保存。
 *
 * 2026-09-24 批次 18 R3 / D8：新增颜色区；子账户颜色独立落库
 * （新建子账户仍继承父色作为默认值，见 [AccountViewModel.addSubAccount]）。
 * 只改展示用的 icon / colorHex，**不动 DB、不动备份**。
 */
@Composable
internal fun IconPickerDialog(
    currentIcon: String,
    currentColor: String,
    onDismiss: () -> Unit,
    onConfirm: (icon: String, colorHex: String) -> Unit,
    /** 落库失败提示（如账户已被删除）：弹窗内就地显示，见 [DialogErrorText] */
    errorText: String? = null
) {
    var selectedIcon by remember { mutableStateOf(currentIcon) }
    var selectedColor by remember { mutableStateOf(currentColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择图标与颜色") },
        text = {
            Column {
                // 落库失败就地提示（与同文件其余四个弹窗同一约定），失败时弹窗保持打开
                DialogErrorText(errorText)
                // 颜色区 / 图标网格：2026-09-24 批次 20 R3 抽到 ui/components/IconPicker.kt 与分类编辑弹窗共用。
                // 这里用默认参数 = 改造前账户侧原样（4 列网格、primaryContainer 选中态、32dp 圆形 + 3dp 描边）
                Text("颜色", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(6.dp))
                ColorPaletteRow(
                    colors = DefaultAccounts.presetColors,
                    selectedColor = selectedColor,
                    onSelect = { selectedColor = it }
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text("图标", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(6.dp))
                IconChoiceGrid(
                    icons = ACCOUNT_ICON_CHOICES,
                    imageVector = ::accountImageVector,
                    selectedKey = selectedIcon,
                    onSelect = { selectedIcon = it }
                )
            }
        },
        confirmButton = {
            AppCapsuleButton(text = "确认", onClick = { onConfirm(selectedIcon, selectedColor) })
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}

/**
 * 添加子账户：名称 + 性质（资产 / 信用 / 储蓄）+ 初始待还（仅信用）+ 信用额度（仅信用）。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：出账日 / 还款日 / 信用类型（信贷 / 分期）/
 * 默认期数随信贷周期与分期功能整体下线，不再出现在本弹窗。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddSubAccountDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, kind: AccountKind, initialBalance: Long?, creditLimit: Long?) -> Unit,
    /** 落库失败提示（如同名子账户、父级已删除）：弹窗内就地显示，见 [DialogErrorText] */
    errorText: String? = null
) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(AccountKind.ASSET) }
    var initialBalanceText by remember { mutableStateOf("") }
    // 信用额度（B3，仅信用账户；留空 = 不设置，界面不显示额度行）
    var creditLimitText by remember { mutableStateOf("") }
    var missingText by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "添加子账户",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            DialogScrollColumn(errorBanner = missingText ?: errorText) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    trailingIcon = clearInputTrailingIcon(name) { name = "" },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                // 2026-09-12 需求（说明文字改为圆框叹号）：三种性质的差异收进气泡
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "性质", style = MaterialTheme.typography.bodyMedium)
                    InfoHint(
                        lines = listOf(
                            "资产：随记账变动，支出扣减、收入增加",
                            "信用：显示待还金额，不计入总余额",
                            "储蓄：余额手动维护"
                        ),
                        contentDescription = "账户性质说明",
                        dialogDepth = 1    // 所在弹窗是一级 → 本说明弹窗为二级（遮罩加深、卡片半透明）
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AccountKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = { kind = option },
                            // 名称唯一来源 = AccountKind.displayName（与 AccountCards.kt 同口径），
                            // 不再各自重造一份 when；新增账户性质时两个弹窗自动跟随
                            label = { Text(option.displayName) }
                        )
                    }
                }
                if (kind == AccountKind.CREDIT) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = initialBalanceText,
                        // 与余额弹窗同一套输入清洗，避免出现 1.2.3 之类的非法金额
                        onValueChange = { initialBalanceText = Formatters.sanitizeAmountInput(it) },
                        trailingIcon = clearInputTrailingIcon(initialBalanceText) { initialBalanceText = Formatters.sanitizeAmountInput("") },
                        label = { Text("初始待还金额（元）") },
                        // 与其他金额输入框一致：选中 / 输入时占位提示消失
                        placeholder = { Text("0.00") },
                        prefix = { Text("¥") },
                        supportingText = { Text("可选，留空视为 0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    // 信用额度（2026-09-13 B3）：只是展示基准，不参与任何账目计算，也不拦截超额
                    OutlinedTextField(
                        value = creditLimitText,
                        onValueChange = { creditLimitText = Formatters.sanitizeAmountInput(it) },
                        trailingIcon = clearInputTrailingIcon(creditLimitText) { creditLimitText = Formatters.sanitizeAmountInput("") },
                        label = { Text("信用额度（元）") },
                        placeholder = { Text("0.00") },
                        prefix = { Text("¥") },
                        supportingText = { Text("可选，只用于显示「可用额度」，不影响任何金额计算") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "添加",
                onClick = {
                    val missing = mutableListOf<String>()
                    if (name.trim().isEmpty()) missing += "名称"
                    if (kind == AccountKind.CREDIT) {
                        val bal = initialBalanceText.trim()
                        if (bal.isNotEmpty() && Formatters.parseAmountToFen(bal) == null) missing += "初始待还金额格式"
                        val limit = creditLimitText.trim()
                        if (limit.isNotEmpty() && Formatters.parseAmountToFen(limit) == null) missing += "信用额度格式"
                    }
                    if (missing.isNotEmpty()) {
                        missingText = "请填写：${missing.joinToString("、")}"
                    } else {
                        val trimmed = name.trim()
                        val initialBalance = initialBalanceText.trim().takeIf { it.isNotEmpty() }
                            ?.let { Formatters.parseAmountToFen(it) }
                        // 非信用账户一律不带额度（与编辑弹窗同一口径：改成非信用就清空）
                        val creditLimit = if (kind == AccountKind.CREDIT) {
                            creditLimitText.trim().takeIf { it.isNotEmpty() }
                                ?.let { Formatters.parseAmountToFen(it) }
                        } else {
                            null
                        }
                        onConfirm(trimmed, kind, initialBalance, creditLimit)
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(
                text = "取消",
                onClick = onDismiss,
                style = AppButtonStyle.OUTLINED
            )
        }
    )
}

/** 删除账户确认弹窗（父级会连带子账户）；账户页与「账户管理」页共用 */
@Composable
internal fun DeleteAccountConfirmDialog(
    account: Account,
    childCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除账户") },
        text = {
            if (account.parentId == null) {
                Text("将删除「${account.name}」及其 $childCount 个子账户，相关账单将不再关联账户。")
            } else {
                Text("删除后「${account.name}」的账单将不再关联账户。")
            }
        },
        confirmButton = {
            AppCapsuleButton(text = "删除", onClick = onConfirm, isDanger = true)
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}

/** 重命名父账户（所有父级均可改）；账户页与「账户管理」页共用 */
@Composable
internal fun RenameParentDialog(
    account: Account,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    /** 落库失败提示：弹窗内就地显示，见 [DialogErrorText] */
    errorText: String? = null
) {
    var name by remember(account.id) { mutableStateOf(account.name) }
    var missingText by remember(account.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名账户") },
        text = {
            DialogScrollColumn(errorBanner = missingText ?: errorText) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; missingText = null },
                    trailingIcon = clearInputTrailingIcon(name) { name = ""; missingText = null },
                    label = { Text("账户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确定",
                onClick = {
                    if (name.trim().isEmpty()) {
                        missingText = "请填写：名称"
                    } else {
                        onConfirm(name)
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
 * 编辑子账户：名称 + 性质 + 信用额度（仅信用）。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：信用类型（信贷 / 分期）与默认期数随分期功能下线；
 * 改成非信用性质时提交的 creditLimit 恒为 null（ViewModel 一并清空）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditSubAccountDialog(
    account: Account,
    onDismiss: () -> Unit,
    onConfirm: (name: String, kind: AccountKind, creditLimit: Long?) -> Unit,
    /** 落库失败提示（如同名子账户）：弹窗内就地显示，见 [DialogErrorText] */
    errorText: String? = null
) {
    var name by remember(account.id) { mutableStateOf(account.name) }
    var kind by remember(account.id) { mutableStateOf(account.kind) }
    // 信用额度（B3）：预填当前值，清空 = 取消额度设置
    var creditLimitText by remember(account.id) {
        mutableStateOf(account.creditLimit?.let(Formatters::formatAmountForInput).orEmpty())
    }
    var missingText by remember(account.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "编辑子账户",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            DialogScrollColumn(errorBanner = missingText ?: errorText) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    trailingIcon = clearInputTrailingIcon(name) { name = "" },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                // 2026-09-12 需求（说明文字改为圆框叹号）：三种性质的差异收进气泡
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "性质", style = MaterialTheme.typography.bodyMedium)
                    InfoHint(
                        lines = listOf(
                            "资产：随记账变动，支出扣减、收入增加",
                            "信用：显示待还金额，不计入总余额",
                            "储蓄：余额手动维护"
                        ),
                        contentDescription = "账户性质说明",
                        dialogDepth = 1    // 所在弹窗是一级 → 本说明弹窗为二级（遮罩加深、卡片半透明）
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AccountKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = { kind = option },
                            // 名称唯一来源 = AccountKind.displayName（与 AccountCards.kt 同口径），
                            // 不再各自重造一份 when；新增账户性质时两个弹窗自动跟随
                            label = { Text(option.displayName) }
                        )
                    }
                }
                if (kind == AccountKind.CREDIT) {
                    Spacer(modifier = Modifier.height(12.dp))
                    // 信用额度（2026-09-13 B3）：清空 = 取消额度设置（界面不再显示额度行）
                    OutlinedTextField(
                        value = creditLimitText,
                        onValueChange = { creditLimitText = Formatters.sanitizeAmountInput(it) },
                        trailingIcon = clearInputTrailingIcon(creditLimitText) { creditLimitText = Formatters.sanitizeAmountInput("") },
                        label = { Text("信用额度（元）") },
                        placeholder = { Text("0.00") },
                        prefix = { Text("¥") },
                        supportingText = { Text("只用于显示「可用额度」，不影响任何金额计算") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "保存",
                onClick = {
                    val missing = mutableListOf<String>()
                    if (name.trim().isEmpty()) missing += "名称"
                    if (kind == AccountKind.CREDIT) {
                        val limit = creditLimitText.trim()
                        if (limit.isNotEmpty() && Formatters.parseAmountToFen(limit) == null) missing += "信用额度格式"
                    }
                    if (missing.isNotEmpty()) {
                        missingText = "请填写：${missing.joinToString("、")}"
                    } else {
                        val trimmed = name.trim()
                        // 非信用账户一律不带额度：改成非信用就清空
                        val creditLimit = if (kind == AccountKind.CREDIT) {
                            creditLimitText.trim().takeIf { it.isNotEmpty() }
                                ?.let { Formatters.parseAmountToFen(it) }
                        } else {
                            null
                        }
                        onConfirm(trimmed, kind, creditLimit)
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}
