package com.example.accountbook.data.notification

import android.content.Context
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat

/**
 * 通知栏记账所需的**设备侧权限**状态查询（2026-10-06 追加）。
 *
 * 设计口径：
 * - 只**查询**与**引导**，不申请「自启动 / 前台服务 / 电池白名单」等（批次 24 的 R10 明确不做，
 *   也不试图绕过 ROM 后台限制）；
 * - 能检测的如实显示；检测不到的（自启动、应用速冻、深度睡眠等 ROM 专有项）**明确标注「无法检测」**，
 *   不许显示成「已开启」。
 */
object NotificationPermissions {

    /** 通知使用权是否已授予（系统认定的已启用监听方里有没有本包） */
    fun isListenerGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    /**
     * 是否已忽略电池优化（即「允许后台活动 / 不优化」）。
     * 返回 null = **无法检测**（该接口在部分 ROM / 未持有相关权限时会抛异常）。
     */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean? = runCatching {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return@runCatching null
        power.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrNull()

    /** 系统当前认定的已启用监听方（用于排查「授权有没有落到本包上」） */
    fun enabledListenerPackages(context: Context): List<String> =
        NotificationManagerCompat.getEnabledListenerPackages(context).toList().sorted()
}
