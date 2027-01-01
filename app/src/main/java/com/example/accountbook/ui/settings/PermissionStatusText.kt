package com.example.accountbook.ui.settings

/**
 * 「管理权限」页的状态文案（2026-10-06 追加 / 纯函数，无 Android 依赖，可 JVM 单测）。
 *
 * 两处用途：
 * 1. 「刷新状态」按钮 —— 用户点了按钮**必须看到结果**（此前是静默重读三个变量，什么反馈都没有）；
 * 2. 「重试连接」的提示里也可能引用同一套状态词，避免一处一个说法。
 *
 * 文案口径：**用户视角的词**，不出现包名 / 代码名；能检测不到的一律写「无法检测」而不是猜。
 */
object PermissionStatusText {

    /** 页面三项状态的一次快照（[ignoringBattery] 为 null 表示系统不提供检测） */
    data class Snapshot(
        val granted: Boolean,
        val connected: Boolean,
        val ignoringBattery: Boolean?
    )

    const val LABEL_GRANTED: String = "通知使用权"
    const val LABEL_CONNECTED: String = "监听服务连接"
    const val LABEL_BATTERY: String = "后台活动限制"

    fun grantedText(granted: Boolean): String = if (granted) "已授权" else "未授权"

    fun connectedText(connected: Boolean): String = if (connected) "已连接" else "未连接"

    fun batteryText(ignoringBattery: Boolean?): String = when (ignoringBattery) {
        true -> "未受限制"
        false -> "可能被限制"
        null -> "无法检测"
    }

    /** 逐项状态（刷新结果里「无变化」时逐行列出当前状态） */
    fun lines(snapshot: Snapshot): List<String> = listOf(
        "$LABEL_GRANTED：${grantedText(snapshot.granted)}",
        "$LABEL_CONNECTED：${connectedText(snapshot.connected)}",
        "$LABEL_BATTERY：${batteryText(snapshot.ignoringBattery)}"
    )

    /**
     * 刷新结果：第一行是结论（「状态已更新」/「状态无变化」），之后逐行给出变了什么或当前是什么。
     * **永远不会返回空列表**——「点了没反应」正是本次要修掉的问题。
     */
    fun refreshLines(before: Snapshot, after: Snapshot): List<String> {
        val changes = mutableListOf<String>()
        if (before.granted != after.granted) {
            changes += "$LABEL_GRANTED：${grantedText(before.granted)} → ${grantedText(after.granted)}"
        }
        if (before.connected != after.connected) {
            changes += "$LABEL_CONNECTED：${connectedText(before.connected)} → ${connectedText(after.connected)}"
        }
        if (before.ignoringBattery != after.ignoringBattery) {
            changes += "$LABEL_BATTERY：${batteryText(before.ignoringBattery)} → ${batteryText(after.ignoringBattery)}"
        }
        return if (changes.isEmpty()) {
            listOf("状态无变化") + lines(after).map { "· $it" }
        } else {
            listOf("状态已更新") + changes.map { "· $it" }
        }
    }
}
