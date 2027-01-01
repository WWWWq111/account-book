package com.example.accountbook.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.example.accountbook.data.notification.NotificationListenerBridge
import com.example.accountbook.data.notification.NotificationPermissions
import com.example.accountbook.data.notification.NotificationShadeItem
import com.example.accountbook.data.notification.NotificationSourceLabels
import com.example.accountbook.data.notification.RebindResult

/**
 * 通知栏记账的「设备侧能力」端口（2026-10-06 sweep / R2-R6 残余警告之一）。
 *
 * 为什么要有它：设置页原先直接调静态对象（[NotificationPermissions] / [NotificationListenerBridge] /
 * [NotificationSourceLabels]）与剪贴板服务，导致「重试连接的结果必须就地显示」这类契约只能靠
 * 模拟器手点验证，连 `delay(3_000)` 都无法用虚拟时间推进。项目对同类问题已有先例
 * （`GoalNotificationPreferences`、`UpdateCheckPreferences`）——这里照做。
 *
 * 生产实现 [AndroidNotificationGateway] 只是把现有静态调用包一层，**行为完全不变**；
 * 单测可注入假实现，从而覆盖「读不到通知栏要给出明确错误」「重绑结果要回传」这些分支。
 */
interface NotificationGateway {
    fun isListenerGranted(): Boolean
    fun isConnected(): Boolean
    fun enabledListenerPackages(): List<String>
    fun requestRebind(): RebindResult
    fun snapshotItems(): List<NotificationShadeItem>?
    fun resolveName(packageName: String): String?

    /** 复制到剪贴板；返回 false 表示剪贴板不可用（调用方据此给出失败文案，不许静默） */
    fun copyToClipboard(label: String, text: String): Boolean
}

/** 生产实现：包装现有静态对象，不改变任何行为 */
class AndroidNotificationGateway(private val context: Context) : NotificationGateway {

    override fun isListenerGranted(): Boolean = NotificationPermissions.isListenerGranted(context)

    override fun isConnected(): Boolean = NotificationListenerBridge.isConnected

    override fun enabledListenerPackages(): List<String> =
        NotificationPermissions.enabledListenerPackages(context).sorted()

    override fun requestRebind(): RebindResult = NotificationListenerBridge.requestRebind(context)

    override fun snapshotItems(): List<NotificationShadeItem>? = NotificationListenerBridge.snapshotItems()

    override fun resolveName(packageName: String): String? =
        NotificationSourceLabels.resolve(context, packageName)

    override fun copyToClipboard(label: String, text: String): Boolean = runCatching {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        clipboard != null
    }.getOrDefault(false)
}
