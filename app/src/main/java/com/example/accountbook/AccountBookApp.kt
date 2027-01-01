package com.example.accountbook

import android.app.Application
import com.example.accountbook.data.notification.NotificationListenerBridge
import com.example.accountbook.data.notification.NotificationRebindReport
import com.example.accountbook.data.notification.RebindResult
import com.example.accountbook.data.notification.NotificationSourceLabels
import com.example.accountbook.data.preferences.NotificationDiagnosticEntry
import com.example.accountbook.data.preferences.NotificationDropReason
import com.example.accountbook.data.preferences.RoomNotificationDiagnosticsStore
import com.example.accountbook.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AccountBookApp : Application() {

    lateinit var container: AppContainer
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        applicationScope.launch {
            container.seedDefaultCategories()
            container.preferencesRepository.migrateLegacyApiKey()
            // 2026-10-09 批次 27：通知诊断从偏好 DataStore 搬进 Room（一次性、幂等）。
            // **搬成功才删旧 key**（不许静默丢弃）：搬运失败时旧数据原地保留，下次启动再试。
            runCatching {
                val store = container.notificationDiagnosticsStore
                if (store is RoomNotificationDiagnosticsStore &&
                    store.importLegacy(container.preferencesRepository.legacyNotificationDiagnostics())
                ) {
                    container.preferencesRepository.clearLegacyNotificationDiagnostics()
                }
            }
            // 2026-12-06 排除清单搬进独立 Room 库（exclusion_rules.db）：同样「搬成功才删旧 key」。
            // 旧 JSON 只在首次启动时读一次；搬运失败保留旧数据，下次启动重试，绝不静默丢弃规则。
            runCatching {
                if (container.exclusionRuleRepository.importLegacy(
                        container.preferencesRepository.legacyNotificationExclusionRules()
                    )
                ) {
                    container.preferencesRepository.clearLegacyNotificationExclusionRules()
                }
            }
            // 2026-10-06 sweep 自检 + ocr 审查 #2/#3：把「功能自愈」与「诊断自检」彻底分开。
            // 重绑**无条件**执行 —— 它与开关、与诊断都无关：用户授权过监听、后来关掉开关的情况下，
            // 进程被 ROM 回收后依然要能重新接上（先前把重绑挪进开关里，是行为回退）。
            val rebind = NotificationListenerBridge.requestRebind(this@AccountBookApp)
            if (!container.preferencesRepository.preferences.first().notificationBillEnabled) return@launch
            recordDiagnosticsHeartbeat(rebind)
        }
    }

    /**
     * 记录监听服务的「最后一次连接 / 断开」时刻（2026-11-11 批次 36 / R1）。
     *
     * 为什么放在 Application：写的是「状态」而不是「事件」，必须活过服务实例——
     * onListenerDisconnected 之后紧跟着 onDestroy 会 cancel 服务自带的 scope，用服务作用域写会丢这次记录。
     * **与 BuildConfig.NOTIFICATION_DIAGNOSTICS 无关**：正式版也要写（只存时间戳，不存通知内容），
     * 否则「系统从来没绑过」和「刚刚被杀了」在界面上永远分不清。
     */
    fun rememberListenerConnection(connected: Boolean) {
        val now = System.currentTimeMillis()
        applicationScope.launch {
            runCatching {
                if (connected) {
                    container.preferencesRepository.markListenerConnected(now)
                } else {
                    container.preferencesRepository.markListenerDisconnected(now)
                }
            }
        }
    }

    /**
     * 诊断自检 + 补救（2026-10-06 追加）。
     *
     * 背景：真机上「通知使用权」已授权、App 也能正确读到授权状态，但监听服务始终没有连接
     * （诊断里连 LISTENER_CONNECTED 都没有）。需要先排除「是我们的诊断读写链路坏了」，
     * 再判断「系统就是不把回调交给本 App」。
     *
     * **调用条件（2026-10-06 sweep）**：只有「通知栏记账」已开启才会走到这里；重绑是功能自愈、
     * 正式版也执行，两条诊断记录只在 `BuildConfig.NOTIFICATION_DIAGNOSTICS` 为真的测试版写入。
     *
     * - 每次进程启动记一条 [NotificationDropReason.APP_STARTED]：用户在诊断里若连这条都看不到，
     *   说明问题在诊断管线本身，而不是监听服务；
     * - 再请求系统重绑一次（[NotificationListenerBridge.requestRebind]），并把**结果**落进诊断：
     *   无论成功、抛异常、还是系统没把本包列为监听方，都有一条可读记录——上一版一旦抛异常
     *   连记录都不会写，导致「重绑为什么没生效」完全不可见。
     */
    /** 只负责「写诊断」：重绑已由 onCreate 无条件完成，结果作为入参传进来（ocr 审查 #2/#3） */
    private suspend fun recordDiagnosticsHeartbeat(result: RebindResult) {
        // 诊断写入只在测试版（正式版 NOTIFICATION_DIAGNOSTICS=false，不留无用记录）
        if (!BuildConfig.NOTIFICATION_DIAGNOSTICS) return
        val context = this
        val store = container.notificationDiagnosticsStore
        runCatching {
            store.append(
                NotificationDiagnosticEntry(
                    occurredAt = System.currentTimeMillis(),
                    packageName = "",
                    label = "App 启动",
                    reason = NotificationDropReason.APP_STARTED
                )
            )
        }
        runCatching {
            store.append(
                NotificationDiagnosticEntry(
                    occurredAt = System.currentTimeMillis(),
                    packageName = "",
                    label = "App 启动",
                    reason = NotificationDropReason.REBIND_REQUESTED,
                    // 友好名在这里解析（Android 侧），文案本身由纯函数拼装
                    text = NotificationRebindReport.diagnosticText(result) {
                        NotificationSourceLabels.resolve(context, it)
                    }
                )
            )
        }
    }
}