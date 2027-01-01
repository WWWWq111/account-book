package com.example.accountbook.ui.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeNestedScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.matchesRecordType
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.ContentChip
import com.example.accountbook.ui.components.AccountChip
import com.example.accountbook.ui.components.CategoryChip
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.ui.components.ClearInputButton
import com.example.accountbook.ui.components.clearInputTrailingIcon
import com.example.accountbook.ui.account.RepayAmountShortcuts
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecordScreen(
    container: AppContainer,
    recordId: Long,
    onDone: () -> Unit,
    onManageCategories: (RecordType) -> Unit,
    /** 进入「编辑账户」页（2026-09-24 批次 17 R5）：显示 / 隐藏 + 拖动排序，三种记账模式共用 */
    onEditAccounts: () -> Unit = {},
    /** 待确认账单编辑（2026-10-06 批次 24 / R6）：非空时本页只读写 pending_bills，绝不入账 */
    pendingBillId: Long? = null,
    /** 暂存账单编辑（2026-12-03 批次 39 / R5）：非空时本页从 suspended_bills 装载，保存即转正 */
    suspendedBillId: Long? = null,
    /** 新建账单的预填日期（账单页点分组日期标题进入时传入）；null = 今天，时间始终取当前时间 */
    initialDate: LocalDate? = null
) {
    val viewModel: RecordViewModel = viewModel(
        factory = if (suspendedBillId != null) {
            RecordViewModel.suspendedBillFactory(suspendedBillId)
        } else if (pendingBillId != null) {
            RecordViewModel.pendingBillFactory(pendingBillId)
        } else {
            RecordViewModel.factory(recordId, initialDate)
        }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 保存中（单飞）：提交期间禁用保存按钮，避免连点产生两条账单
    val isSaving by viewModel.saving.collectAsStateWithLifecycle()
    // 金额为空/非法/0 时按钮置灰，同时给出明确原因（2026-09-11 排查修复：此前只有灰按钮、没有解释）
    val amountInvalid = Formatters.parseAmountToFen(state.amountText)?.let { it <= 0L } ?: true
    val toast = LocalAppToast.current

    LaunchedEffect(state.errorMessage) {
        val message = state.errorMessage ?: return@LaunchedEffect
        // 暂存账单：失败原因已在页面顶部就地更新（红色「待解决问题」），再弹 toast 会盖住底部保存按钮
        if (!state.isSuspendedBill) toast?.show(message, ToastSeverity.ERROR)
        viewModel.consumeError()
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    /** 新建标签弹窗（2026-10-17 批次 29 / R2 二期） */
    var showCreateTag by remember { mutableStateOf(false) }
    /** 标签管理弹窗（R2 二期）：改名 / 删除 */
    var showTagManager by remember { mutableStateOf(false) }

    if (showDatePicker) {
        val initialMillis = state.recordTime.toLocalDate()
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                AppCapsuleButton(
                    text = "确定",
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            viewModel.setRecordTime(date.atTime(state.recordTime.toLocalTime()))
                        }
                        showDatePicker = false
                    }
                )
            },
            dismissButton = {
                AppCapsuleButton(text = "取消", onClick = { showDatePicker = false }, style = AppButtonStyle.OUTLINED)
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timeState = rememberTimePickerState(
            initialHour = state.recordTime.hour,
            initialMinute = state.recordTime.minute,
            is24Hour = true
        )
        // material3 1.3.x 无 TimePickerDialog（1.4.0 才加入），用 AlertDialog 包装 TimePicker
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("选择时间") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                AppCapsuleButton(
                    text = "确定",
                    onClick = {
                        viewModel.setRecordTime(
                            state.recordTime.toLocalDate().atTime(LocalTime.of(timeState.hour, timeState.minute))
                        )
                        showTimePicker = false
                    }
                )
            },
            dismissButton = {
                AppCapsuleButton(text = "取消", onClick = { showTimePicker = false }, style = AppButtonStyle.OUTLINED)
            }
        )
    }

    if (showCreateTag) {
        CreateTagDialog(
            onCreate = { name, report -> viewModel.createTag(name, report) },
            onDismiss = { showCreateTag = false }
        )
    }

    if (showTagManager) {
        TagManagerDialog(
            tags = state.allTags,
            onRename = { tag, name, report -> viewModel.renameTag(tag, name, report) },
            onDelete = { tag, report -> viewModel.deleteTag(tag, report) },
            onDismiss = { showTagManager = false }
        )
    }

    // 分类按当前记账类型过滤：支出 = EXPENSE + GENERAL，收入 = INCOME + GENERAL
    val visibleCategories = state.categories.filter { it.matchesRecordType(state.recordType) }
    // 返回顶部（2026-09-13 需求）：表单超一屏时出现，位于右下角（本页没有悬浮按钮，固定在 padding 16dp 处）
    val scrollState = rememberScrollState()
    val showScrollToTop by rememberScrollToTopVisible(scrollState)
    val scrollScope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
        ) {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                state.isSuspendedBill -> "暂存账单"
                                state.isPendingBill -> "待确认账单"
                                state.isTransferBill -> "编辑转账"
                                state.isEditing -> "编辑账单"
                                else -> "记一笔"
                            }
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        // 类型切换：支出 / 收入 / 转账，默认支出（转账记录的编辑不允许改类型）
                        RecordTypeSwitch(
                            selected = state.recordType,
                            enabled = !state.isTransferBill,
                            transferEnabled = !state.isEditing || state.isTransferBill,
                            onSelect = viewModel::setRecordType
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .imePadding()
                .imeNestedScroll()
                .padding(horizontal = 16.dp)
        ) {
            // 待确认账单标识（2026-10-06 批次 24 / R6）：必须可见，避免用户误以为已入账
            if (state.isPendingBill) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "待确认账单（尚未入账）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    InfoHint(
                        lines = listOf(
                            "这里的「保存」只改草稿：**不会写入账单、也不会改任何账户余额**",
                            "改完返回「待确认账单」弹窗，点「确认添加」才真正入账"
                        ),
                        contentDescription = "待确认账单说明"
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // 暂存账单标识（2026-12-03 批次 39 / R5）：必须可见，并写清「为什么还没入账」
            if (state.isSuspendedBill) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        val reason = state.suspendedReason
                        // 2026-12-06：正文只留「待解决问题：原因」；为什么原因可能过期、保存会重新校验、
                        // 暂存不计入统计，都收进叹号（本页是页面 → 说明弹窗为一级，不传 dialogDepth）
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "暂存账单（尚未入账）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            if (!reason.isNullOrBlank()) {
                                Spacer(modifier = Modifier.width(4.dp))
                                InfoHint(
                                    lines = listOf(
                                        "「待解决问题」是**入账当时**的失败原因，余额 / 账户状态 / 分类变动后可能已过期",
                                        "点「转为正式账单」会按**最新余额重新校验**：通过即转正并联动账户余额，不通过则继续暂存、原因就地更新",
                                        "暂存账单**不计入**余额、统计、预算与报表"
                                    ),
                                    contentDescription = "暂存账单说明"
                                )
                            }
                        }
                        if (!reason.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "待解决问题：$reason",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // 分类选择（转账模式改选转入账户：转账不计收支、无分类）
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.isTransfer) "转入账户" else "分类",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                if (!state.isTransfer) {
                    IconButton(onClick = { onManageCategories(state.recordType) }) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "管理分类"
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (state.isTransfer) {
                if (state.toAccountOptions.isEmpty()) {
                    Text(
                        text = "暂无可转入账户，请到「账户」页设置余额",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.toAccountOptions.forEach { option ->
                            AccountChip(
                                account = option.account,
                                label = option.label,
                                selected = state.toAccountId == option.account.id,
                                mode = state.iconDisplayMode,
                                onClick = { viewModel.setToAccount(option.account.id) }
                            )
                        }
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    visibleCategories.forEach { category ->
                        CategoryChip(
                            category = category,
                            selected = state.categoryId == category.id,
                            // 批次 18 R2-3：记账页分类 chip 同样受三态控制（数据通路已有，无需改 ViewModel）
                            mode = state.iconDisplayMode,
                            onClick = { viewModel.setCategory(category.id) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 日期与时间（按钮宽度跟随文字，不拉满整行）
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppCapsuleButton(
                    text = Formatters.formatDate(state.recordTime.toLocalDate()),
                    onClick = { showDatePicker = true },
                    style = AppButtonStyle.OUTLINED
                )
                AppCapsuleButton(
                    text = String.format("%02d:%02d", state.recordTime.hour, state.recordTime.minute),
                    onClick = { showTimePicker = true },
                    style = AppButtonStyle.OUTLINED
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 账户（子账户，父级·子级）；转账模式下即「转出账户」。
            // 「编辑账户」入口三种模式都有（与「管理分类」只在非转账模式出现不同）：转账也有转出 / 转入选择。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.isTransfer) "转出账户" else "账户",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onEditAccounts) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "编辑账户"
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (state.accountOptions.isEmpty()) {
                Text(
                    text = "暂无可用账户，请到「账户」页设置余额或在这里的「编辑账户」中恢复显示",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.accountOptions.forEach { option ->
                        AccountChip(
                            account = option.account,
                            label = option.label,
                            selected = state.accountId == option.account.id,
                            mode = state.iconDisplayMode,
                            onClick = { viewModel.setAccount(option.account.id) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 转账记录说明（2026-09-12 需求：说明文字改为圆框叹号）
            // 分期付款整段 UI 已随 2026-09-23 批次 17「信用彻底简化」下线
            if (state.isTransferBill) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "转账记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    InfoHint(
                        lines = listOf(
                            "可修改转出 / 转入账户、金额、日期与备注",
                            "改日期会改变该笔转账所属的账单周期",
                            "账户余额不变"
                        ),
                        contentDescription = "转账记录说明"
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 转账到信用账户即还款：按该账户当前待还提供 1/4、1/2、全部 快捷填充
            val transferTarget = state.toAccountOptions
                .firstOrNull { it.account.id == state.toAccountId }
                ?.account
            if (state.isTransfer && transferTarget?.isCredit == true && (transferTarget.balance ?: 0L) > 0L) {
                RepayAmountShortcuts(
                    due = transferTarget.balance ?: 0L,
                    onPick = { viewModel.setAmountFen(it) }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            // 金额输入（label 与备注框一致：聚焦时提示文字上浮到左上角）
            // X 用 Box 浮在右侧而不是 trailingIcon：trailingIcon 会把居中的金额整体挤偏（R6 验收）
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = state.amountText,
                    isError = amountInvalid,
                    supportingText = if (amountInvalid) {
                        { Text("请填写大于 0 的金额") }
                    } else {
                        null
                    },
                    onValueChange = viewModel::setAmountText,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("金额（元）") },
                    placeholder = { Text("0.00", textAlign = TextAlign.Center) },
                    prefix = { Text("¥", style = MaterialTheme.typography.headlineMedium) },
                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.Bold
                    ),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                if (state.amountText.isNotEmpty()) {
                    ClearInputButton(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 4.dp),
                        onClear = { viewModel.setAmountText("") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 备注
            OutlinedTextField(
                value = state.remark,
                onValueChange = viewModel::setRemark,
                trailingIcon = clearInputTrailingIcon(state.remark) { viewModel.setRemark("") },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("备注（可选）") },
                singleLine = true
            )

            // 商家→分类建议（2026-11-27 批次 37 / A2）：只提示，点「采用」才改分类；
            // 文案要说清依据（同一备注的历史记录），否则用户不知道为什么被建议
            state.categorySuggestion?.let { suggestion ->
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "上次「" + suggestion.merchant + "」记在「" + suggestion.categoryName +
                            "」（" + suggestion.count + " 次）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::adoptCategorySuggestion) {
                        Text("采用")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 标签（2026-10-17 批次 29 / R2 二期）：自定义维度，可多选、可以为空，
            // 不参与 canSave（与分类不同，标签不是必填项）
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 全局规范：标题不带括号解释（「可选」由标签区的说明承担）
                Text("标签", style = MaterialTheme.typography.bodyMedium)
                if (state.allTags.isNotEmpty()) {
                    // 管理入口（R2 二期）：改名 / 删除都收进一级弹窗，页面上只留一个图标
                    IconButton(onClick = { showTagManager = true }) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "管理标签",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.allTags.forEach { tag ->
                    ContentChip(
                        selected = tag.id in state.tagIds,
                        onClick = { viewModel.toggleTag(tag.id) },
                        accentColor = MaterialTheme.colorScheme.primary,
                        text = tag.name
                    )
                }
                // 「新建标签」是动作不是标签：不参与选中态，恒文字
                ContentChip(
                    selected = false,
                    onClick = { showCreateTag = true },
                    accentColor = MaterialTheme.colorScheme.primary,
                    text = if (state.allTags.isEmpty()) "新建标签" else "＋ 新建标签"
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    viewModel.save { message ->
                        // 2026-09-11 需求：提示文案由 ViewModel 按「实际改动的字段」生成
                        // （如「已更新账单分类」「已更新账单金额与分类」；时间后缀只在时间改过时出现）。
                        // message 为 null = 编辑时没有任何修改 → 不写库、不提示，直接关闭。
                        if (message != null) toast?.showOrIgnore(message, ToastSeverity.SUCCESS)
                        onDone()
                    }
                },
                enabled = state.canSave && !isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                // 待确认账单的「保存」不是入账：按钮文案必须与记账页区分开（2026-10-06 批次 25）
                Text(
                    text = when {
                        state.isSuspendedBill -> "转为正式账单"
                        state.isPendingBill -> "保存修改"
                        else -> "保存"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }

            // 末尾留白 ≥ 悬浮按钮带（16–56dp）+ 间距：滚到底时「保存」不被回到顶部按钮压住
            Spacer(modifier = Modifier.height(88.dp))
            }
        }

        ScrollToTopButton(
            visible = showScrollToTop,
            onClick = { scrollScope.launch { scrollState.animateScrollTo(0) } },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordTypeSwitch(
    selected: RecordType,
    enabled: Boolean,
    onSelect: (RecordType) -> Unit,
    /** 转账档是否可选：编辑一笔普通账单时不可切成转账（那会变成「新建一笔转账」而不是改类型） */
    transferEnabled: Boolean = true
) {
    // 三档互斥单点按钮（支出 / 收入 / 转账，v5.3.0；2026-09-11 起文字下方补圆点单选指示）：
    // 文字样式沿用原收支开关——当前选中一侧用语义色（支出红 / 收入绿 / 转账中性）+ 加粗，其余弱化；
    // 圆点让「三选一」的互斥关系一眼可见（此前只有颜色与字重差异，截图或弱色觉下不易分辨）。
    // 语义：整行 `selectableGroup()` + 每档 `selectable(role = Role.RadioButton)`，
    // 让 TalkBack 朗读「单选按钮 已选中」，而不是三段互不相关的可点文字。
    // 整档最小高度 48dp（AGENTS 触摸目标约定），圆点与文字同轴居中。
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.selectableGroup()
    ) {
        RecordType.entries.forEach { type ->
            val isSelected = selected == type
            val clickable = enabled && !isSelected && (type != RecordType.TRANSFER || transferEnabled)
            val tint = when {
                isSelected -> type.semanticColor()
                !clickable -> MaterialTheme.colorScheme.outlineVariant
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .selectable(
                        selected = isSelected,
                        enabled = clickable,
                        role = Role.RadioButton,
                        onClick = { onSelect(type) }
                    )
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text(
                    text = type.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tint,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                )
                Spacer(modifier = Modifier.height(4.dp))
                // 圆点：选中填该档语义色，未选中（含禁用档）填弱化灰
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(tint)
                )
            }
        }
    }
}

/** 记账类型语义色：支出红、收入绿、转账中性（不计收支） */
@Composable
private fun RecordType.semanticColor() = when (this) {
    RecordType.EXPENSE -> appExpenseColor()
    RecordType.INCOME -> appIncomeColor()
    RecordType.TRANSFER -> MaterialTheme.colorScheme.onSurface
}

