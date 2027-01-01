package com.example.accountbook.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/**
 * 通用「返回顶部」悬浮按钮（可复用组件）。
 *
 * 用法（LazyColumn）：
 * ```
 * val listState = rememberLazyListState()
 * val scope = rememberCoroutineScope()
 * val showTop by rememberScrollToTopVisible(listState)
 * LazyColumn(state = listState) { ... }
 * ScrollToTopButton(
 *     visible = showTop,
 *     onClick = { scope.launch { listState.animateScrollToItem(0) } },
 *     modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
 * )
 * ```
 * 组件本身只负责「显隐 + 点击」，滚动状态由调用方持有，因此 LazyColumn 与
 * verticalScroll + ScrollState 两种列表都能复用（见两个 rememberScrollToTopVisible 重载）。
 */
@Composable
fun ScrollToTopButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f),
        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f)
    ) {
        SmallFloatingActionButton(
            onClick = onClick,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ) {
            Icon(imageVector = Icons.Filled.KeyboardArrowUp, contentDescription = "返回顶部")
        }
    }
}

/**
 * LazyColumn / LazyList 场景的显隐判定：滚过 [thresholdItems] 项后显示。
 * 返回 [State] 便于调用方 `by` 解构，只在布尔值翻转时触发重组。
 */
@Composable
fun rememberScrollToTopVisible(
    listState: LazyListState,
    thresholdItems: Int = 8
): State<Boolean> = remember(listState, thresholdItems) {
    derivedStateOf {
        val index = listState.firstVisibleItemIndex
        index > thresholdItems || (index == thresholdItems && listState.firstVisibleItemScrollOffset > 0)
    }
}

/** verticalScroll + [ScrollState] 场景的显隐判定：滚动距离超过 [thresholdPx] 像素后显示 */
@Composable
fun rememberScrollToTopVisible(
    scrollState: ScrollState,
    thresholdPx: Int = 800
): State<Boolean> = remember(scrollState, thresholdPx) {
    derivedStateOf { scrollState.value > thresholdPx }
}
