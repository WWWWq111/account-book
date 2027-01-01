package com.example.accountbook.ui.settings

import com.example.accountbook.data.backup.ImportResult
import com.example.accountbook.data.network.DeepSeekBalance
import com.example.accountbook.data.network.DeepSeekConsumption
import com.example.accountbook.data.notification.NotificationShadeItem
import com.example.accountbook.data.preferences.NotificationDiagnostics
import com.example.accountbook.data.preferences.UserPreferences
import com.example.accountbook.data.update.DownloadProgress
import com.example.accountbook.data.update.UpdateHistoryEntry
import com.example.accountbook.data.update.UpdateInfo

/**
 * API Key 展示态的纯逻辑映射（抽出来便于单测）：
 * 解密失败时给一次提示（[failureNotified] 已为 true 则不再重复给，避免每次 preferences 发射都弹），
 * 失败标志复位（用户重新填写成功）后通知标志也复位，下次再失败仍会提示。
 */
internal data class ApiKeyPresentation(
    val key: String,
    val message: String?,
    val failureNotified: Boolean
)

internal fun apiKeyPresentation(prefs: UserPreferences, failureNotified: Boolean): ApiKeyPresentation =
    if (prefs.apiKeyDecryptFailed) {
        ApiKeyPresentation(
            key = prefs.deepSeekApiKey,
            message = if (failureNotified) null else MESSAGE_API_KEY_DECRYPT_FAILED,
            failureNotified = true
        )
    } else {
        ApiKeyPresentation(key = prefs.deepSeekApiKey, message = null, failureNotified = false)
    }

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val recordCount: Long = 0L,
    val message: String? = null,
    /** 导入结果（弹窗展示，含成功/失败/原因明细） */
    val importResult: ImportResult? = null,
    /** 导入硬失败信息（文件不可读/解码异常，弹窗展示） */
    val importError: String? = null,
    /** 检查到的新版本（null = 无待处理更新） */
    val updateInfo: UpdateInfo? = null,
    /** 下载进度（比例 + 速度），null = 未下载中（2026-10-17 批次 29 / R3） */
    val updateProgress: DownloadProgress? = null,
    /** DeepSeek API Key（preferences 镜像，供输入框展示） */
    val deepSeekApiKey: String = "",
    /** DeepSeek 账户余额（null = 未查询） */
    val deepSeekBalance: DeepSeekBalance? = null,
    /** 余额查询中 */
    val deepSeekLoading: Boolean = false,
    /** 余额查询错误（卡片内展示，区别于全局 Snackbar） */
    val deepSeekError: String? = null,
    /**
     * 余额差值估算（2026-09-18 批次 12，D4）：由本机余额快照汇总而来；
     * null = 还没算过（弹窗里对应「首次查询已记录基线」）。
     */
    val deepSeekConsumption: DeepSeekConsumption? = null,
    /** 更新历史弹窗是否打开（2026-09-13 需求：设置 →「查看更新历史」） */
    val updateHistoryVisible: Boolean = false,
    /** 更新历史条目（最近三个版本） */
    val updateHistory: List<UpdateHistoryEntry> = emptyList(),
    /** 更新历史加载中 */
    val updateHistoryLoading: Boolean = false,
    /** 更新历史获取失败文案（无网络等；null = 无错误） */
    val updateHistoryError: String? = null,
    /** 通知诊断（2026-10-06 批次 24 追加）：本机记录，只存本机、不进备份 */
    val notificationDiagnostics: NotificationDiagnostics = NotificationDiagnostics(),
    /** 「手动读取当前通知栏」的结果（瞬时展示，不落库内容）；null 错误见下 */
    val notificationShade: List<NotificationShadeItem> = emptyList(),
    /** 读取通知栏失败的原因（服务未连接等；null = 无错误） */
    val notificationShadeError: String? = null,
    /** 「重试连接」的结果（弹窗内就地显示；null = 本次会话还没点过） */
    val notificationRebindResult: String? = null,
    /** 是否已经手动读过一次（用于区分「没读过」与「读过但通知栏为空」） */
    val notificationShadeScanned: Boolean = false
)
