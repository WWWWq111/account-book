package com.example.accountbook.ui.settings

import com.example.accountbook.data.notification.NotificationRebindReport
import com.example.accountbook.data.notification.NotificationShadeItem
import com.example.accountbook.data.preferences.NotificationDiagnosticEntry
import com.example.accountbook.data.preferences.NotificationDropReason
import com.example.accountbook.data.preferences.NotificationDiagnostics
import com.example.accountbook.data.preferences.NotificationDiagnosticsStore
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.time.Instant

/** 通知诊断里「由操作产生」的那部分状态（诊断记录本身由 [NotificationDiagnosticsStore] 观察流提供） */
data class NotificationDiagnosticsUiState(
    val shade: List<NotificationShadeItem> = emptyList(),
    val shadeError: String? = null,
    val shadeScanned: Boolean = false,
    val rebindResult: String? = null,
    val message: String? = null
)

/**
 * 通知诊断的**逻辑宿主**（2026-10-06 sweep / T6，从 SettingsViewModel 搬出）。
 *
 * 为什么是「普通类 + suspend 方法」而不是又一个 ViewModel：
 * - 它只依赖两个端口（[NotificationGateway] / [NotificationDiagnosticsStore]）与几个纯字符串，
 *   **没有任何 Android / ViewModel 依赖** ⇒ 可以在纯 JVM 单测里造出来，用 `runTest` 的虚拟时间
 *   推进 `settleMillis`，从而真正覆盖两条硬规则：①读不到通知栏必须给出明确错误（不许显示成「通知栏是空的」）；
 *   ②重绑结果必须就地回传（不许静默）。
 * - 协程作用域由调用方（ViewModel）提供，本类的方法都是 suspend，不自己 launch。
 *
 * 版本号与机型摘要由调用方传入（而不是在这里读 `Build` / `BuildConfig`），
 * 这样「复制诊断」的文本在单测里也是确定的。
 */
class NotificationDiagnosticsController(
    private val gateway: NotificationGateway,
    private val store: NotificationDiagnosticsStore,
    private val appVersionName: String,
    private val appVersionCode: Int,
    private val deviceSummary: String,
    /** 「重试连接」后等多久自动复读一次通知栏（可注入，便于虚拟时间推进） */
    private val settleMillis: Long = 3_000L
) {

    private val _state = MutableStateFlow(NotificationDiagnosticsUiState())
    val state: StateFlow<NotificationDiagnosticsUiState> = _state.asStateFlow()

    /** 消费掉一次性文案：调用方展示后必须调用，否则下一次状态更新会把旧文案再抛一次 */
    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    /** 清空通知诊断记录：只清本机诊断，不碰任何账单 / 偏好 */
    suspend fun clear() {
        store.clear()
        _state.update { it.copy(message = "已清空通知诊断记录") }
    }

    /**
     * 手动读取「当前通知栏」：直接回答「此刻监听服务连没连上、通知栏里有哪些通知」。
     * 服务未连接（或读取异常）时给出**明确错误**，绝不把「读不到」显示成「通知栏是空的」。
     */
    suspend fun readShade() {
        val snapshot = withContext(Dispatchers.IO) { gateway.snapshotItems() }
        val now = System.currentTimeMillis()
        if (snapshot == null) {
            val message = if (gateway.isConnected()) {
                "读取通知栏失败（监听服务异常）"
            } else {
                "监听服务当前未连接，读不到通知栏——这正是收不到通知的原因"
            }
            _state.update { it.copy(shade = emptyList(), shadeError = message, shadeScanned = true) }
            runCatching {
                store.append(
                    NotificationDiagnosticEntry(
                        occurredAt = now,
                        packageName = "",
                        label = "读取通知栏",
                        reason = NotificationDropReason.SHADE_SCANNED,
                        text = message
                    )
                )
            }
            return
        }
        _state.update { it.copy(shade = snapshot, shadeError = null, shadeScanned = true) }
        runCatching {
            store.append(
                NotificationDiagnosticEntry(
                    occurredAt = now,
                    packageName = "",
                    label = "读取通知栏",
                    reason = NotificationDropReason.SHADE_SCANNED,
                    text = "共 " + snapshot.size + " 条：" + snapshot.joinToString(", ") { it.packageName }
                )
            )
        }
    }

    /**
     * 请求系统重绑监听服务：结果**就地回传**（弹窗内展示），再等系统处理完自动复读一次通知栏。
     */
    suspend fun retryConnect() {
        val result = gateway.requestRebind()
        // 包名 → 可读名由端口解析（Android 侧），文案拼装交给纯函数
        val resolveName: (String) -> String? = { gateway.resolveName(it) }
        runCatching {
            store.append(
                NotificationDiagnosticEntry(
                    occurredAt = System.currentTimeMillis(),
                    packageName = "",
                    label = "重试连接",
                    reason = NotificationDropReason.REBIND_REQUESTED,
                    text = NotificationRebindReport.diagnosticText(result, resolveName)
                )
            )
        }
        _state.update {
            it.copy(rebindResult = NotificationRebindReport.lines(result, resolveName).joinToString("\n"))
        }
        // 重绑是异步的：等系统处理完再自动复读一次通知栏，用户不必手点两次
        delay(settleMillis)
        readShade()
    }

    /**
     * 把当前诊断信息拼成一段文本复制到剪贴板：应用是单机、没有也无法上传日志，
     * 排查只能靠**用户主动把本机事实带走**。
     */
    suspend fun copyDiagnostics(diagnostics: NotificationDiagnostics, notificationBillEnabled: Boolean) {
        val builder = StringBuilder()
        builder.append("account-book 通知栏记账诊断\n")
        builder.append("版本：").append(appVersionName).append(" (").append(appVersionCode).append(")\n")
        builder.append("系统：").append(deviceSummary).append('\n')
        builder.append("通知栏记账开关：").append(notificationBillEnabled).append('\n')
        builder.append("通知使用权：").append(gateway.isListenerGranted()).append('\n')
        builder.append("监听服务连接：").append(gateway.isConnected()).append('\n')
        builder.append("已启用监听方：")
            .append(gateway.enabledListenerPackages().joinToString(", ")).append('\n')
        builder.append("重绑结果：").append(_state.value.rebindResult ?: "（本次未点过）").append('\n')
        builder.append("最近记录（新→旧）：\n")
        diagnostics.recent.forEach { entry ->
            builder.append("- ").append(Formatters.formatDateTime(Instant.ofEpochMilli(entry.occurredAt)))
                .append(" | ").append(entry.label)
                .append(" | ").append(NotificationDropReason.label(entry.reason))
                .append(" | ").append(listOfNotNull(entry.title, entry.text).joinToString(" / "))
                .append('\n')
        }
        builder.append("未在白名单来源：\n")
        diagnostics.unknownSources.forEach { source ->
            builder.append("- ").append(source.packageName).append(" × ").append(source.count).append('\n')
        }
        val copied = gateway.copyToClipboard("account-book 通知栏记账诊断", builder.toString())
        _state.update {
            it.copy(message = if (copied) "诊断信息已复制，可直接粘贴发我" else "复制失败（剪贴板不可用）")
        }
    }
}
