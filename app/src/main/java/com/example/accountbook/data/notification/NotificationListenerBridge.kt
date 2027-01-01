package com.example.accountbook.data.notification

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat

/**
 * 通知栏瞬时快照的一项（2026-10-06 追加）：只用于「手动读取当前通知栏」的诊断展示，
 * **不落库内容**（持久化的只有包名与条数）。
 */
data class NotificationShadeItem(
    val packageName: String,
    val title: String?,
    val text: String?,
    val ongoing: Boolean
)

/**
 * 监听服务实例桥（2026-10-06 追加）。
 *
 * getActiveNotifications() 是 NotificationListenerService 的**实例方法**，只能在服务连上时调用；
 * 设置页要「手动读取当前通知栏」就必须拿到那个实例。这里只保存一个可空引用：
 * - onListenerConnected 时 attach、onListenerDisconnected / onDestroy 时 detach；
 * - 读取失败（服务未连接）返回 null —— 这本身就是「服务没连上」的证据。
 */
object NotificationListenerBridge {

    @Volatile
    private var service: BillNotificationListenerService? = null

    fun attach(value: BillNotificationListenerService) {
        service = value
    }

    /**
     * 请求系统重新绑定监听服务，并返回**结构化结果**（2026-10-06 追加，同日改成结构化）。
     *
     * 为什么要返回值：上一版把它写在 runCatching 里，一旦 requestRebind 抛异常，
     * 连「已请求重连」这条记录都不会写，于是「重绑到底有没有发生、为什么没生效」完全不可见。
     *
     * 为什么是结构化的：用户要求结果的提示「按点换行 + 不原封不动显示包名」，文案拼装与
     * 包名友好化都收敛到 [NotificationRebindReport]（纯函数，可单测），本函数只负责取事实。
     */
    fun requestRebind(context: Context): RebindResult {
        // 排序只为让展示稳定（系统返回的是无序 Set），不影响判定
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(context).sorted()
        if (!enabled.contains(context.packageName)) {
            return RebindResult(RebindStatus.NOT_LISTED, detail = null, enabledPackages = enabled)
        }
        return try {
            NotificationListenerService.requestRebind(
                ComponentName(context, BillNotificationListenerService::class.java)
            )
            RebindResult(RebindStatus.REQUESTED, detail = null, enabledPackages = enabled)
        } catch (e: Exception) {
            RebindResult(
                status = RebindStatus.FAILED,
                detail = e.message ?: e.javaClass.simpleName,
                enabledPackages = enabled
            )
        }
    }

    fun detach(value: BillNotificationListenerService) {
        if (service === value) service = null
    }

    /** 此刻服务是否已连接（能读通知栏） */
    val isConnected: Boolean get() = service != null

    /**
     * 读取当前通知栏。返回 null 表示「服务未连接 / 读取异常」——调用方据此给出明确提示，
     * 不许静默当成「通知栏是空的」。
     */
    fun snapshotItems(): List<NotificationShadeItem>? = runCatching {
        service?.activeNotifications?.map { sbn ->
            val extras = sbn.notification.extras
            NotificationShadeItem(
                packageName = sbn.packageName,
                title = extras?.getCharSequence(Notification.EXTRA_TITLE)
                    ?.toString()?.trim()?.takeIf { it.isNotEmpty() },
                text = collectNotificationText(extras).takeIf { it.isNotEmpty() },
                ongoing = sbn.isOngoing
            )
        }
    }.getOrNull()
}

/**
 * 通知文本提取（服务与「手动读取通知栏」共用同一口径）：
 * 取 TEXT / BIG_TEXT / SUB_TEXT / TEXT_LINES 拼接（大文本常在 BIG_TEXT）。
 */
internal fun collectNotificationText(extras: Bundle?): String {
    if (extras == null) return ""
    val parts = mutableListOf<String>()
    fun add(value: CharSequence?) {
        val s = value?.toString()?.trim().orEmpty()
        if (s.isNotEmpty()) parts.add(s)
    }
    add(extras.getCharSequence(Notification.EXTRA_TEXT))
    add(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
    add(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
    extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it) }
    return parts.joinToString(" ")
}
