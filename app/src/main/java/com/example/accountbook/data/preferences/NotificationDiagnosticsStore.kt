package com.example.accountbook.data.preferences

import kotlinx.coroutines.flow.Flow

/**
 * 来源观察数据（2026-10-10 批次 28 / R3）：来源学习转正的唯一信号来源。
 *
 * @param count 看到过多少条通知（含解析失败）
 * @param parsedCount 其中被解析成账单的条数（转正信号）
 */
data class UnknownSourceStat(
    val packageName: String,
    val count: Int,
    val parsedCount: Int,
    /** 是否出现过「金融通道」信号（S4） */
    val strongSignal: Boolean,
    val lastSeenMillis: Long
)

/**
 * 通知诊断的读写端口（2026-10-06 sweep / T6：把设置页通知侧从静态 / Context 依赖里解出来）。
 *
 * 为什么需要：[UserPreferencesRepository] 的构造依赖 `Context`（DataStore），而一个拿不到
 * Context 的 ViewModel 在项目里（无 Robolectric / androidTest）**造不出来**，于是
 * 「读不到通知栏要给明确错误」「重绑结果必须就地回传」这类硬规则只能靠模拟器手点。
 * 立了这层端口后，通知诊断 VM 只依赖「本端口 + NotificationGateway」两个接口，可在纯 JVM 里被造出来。
 *
 * 生产实现 = [RoomNotificationDiagnosticsStore]（2026-10-09 批次 27 / 方案乙起：按行存 Room）。
 */
interface NotificationDiagnosticsStore {
    fun observe(): Flow<NotificationDiagnostics>

    suspend fun append(entry: NotificationDiagnosticEntry)

    /**
     * 登记 / 累加一个**未可信**来源的观察数据（**只记包名 + 次数 + 学习信号，不记内容**）。
     *
     * 2026-10-10 批次 28 / R3：这张表已是**功能数据**（来源学习转正的唯一依据），不是诊断附属物，
     * 因此调用方**不得**再按 `BuildConfig.NOTIFICATION_DIAGNOSTICS` 跳过这次写入。
     *
     * @param parsed 本条通知是否被解析成账单（决定是否 +1 学习样本）
     * @param strongSignal 本条通知是否带「金融通道」信号（S4）
     */
    suspend fun recordUnknownSource(packageName: String, nowMillis: Long, parsed: Boolean, strongSignal: Boolean)

    /** 某个来源的观察数据；没有记录返回 null */
    suspend fun unknownSource(packageName: String): UnknownSourceStat?

    /** 观察中的来源（按最近出现时间倒序） */
    suspend fun unknownSources(limit: Int): List<UnknownSourceStat>

    suspend fun clear()
}

