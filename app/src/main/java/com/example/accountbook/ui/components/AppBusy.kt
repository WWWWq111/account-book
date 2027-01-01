package com.example.accountbook.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * 应用级「忙碌」状态（2026-09-10 起）：阻塞型操作（如首页刷新）期间整屏蒙版，
 * **连底部导航栏与 FAB 一起盖住并吞掉点击**，避免刷新中还能切换页面或记账。
 *
 * 与 [AppToastState] 同样是应用级单例（`AppRoot` 提供），页面只负责 start/stop。
 */
@Stable
class AppBusyState {
    internal var isBusy by mutableStateOf(false)
        private set
    internal var message by mutableStateOf<String?>(null)
        private set

    fun start(message: String? = null) {
        this.message = message
        isBusy = true
    }

    fun stop() {
        isBusy = false
    }
}

/** 当前应用的忙碌蒙版宿主；未提供时返回 null，调用方需判空 */
val LocalAppBusy = staticCompositionLocalOf<AppBusyState?> { null }

@Composable
fun rememberAppBusyState(): AppBusyState = remember { AppBusyState() }

/**
 * 整屏蒙版宿主：半透明底 + 居中进度与文案，并在 Initial 阶段消费所有指针事件，
 * 因此蒙版之下的底部导航、FAB、列表都既不可点也不可滚。
 */
@Composable
fun AppBusyHost(
    state: AppBusyState,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state.isBusy,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(200)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            // 在 Initial 阶段就消费：阻止蒙版下方一切交互（点击 / 长按 / 滚动）
                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    strokeWidth = 3.dp
                )
                state.message?.let { text ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
