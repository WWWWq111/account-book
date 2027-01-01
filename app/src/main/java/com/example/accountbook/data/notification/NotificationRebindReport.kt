package com.example.accountbook.data.notification

/** 重绑请求的三种结果（2026-10-06 追加） */
enum class RebindStatus {
    /** 已向系统发出重绑请求，且 requestRebind 没抛异常 */
    REQUESTED,

    /** requestRebind 抛异常（detail 里是异常信息） */
    FAILED,

    /** 系统根本没把本包列为监听方——授权没生效，重绑也无从谈起 */
    NOT_LISTED
}

/** 重绑请求的结构化结果：结论 + 失败原因 + 系统当时认定的已启用监听方 */
data class RebindResult(
    val status: RebindStatus,
    val detail: String?,
    val enabledPackages: List<String>
)

/**
 * 重绑结果的**文案唯一来源**（2026-10-06 追加 / 纯函数，无 Android 依赖，可 JVM 单测）。
 *
 * 为什么要单独抽出来：用户 2026-10-06 反馈「重试连接」的提示「需要按点换行，且不应该直接把
 * 权限名称原封不动地显示」。于是这里做两件事：
 * 1. **分点**：结论一行 + 「已启用监听方 N 个」+ 逐个来源成行；
 * 2. **友好名**：包名一律经 [resolveName] 换成可读名（系统标签 → 已知来源表 → 「未知来源」），
 *    包名本身仍附在后面（排查要用），但**不再作为唯一展示内容**。
 *
 * 不静默截断：列出超过 [MAX_LISTED] 个时**必须**显式写出「另有 N 个未列出」。
 */
object NotificationRebindReport {

    /** 提示里最多逐个列出的监听方数量（超出只报数量，不静默省略） */
    const val MAX_LISTED: Int = 5

    /** 结论（一句话） */
    fun summary(result: RebindResult): String = when (result.status) {
        RebindStatus.REQUESTED -> "已请求系统重绑（requestRebind 未抛异常）"
        RebindStatus.FAILED -> "重绑请求失败：" + (result.detail ?: "未知原因")
        RebindStatus.NOT_LISTED -> "系统未把本包列为通知监听方"
    }

    /** 居中提示用的分点文案（每项一行，界面直接换行显示） */
    fun lines(result: RebindResult, resolveName: (String) -> String?): List<String> {
        val lines = mutableListOf(summary(result))
        val total = result.enabledPackages.size
        if (total == 0) {
            lines += "已启用监听方：0 个（系统当前没有任何已启用监听方）"
        } else {
            lines += "已启用监听方：$total 个"
            result.enabledPackages.take(MAX_LISTED).forEach { lines += "· " + displayName(it, resolveName) }
            val rest = total - MAX_LISTED
            if (rest > 0) lines += "另有 $rest 个未列出"
        }
        if (result.status != RebindStatus.REQUESTED) {
            lines += "改完系统设置后回到本页会自动复查，也可以点「刷新状态」"
        }
        return lines
    }

    /**
     * 「重绑已发出、但系统一直没接上」时的出路文案（2026-11-11 批次 36 / R3）。
     *
     * 为什么必须单独写：`requestRebind` 对「系统侧登记已陈旧 / 根本没登记绑定」的监听者是**空操作**，
     * 它不抛异常，于是旧界面只会显示「已请求重绑」然后永远停在「未连接」，用户唯一的动作就是反复点按钮。
     * 这里把「已启用 ≠ 已连接」讲清楚，并给出**真正能强制重绑**的那一个动作（关掉再打开通知使用权）。
     */
    fun stillClosedLines(waitedSeconds: Int?): List<String> = buildList {
        add(
            if (waitedSeconds != null && waitedSeconds > 0) {
                "已请求重绑，等了 " + waitedSeconds + " 秒系统仍未接上"
            } else {
                "已请求重绑，系统仍未接上"
            }
        )
        add("「已启用」不等于「已连接」：设置里勾着本应用，不代表系统此刻真的把通知交给本应用")
        add("能强制系统重新绑定的动作只有一个：到系统设置里把本应用的通知使用权关掉，再重新打开")
        add("关掉再打开仍不生效，多半是系统在拦截后台启动，请看下面「后台运行」那一项")
    }

    /** 诊断记录用的一行文本（诊断列表是单行展示，故不用换行） */
    fun diagnosticText(result: RebindResult, resolveName: (String) -> String?): String {
        val total = result.enabledPackages.size
        val head = summary(result) + "；已启用 " + total + " 个"
        if (total == 0) return head
        val listed = result.enabledPackages.take(MAX_LISTED)
        val body = listed.joinToString("、") { displayName(it, resolveName) }
        val rest = total - listed.size
        val tail = if (rest > 0) "（另有 $rest 个未列出）" else ""
        return head + "：" + body + tail
    }

    /**
     * 友好名 + 包名：解析不到可读名时**明确写「未知来源」**，不隐藏、不猜测、不回退成空字符串。
     */
    private fun displayName(packageName: String, resolveName: (String) -> String?): String {
        val name = resolveName(packageName)?.trim()?.takeIf { it.isNotEmpty() } ?: "未知来源"
        return "$name（$packageName）"
    }
}
