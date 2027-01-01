package com.example.accountbook.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay

/** 分点提示每多一行，展示时长延长多少毫秒 */
private const val LINE_EXTRA_MILLIS = 700L

/** 提示类型：决定配色（成功/错误/普通） */
enum class ToastSeverity { SUCCESS, ERROR, INFO }

internal data class ToastData(val text: String, val severity: ToastSeverity)

/**
 * 应用级居中提示状态：替代各页各自持有的 SnackbarHostState。
 * 提示出现在屏幕居中位置（弹窗之下、FAB 之上），避免被底部按钮/FAB 遮挡。
 */
@Stable
class AppToastState {
    internal var current by mutableStateOf<ToastData?>(null)
        private set
    internal var visible by mutableStateOf(false)
        private set

    /**
     * 每次 [show] 自增的令牌：宿主用 `LaunchedEffect(showToken)` 计时。
     *
     * 不能拿 [current] 当 key——[ToastData] 是 data class，**连续两次文案/类型相同的提示会判等**，
     * 此时 effect 不会重启、计时协程也不会重建，于是出现「上一条已退场后再次触发同样的提示，就再也不会自动消失，
     * 直到下一次文案不同的提示把计时重新拉起」（2026-09-10 反馈的缺陷）。
     */
    internal var showToken by mutableIntStateOf(0)
        private set

    /** 展示一条提示（覆盖上一条；保留 current 供退场动画渲染） */
    fun show(text: String, severity: ToastSeverity = ToastSeverity.INFO) {
        current = ToastData(text = text, severity = severity)
        visible = true
        showToken++
    }

    internal fun hide() {
        visible = false
    }
}

/** 当前应用的提示宿主；未提供时返回 null，调用方需判空 */
val LocalAppToast = staticCompositionLocalOf<AppToastState?> { null }

@Composable
fun rememberAppToastState(): AppToastState = remember { AppToastState() }

/**
 * 居中提示宿主：类型着色 + 半透明圆角底 + 入场「缩放 + 透明度」过渡。
 *
 * **为什么用 [Dialog] 而不是 [androidx.compose.ui.window.Popup] 承载（2026-10-06 修正）**：
 * 原实现用 Popup + `key(showToken)`，理由是「窗口叠放按创建时间」。实测在较新系统上不成立——
 * Popup 是 **Activity 的子窗口**，而 Compose 的 `AlertDialog`/`Dialog` 是**独立窗口**，
 * 子窗口恒被独立窗口压在下层，于是出现「提示确实弹了、却显示在弹窗下面」（用户真机反馈）。
 * 现在改用 `Dialog`：它同样是独立窗口，且 `key(showToken)` 让**每次提示都新建一个窗口**，
 * 新建的窗口排在已打开弹窗之后 → 稳定显示在弹窗之上。
 * 该窗口加 `FLAG_NOT_TOUCHABLE`/`FLAG_NOT_FOCUSABLE`，只当提示用，**不吃触摸、不挡操作**；
 * 另外把该窗口的 dim 关掉（`setDimAmount(0f)`）——提示**不要遮罩背景**（2026-10-06 用户要求）。
 *
 * 说明：验收机为 Android 9（API 28），Modifier.blur 依赖 RenderEffect 需 API 31+，
 * 故不做真·模糊，改用缩放/透明过渡在观感上逼近「滚轮式」进出；
 * 退场动画随窗口一同销毁（窗口重建优先于退场动画，取舍见上）。
 */
@Composable
fun AppToastHost(
    state: AppToastState,
    modifier: Modifier = Modifier,
    durationMillis: Long = 2200L
) {
    // 计时键用 showToken（每次 show 都自增），保证「文案相同的连续提示」也会重新计时并正常退场
    LaunchedEffect(state.showToken) {
        val data = state.current
        if (data == null || !state.visible) return@LaunchedEffect
        // 分点提示（重试连接 / 刷新状态的结果）行数多，2.2 秒内读不完就消失会被当成「没提示」→ 按行数延长
        val extraLines = data.text.count { it == '\n' }
        delay(durationMillis + extraLines * LINE_EXTRA_MILLIS)
        state.hide()
    }

    val shown = state.current
    if (shown == null || !state.visible) return

    key(state.showToken) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {
            // 只当提示用：不吃触摸、不抢焦点、**不压暗背景**（2026-10-06 用户要求去掉遮罩）
            val view = LocalView.current
            LaunchedEffect(view) {
                runCatching {
                    (view.parent as? DialogWindowProvider)?.window?.run {
                        addFlags(
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        )
                        // Dialog 默认会给自己的窗口加一层 dim（背后整体变暗），提示不需要它。
                        // 注意：叠放顺序由窗口创建顺序决定，与 dim 无关 —— 去掉遮罩不会让提示沉到弹窗下面。
                        setDimAmount(0f)
                        clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    }
                }
            }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AnimatedVisibility(
                    visibleState = remember { MutableTransitionState(false).apply { targetState = true } },
                    enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.88f),
                    modifier = modifier
                ) {
                    ToastCard(shown)
                }
            }
        }
    }
}

/** 提示卡片本体：类型着色 + 圆角 + 居中文本 */
@Composable
private fun ToastCard(shown: ToastData) {
    val container = when (shown.severity) {
        ToastSeverity.SUCCESS -> MaterialTheme.colorScheme.primary
        ToastSeverity.ERROR -> MaterialTheme.colorScheme.error
        ToastSeverity.INFO -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when (shown.severity) {
        ToastSeverity.SUCCESS -> MaterialTheme.colorScheme.onPrimary
        ToastSeverity.ERROR -> MaterialTheme.colorScheme.onError
        ToastSeverity.INFO -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = Modifier
            .padding(horizontal = 32.dp)
            .background(container.copy(alpha = 0.94f), RoundedCornerShape(20.dp))
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text(
            text = shown.text,
            color = contentColor,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
    }
}

/** 便捷方法：无宿主时静默忽略（避免测试/预览环境空指针） */
fun AppToastState?.showOrIgnore(text: String, severity: ToastSeverity = ToastSeverity.INFO) {
    this?.show(text, severity)
}
