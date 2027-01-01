package com.example.accountbook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.example.accountbook.data.preferences.FeatureToggles
import com.example.accountbook.data.preferences.toFeatureToggles
import com.example.accountbook.data.preferences.UserPreferences
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.ConfirmActionDialog
import com.example.accountbook.ui.components.ConfirmLine
import com.example.accountbook.ui.components.ConfirmMark
import com.example.accountbook.ui.components.ConfirmSymbol
import com.example.accountbook.ui.components.DialogScrollColumn

@Composable
/**
 * 功能开关弹窗（2026-09-13 需求）：把「到期提醒」「可用额度」这类**可选显示功能**开关统一收进来。
 *
 * 为什么收进弹窗：设置页每加一个开关就要多占一块版面，而这类开关既不影响账目也不常改；
 * 收进来后设置页只留一个入口，用户不看也不会被满屏开关挤掉真正重要的数据管理入口。
 * 弹窗由页面打开、屏幕上只有它一层 → 一级弹窗（系统 AlertDialog，遮罩与卡片用平台默认，零布局风险）。
 *
 * **草稿态 + 确认才生效（2026-09-13 用户追加）**：弹窗里的开关/选项只改本地草稿，点「确认」才写库；
 * 点「取消」或点弹窗外部直接丢弃（下一次打开显示的是已保存的值）。确认时先走应用现有的**强制提醒弹窗**
 * （`ConfirmActionDialog`，二级弹窗）逐条列出改动，再点一次才真正落库——开关虽不改金额，但「关掉到期提醒」
 * 这类改动是用户看不见后果的，多一次确认能避免误触；取消提醒弹窗则回到本弹窗、草稿不丢。
 */
