package com.example.accountbook.domain.usecase

/**
 * 目标达成通知所需的偏好读写端口（2026-09-16 sweep S3）。
 *
 * 抽接口的目的：让 GoalReachNotifier 能在 JVM 单测里注入内存假实现，而不是被
 * UserPreferencesRepository 的 Android Context 依赖钉死——与既有 UpdateCheckPreferences 同一先例。
 * 实现方在 data 层（UserPreferencesRepository），依赖方向 data → domain。
 */
interface GoalNotificationPreferences {
    suspend fun goalEnabled(): Boolean
    suspend fun notifiedKeys(): Set<String>
    suspend fun addNotifiedKeys(keys: Set<String>)
    suspend fun removeNotifiedKeys(keys: Set<String>)
}
