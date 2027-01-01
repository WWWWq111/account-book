package com.example.accountbook.data.notification

import com.example.accountbook.domain.model.BillNotificationSources
import android.content.Context

/**
 * 监听方包名 → 可读名（2026-10-06 追加）。
 *
 * **这是 Android 侧的尽力而为**：`targetSdk 35` 下 Android 11+ 的包可见性会让未在 `<queries>`
 * 声明的包取不到 ApplicationInfo（API 28 模拟器不受影响、真机会），而本应用**不申请
 * QUERY_ALL_PACKAGES**（敏感权限，与「只查询 + 引导」的克制口径不符）。因此名字按三级取：
 *
 * 1. 本应用自身 → 「本应用」；
 * 2. 系统能解析 → 应用标签（最准确、随系统语言变化）；
 * 3. 系统解析不到 → [BillNotificationSources] 里已有的中文名（**映射只存在于这一处**，
 *    不新开第二张表）；仍然没有 → 返回 null，由调用方写「未知来源」。
 */
object NotificationSourceLabels {

    fun resolve(context: Context, packageName: String): String? {
        if (packageName == context.packageName) return "本应用"
        val fromSystem = try {
            val manager = context.packageManager
            val info = manager.getApplicationInfo(packageName, 0)
            manager.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            // 包不可见 / 未安装 / 解析失败：都不是错误，交给下一级
            null
        }
        if (fromSystem != null) return fromSystem
        return BillNotificationSources.ALL.firstOrNull { it.packageName == packageName }?.label
    }
}
