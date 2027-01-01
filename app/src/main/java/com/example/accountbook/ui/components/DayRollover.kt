package com.example.accountbook.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.ZonedDateTime

/** 跨天心跳默认最大间隔：平时用于兜底发现系统时间/时区变化，空转成本可忽略 */
const val DAY_ROLLOVER_INTERVAL_MS = 30_000L

/**
 * 零点后的额外等待：delay 按毫秒截断，若刚好睡到 00:00:00.000 仍可能读到前一天，
 * 多等一点可确保回调时 LocalDate.now() 已经翻页（也覆盖调度抖动）。
 */
private const val MIDNIGHT_SETTLE_MS = 250L

/**
 * 跨天校正心跳（2026-09-11 排查修复后新增的公共组件；2026-11-25 改为零点准点）。
 *
 * 背景：首页/账单/统计/账户四页的「今天」都在进入页面时取一次（窗口边界、默认周期锚点、
 * 默认月份、剩余天数都是现算的），应用常驻前台跨过零点后不会自己前进，页面会一直显示旧日期。
 *
 * 行为：
 * - 进入或恢复可见（RESUMED）时立刻回调一次 —— 覆盖「早上直接从后台切回来」；
 * - 平时最多每隔 intervalMs 回调一次，用于兜底发现系统时间 / 时区被改；
 * - 距下一个零点不足 intervalMs 时改为精确睡到零点后（MIDNIGHT_SETTLE_MS），
 *   因此页面一直开着也能在零点一过就拿到新日期，而不是最多晚 30s；
 * - 页面不在前台时（repeatOnLifecycle 退出 RESUMED）循环被取消，不后台空转。
 *
 * 回调方必须自己保证「日期没变时是纯比较、不做任何重算」（四个 ViewModel 的 syncToday
 * 都是这个语义），否则会变成周期性重订阅。
 */
@Composable
fun DayRolloverEffect(
    intervalMs: Long = DAY_ROLLOVER_INTERVAL_MS,
    onTick: () -> Unit
) {
    require(intervalMs > 0) { "intervalMs 必须大于 0" }
    // 用 rememberUpdatedState 保证回调变化（每次重组都是新 lambda）不会重启 effect
    val currentOnTick by rememberUpdatedState(onTick)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, intervalMs) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                currentOnTick()
                delay(nextTickDelayMillis(intervalMs))
            }
        }
    }
}

/**
 * 下一次心跳应等待的毫秒数（纯函数，便于验证边界）。
 *
 * 距下一个零点超过一个心跳 -> 正常等 intervalMs；
 * 不足一个心跳 -> 直接睡到零点后，保证「零点一过即回调」。
 */
internal fun nextTickDelayMillis(
    intervalMs: Long,
    now: ZonedDateTime = ZonedDateTime.now()
): Long {
    val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
    val untilMidnight = Duration.between(now, nextMidnight).toMillis()
    return if (untilMidnight <= intervalMs) untilMidnight + MIDNIGHT_SETTLE_MS else intervalMs
}
