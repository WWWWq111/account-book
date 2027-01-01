package com.example.accountbook.data.notification

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 「监听服务连接」状态的可读呈现（2026-11-11 批次 36 / R2，纯函数，无 Android 依赖）。
 *
 * 要解决的真问题：此前页面只有一个进程内静态标志 [NotificationListenerBridge.isConnected]，
 * 进程一重启就归零，于是「系统从来没绑过本应用」和「刚被杀掉」在界面上长得一模一样，
 * 用户只能反复点「重试连接」（而重绑对「从未登记」的监听者是空操作）。
 * 这里把「最后一次连上 / 断开的时间」与「本机开机时刻」放在一起判断，产出三句话：
 * 现在连没连上、上次连接是什么时候、这次开机后有没有连上过。
 */
object NotificationConnectionReport {

    /** 判定所需的全部事实（时间单位均为毫秒；[bootMillis] = 本次开机的墙钟时刻） */
    data class Snapshot(
        val connectedNow: Boolean,
        val lastConnectedAtMillis: Long?,
        val lastDisconnectedAtMillis: Long?,
        val nowMillis: Long,
        val bootMillis: Long
    )

    private val ABSOLUTE = DateTimeFormatter.ofPattern("M月d日 HH:mm")

    /**
     * 页面展示用的两三行状态。
     *
     * 口径（刻意如此，不许含糊）：
     * - **「已启用」不等于「已连接」** —— 前者只说明系统设置里勾了本应用；
     * - 从来没连上过就明说「从未连接过」，不要用「未连接」把两种故障混成一种；
     * - 上次连接早于本次开机 → 明说「本次开机后从未连接」（这是 ROM 自启动 / 速冻拦截的典型特征）。
     */
    fun lines(snapshot: Snapshot, zone: ZoneId = ZoneId.systemDefault()): List<String> {
        val out = mutableListOf<String>()
        val lastConnected = snapshot.lastConnectedAtMillis
        val lastDisconnected = snapshot.lastDisconnectedAtMillis
        if (snapshot.connectedNow) {
            out += "当前已连接：系统正在把通知交给本应用"
        } else if (lastConnected == null) {
            out += "从未连接过：系统至今没有把通知交给本应用"
        } else {
            out += "上次连接：" + relative(snapshot.nowMillis, lastConnected) +
                "（" + absolute(lastConnected, zone) + "）"
            if (lastConnected < snapshot.bootMillis) {
                out += "本次开机后从未连接（上次连接发生在本机重启之前）"
            }
        }
        // 只有「断在最后一次连接之后」才值得报断开时间；更早的断开已被新的连接覆盖，报出来只会误导
        if (lastDisconnected != null && (lastConnected == null || lastDisconnected >= lastConnected)) {
            if (!snapshot.connectedNow || lastDisconnected > (lastConnected ?: Long.MIN_VALUE)) {
                out += "上次断开：" + relative(snapshot.nowMillis, lastDisconnected) +
                    "（" + absolute(lastDisconnected, zone) + "）"
            }
        }
        return out
    }

    /**
     * 单个时刻的可读描述（诊断信息用）：相对时间 + 绝对时间，例如「12 分钟前（11月11日 11:21）」。
     *
     * 与 [lines] 不同，这里**不看连接状态**：诊断信息要的是「到底有没有连过、什么时候」，
     * 页面在连着时会省略时间行，而复制出去的诊断正文必须两行都在（2026-11-11 批次 36 用户实测缺这两行）。
     */
    fun describe(millis: Long, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        relative(nowMillis, millis) + "（" + absolute(millis, zone) + "）"

    /** 相对时间：刚刚 / N 分钟前 / N 小时前 / N 天前（未来时间按「刚刚」处理，不显示负数） */
    fun relative(nowMillis: Long, thenMillis: Long): String {
        val delta = nowMillis - thenMillis
        if (delta <= 0L) return "刚刚"
        val minutes = delta / 60_000L
        if (minutes < 1L) return "刚刚"
        if (minutes < 60L) return minutes.toString() + " 分钟前"
        val hours = minutes / 60L
        if (hours < 24L) return hours.toString() + " 小时前"
        return (hours / 24L).toString() + " 天前"
    }

    private fun absolute(millis: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(millis).atZone(zone).format(ABSOLUTE)
}