internal fun FeatureTogglesDialog(
    preferences: UserPreferences,
    /** 确认并落库（只有在用户过了提醒弹窗之后才会被调用） */
    onConfirm: (FeatureToggles) -> Unit,
    onDismiss: () -> Unit
) {
    // 草稿态：初值取当前已保存的设置，用户在本弹窗里的所有改动都只落在这里（一个状态对象，不是三个散变量）
    var draft by remember { mutableStateOf(preferences.toFeatureToggles()) }
    /** 待确认的改动清单（null = 没有待确认的提醒弹窗） */
    var pendingChanges by remember { mutableStateOf<List<ToggleChange>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("功能开关") },
        text = {
            DialogScrollColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // 到期提醒（2026-09-13 第三批 A4）：应用内提示条，无权限、无后台任务
                ToggleRow(
                    title = "到期提醒",
                    checked = draft.dueReminderEnabled,
                    onCheckedChange = { draft = draft.copy(dueReminderEnabled = it) },
                    hintLines = listOf("首页与账户页顶部显示目标提醒提示条"),
                    hintDescription = "到期提醒说明"
                )

                HorizontalDivider()

                // 可用额度（2026-09-13 B3 追加需求）：与到期提醒同一套「用户自己决定开不开」
                ToggleRow(
                    title = "可用额度",
                    checked = draft.creditLimitEnabled,
                    onCheckedChange = { draft = draft.copy(creditLimitEnabled = it) },
                    hintLines = listOf("信用账户显示「可用额度 ¥X / ¥Y」；额度在新增或编辑信用子账户时填写"),
                    hintDescription = "可用额度说明"
                )
                HorizontalDivider()

                // 通知栏记账（2026-10-06 批次 24；2026-10-06 追加：开关由设置页移进本弹窗）：
                // 与其它开关同一套「草稿 + 确认才生效」；真正的系统权限在设置页「管理权限」里逐项引导
                ToggleRow(
                    title = "通知栏记账",
                    checked = draft.notificationBillEnabled,
                    onCheckedChange = { draft = draft.copy(notificationBillEnabled = it) },
                    hintLines = listOf(
                        "从微信 / 支付宝 / 云闪付等通知里解析账单，先存成「待确认账单」，打开应用时确认后才入账",
                        "默认关；开启后还需你到系统设置里授予「通知使用权」，再到设置页「管理权限」里确认后台限制，否则收不到通知"
                    ),
                    hintDescription = "通知栏记账说明"
                )
                if (draft.notificationBillEnabled) {
                    ToggleRow(
                        title = "排除清单",
                        checked = draft.notificationExclusionEnabled,
                        onCheckedChange = { draft = draft.copy(notificationExclusionEnabled = it) },
                        hintLines = listOf(
                            "待确认账单里可以对营销 / 推广这类「带金额但不是账单」的通知点「排除」，确认后写入排除清单",
                            "被排除的「同来源 + 同模板」通知以后不再识别为账单；默认关。开启后设置页「通知栏记账」会出现「排除清单」入口"
                        ),
                        hintDescription = "排除清单说明"
                    )
                }

                HorizontalDivider()

                // 目标（2026-09-16 需求 2）：文本目标 / 储蓄目标 / 消费上限
                ToggleRow(
                    title = "目标",
                    checked = draft.goalEnabled,
                    onCheckedChange = { draft = draft.copy(goalEnabled = it) },
                    hintLines = listOf("首页「我的目标」卡片与目标管理入口；可记文本目标、储蓄目标与消费上限"),
                    hintDescription = "目标开关说明"
                )
                if (draft.goalEnabled) {
                    ToggleRow(
                        title = "启动时展示目标概览",
                        checked = draft.goalLaunchSummaryEnabled,
                        onCheckedChange = { draft = draft.copy(goalLaunchSummaryEnabled = it) },
                        hintLines = listOf("冷启动后每天第一次展示一次目标进度概览（只含勾选「参与概览」的目标）"),
                        hintDescription = "启动概览说明"
                    )
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确认",
                onClick = {
                    val changes = featureToggleChanges(preferences = preferences, draft = draft)
                    // 没有改动：按 D7 口径静默关闭，不写库、不提示、也不弹提醒
                    if (changes.isEmpty()) {
                        onDismiss()
                    } else {
                        pendingChanges = changes
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )

    // 强制提醒弹窗（独立子组件）：二级弹窗，取消即回到本弹窗、草稿不丢
    pendingChanges?.let { changes ->
        FeatureToggleConfirmDialog(
            changes = changes,
            preferences = preferences,
            draft = draft,
            onConfirm = {
                pendingChanges = null
                onConfirm(draft)
            },
            onDismiss = {
                pendingChanges = null
            }
        )
    }
}


/**
 * 功能开关的强制提醒弹窗（从本弹窗里触发的二级弹窗）——单独成一个组件，
 * 让「开关 UI + 草稿」与「改动清单确认」各自只有一个改动理由。
 */
@Composable
private fun FeatureToggleConfirmDialog(
    changes: List<ToggleChange>,
    preferences: UserPreferences,
    draft: FeatureToggles,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ConfirmActionDialog(
        title = "确认修改功能开关",
        // 每条改动都作为「改后状态」传给组件：由它着色并加 ✓/✕（2026-09-13 用户要求，所有强制确认弹窗统一）
        results = changes.map { it.toConfirmLine() },
        lines = featureToggleConfirmLines(changes, preferences, draft),
        confirmText = "确认修改",
        dialogDepth = 1,
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}

/**
 * 功能开关的一条改动。
 *
 * @param enabledAfter 改后是否处于「开启」态：true = 开启（界面打 ✓ + 主题色）、false = 关闭
 *   （界面打 ✕ + 警示色）。2026-11-27 批次 37 / B6 起本组只剩开关（图标显示三态已独立成弹窗），
 *   因此不再有「非开关项」的 null 分支。
 */
internal data class ToggleChange(
    val label: String,
    val from: String,
    val to: String,
    val enabledAfter: Boolean
)

/**
 * 本次确认会改动哪些设置（**纯函数**，顺带被单测钉住）。
 *
 * 返回空列表 = 用户什么都没改：调用方据此静默关闭弹窗（与 D7「未改动不提示」同一口径）。
 * 2026-09-24 复核：原先的「到期提醒提前天数」行随「提前 N 天」链路整体删除。
 *
 * 每条都带上**改后的状态**（`enabledAfter`），提醒弹窗据此把「关闭 / 开启」单独着色并加符号，
 * 用户一眼能看出点下去会把哪个开关变成什么（2026-09-13 用户要求）。
 */
internal fun featureToggleChanges(
    preferences: UserPreferences,
    draft: FeatureToggles
): List<ToggleChange> = buildList {
    if (draft.dueReminderEnabled != preferences.dueReminderEnabled) {
        add(
            ToggleChange(
                label = "到期提醒",
                from = if (preferences.dueReminderEnabled) "已开启" else "已关闭",
                to = if (draft.dueReminderEnabled) "开启" else "关闭",
                enabledAfter = draft.dueReminderEnabled
            )
        )
    }
    if (draft.creditLimitEnabled != preferences.creditLimitEnabled) {
        add(
            ToggleChange(
                label = "可用额度",
                from = if (preferences.creditLimitEnabled) "已开启" else "已关闭",
                to = if (draft.creditLimitEnabled) "开启" else "关闭",
                enabledAfter = draft.creditLimitEnabled
            )
        )
    }
    if (draft.goalEnabled != preferences.goalEnabled) {
        add(
            ToggleChange(
                label = "目标",
                from = if (preferences.goalEnabled) "已开启" else "已关闭",
                to = if (draft.goalEnabled) "开启" else "关闭",
                enabledAfter = draft.goalEnabled
            )
        )
    }
    if (draft.notificationBillEnabled != preferences.notificationBillEnabled) {
        add(
            ToggleChange(
                label = "通知栏记账",
                from = if (preferences.notificationBillEnabled) "已开启" else "已关闭",
                to = if (draft.notificationBillEnabled) "开启" else "关闭",
                enabledAfter = draft.notificationBillEnabled
            )
        )
    }
    // 排除清单是「通知栏记账」的子开关：父开关开启时才比较（与下面的启动概览同一口径）
    if (draft.notificationBillEnabled &&
        draft.notificationExclusionEnabled != preferences.notificationExclusionEnabled
    ) {
        add(
            ToggleChange(
                label = "排除清单",
                from = if (preferences.notificationExclusionEnabled) "已开启" else "已关闭",
                to = if (draft.notificationExclusionEnabled) "开启" else "关闭",
                enabledAfter = draft.notificationExclusionEnabled
            )
        )
    }
    // 启动概览只有目标功能开启时才有意义（嵌套开关只在父开关开启时比较）
    if (draft.goalEnabled && draft.goalLaunchSummaryEnabled != preferences.goalLaunchSummaryEnabled) {
        add(
            ToggleChange(
                label = "启动时展示目标概览",
                from = if (preferences.goalLaunchSummaryEnabled) "已开启" else "已关闭",
                to = if (draft.goalLaunchSummaryEnabled) "开启" else "关闭",
                enabledAfter = draft.goalLaunchSummaryEnabled
            )
        )
    }
}

/**
 * 强制提醒弹窗的正文（**纯函数**）。
 *
 * 2026-11-27 批次 37 / B6：父开关被关掉时，追加一行说明「子项随之停用」——
 * 子项本来就是父项的子功能（排除清单只在通知栏记账开启时才有意义，启动概览只在目标开启时才有意义），
 * 关父项后子项的状态不再生效，必须在确认前讲清楚，不能让用户以为子项还在跑。
 */
internal fun featureToggleConfirmLines(
    changes: List<ToggleChange>,
    preferences: UserPreferences,
    draft: FeatureToggles
): List<String> = buildList {
    // 判定用「改前 或 改后」子项为开：同一份草稿里刚把子项打开、又把父项关掉时，子项同样不会生效，
    // 这种情况更要说清楚（2026-11-27 批次 37 / B6 模拟器验收发现：只看改前会漏提示）
    if (preferences.notificationBillEnabled && !draft.notificationBillEnabled &&
        (preferences.notificationExclusionEnabled || draft.notificationExclusionEnabled)
    ) {
        add("「通知栏记账」关闭后，子项「排除清单」随之停用；清单内容保留，重新开启后继续生效")
    }
    if (preferences.goalEnabled && !draft.goalEnabled &&
        (preferences.goalLaunchSummaryEnabled || draft.goalLaunchSummaryEnabled)
    ) {
        add("「目标」关闭后，子项「启动时展示目标概览」随之停用；设置保留，重新开启后继续生效")
    }
    add("这些开关只影响显示与口径，不改变任何已有金额与账目数据")
    add("确认后立即生效；取消则回到上一个弹窗，你刚才的选择不会丢")
}

/**
 * 把一条开关改动映射成强制提醒弹窗的「改后状态」行（**纯函数**，符号与配色语义被单测钉住）：
 *
 * - 开启（`enabledAfter == true`）→ `✓` + 主题色；
 * - 关闭（`false`）→ `✕` + **警示色**（用户 2026-09-13 要求：关闭必须有特殊颜色或符号标记）。
 */
internal fun ToggleChange.toConfirmLine(): ConfirmLine = ConfirmLine(
    text = "$label：$from",
    mark = if (enabledAfter) {
        ConfirmMark(text = to, symbol = ConfirmSymbol.CHECK)
    } else {
        ConfirmMark(text = to, symbol = ConfirmSymbol.CLOSE, danger = true)
    }
)

@Composable
/**
 * 开关行：标题 + 说明叹号 + 开关；说明收进标题右侧叹号（2026-09-24 批次 21 R2），地面不再平铺小字。
 *
 * 2026-11-27 批次 37 / B6：行样式与设置页「实验性」分区共用 [ToggleSettingRow]，
 * 这里只固定 `dialogDepth = 1`（本弹窗是一级 → 本说明弹窗为二级）。
 */
private fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    hintLines: List<String>,
    hintDescription: String
) = ToggleSettingRow(
    title = title,
    checked = checked,
    onCheckedChange = onCheckedChange,
    hintLines = hintLines,
    hintDescription = hintDescription,
    dialogDepth = 1
)
