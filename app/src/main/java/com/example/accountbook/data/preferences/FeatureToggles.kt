package com.example.accountbook.data.preferences

/**
 * 「显示与提醒 → 功能开关」弹窗的整组开关（2026-09-16 sweep S2）。
 *
 * 引入它的目的：这组开关此前被表达成两份——UI 的草稿与
 * SettingsViewModel.applyFeatureToggles 的位置参数；新增一个开关要在两处各写一遍，
 * 漏改参数就会静默丢设置。现在 UI 草稿、改动清单与落库都围绕这一个值对象。
 *
 * **2026-11-27 批次 37 / B6 精简**：只收「同一个弹窗里用 Switch 切换」的开关。
 * [deepSeekEnabled]（已移进设置页「实验性」分区，见 `UserPreferences.deepSeekEnabled`）与
 * 图标显示三态（已独立成「图标显示」弹窗）不再属于本组——它们不是开关、也不同批落库，
 * 混在这里只会让「一次写整组」把无关偏好一起写回旧值。
 */
data class FeatureToggles(
    val dueReminderEnabled: Boolean = true,
    val creditLimitEnabled: Boolean = true,
    val goalEnabled: Boolean = true,
    val goalLaunchSummaryEnabled: Boolean = false,
    /**
     * 通知栏记账开关（2026-10-06 批次 24 / R1、D8）：**默认关**。
     * 关闭时监听服务收到通知直接丢弃（**不清空**已有待确认账单）。
     */
    val notificationBillEnabled: Boolean = false,
    /**
     * 排除清单子开关（2026-10-17 批次 29 / R1）：**默认关**，只在「通知栏记账」开启时才有意义。
     * 开启后：待确认弹窗每条草稿出现「排除」按钮、左滑多一个「移入排除清单」，
     * 且被排除的同来源同模板通知**不再被识别成账单**；关闭时全部隐藏、不过滤，已存清单保留。
     */
    val notificationExclusionEnabled: Boolean = false
)

/** 用当前已保存的设置初始化整组开关（弹窗每次打开都从已保存值起步） */
fun UserPreferences.toFeatureToggles(): FeatureToggles = FeatureToggles(
    dueReminderEnabled = dueReminderEnabled,
    creditLimitEnabled = creditLimitEnabled,
    goalEnabled = goalEnabled,
    goalLaunchSummaryEnabled = goalLaunchSummaryEnabled,
    notificationBillEnabled = notificationBillEnabled,
    notificationExclusionEnabled = notificationExclusionEnabled
)
