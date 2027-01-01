package com.example.accountbook.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 单个滑动操作项配置：图标、文案、背景色与点击回调。
 */
data class SwipeAction(
    val icon: ImageVector,
    val label: String,
    val containerColor: Color,
    val iconTint: Color,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

/**
 * 通用左滑操作容器：整体容器 = 内容区 + 操作区（超出部分）。
 * 容器宽度比可见区域多出操作区宽度，操作区位于可见区右缘之外被裁切隐藏；
 * 左滑时整体容器（内容区与操作区）一起向左位移，操作区从右缘渐进「带出」，
 * 先露出的是操作区左边缘；松手超过阈值停留展开，右滑恢复原状。
 * 操作区最多支持两个操作项（多余自动裁剪），每项带独立背景色用于区分点击范围，
 * 操作项由调用方以代码形式配置（应用内无 UI 配置入口）；
 * 点击操作项后立即回弹复位（确认弹窗由调用方负责）。
 * 拖拽使用方向感知的水平 slop，纵向滑动仍交给父级列表滚动。
 */
@Composable
fun SwipeActionsBox(
    modifier: Modifier = Modifier,
    actions: List<SwipeAction>,
    actionWidth: Dp = 56.dp,
    content: @Composable () -> Unit
) {
    val actionsLimited = remember(actions) { actions.take(2) }
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    val density = LocalDensity.current
    val actionWidthPx = with(density) { actionWidth.toPx() }
    val totalActionsWidthPx = actionWidthPx * actionsLimited.size

    // 外层可见容器：宽度由父约束确定（不随内层内容膨胀），裁剪掉右侧超出部分
    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val contentMaxWidth = this.maxWidth
        val contentWidthPx = with(density) { contentMaxWidth.toPx() }

        // 整体层：内容区与操作区一起随滑动位移（宽度=内容区宽，不自膨胀）
        Box(
            modifier = Modifier
                .height(IntrinsicSize.Max)
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
        ) {
            // 内容区：占满外层可见宽度
            Box(
                modifier = Modifier
                    .width(contentMaxWidth)
                    .fillMaxHeight()
                    .pointerInput(actionsLimited.size) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                scope.launch {
                                    settleOffset(offsetX, totalActionsWidthPx)
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    settleOffset(offsetX, totalActionsWidthPx)
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                scope.launch {
                                    offsetX.snapTo((offsetX.value + dragAmount).coerceIn(-totalActionsWidthPx, 0f))
                                }
                            }
                        )
                    }
            ) {
                content()
            }
            // 操作区：定位在内容区右缘之外（超出部分，被外层裁剪隐藏），随整体层位移带出
            if (actionsLimited.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .offset { IntOffset(contentWidthPx.roundToInt(), 0) }
                        .width(actionWidth * actionsLimited.size)
                        .fillMaxHeight()
                ) {
                    actionsLimited.forEach { action ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                // 2026-09-11 排查修复：操作项原先是「内容区多高就多高」，
                                // 内容行矮（如某些紧凑行）时触摸区不足 48dp。补一个最小高度兜底；
                                // 高度仍由内容区（IntrinsicSize.Max）决定，不会把行撑高。
                                .heightIn(min = 48.dp)
                                .background(action.containerColor)
                                .clickable(enabled = action.enabled) {
                                    action.onClick()
                                    scope.launch {
                                        offsetX.animateTo(0f, animationSpec = tween(150))
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = action.label,
                                tint = action.iconTint,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 兼容封装：默认单操作（删除/锁定），内部委托给 [SwipeActionsBox]。
 * [enabled]=false 时仍可左滑查看，但操作区灰显锁定、不可点击（如内置账户不可删除）。
 */
@Composable
fun SwipeToDeleteBox(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    deleteWidth: Dp = 56.dp,
    deleteLabel: String = "删除",
    lockedLabel: String = "锁定",
    onDelete: () -> Unit,
    content: @Composable () -> Unit
) {
    val action = if (enabled) {
        SwipeAction(
            icon = Icons.Filled.DeleteOutline,
            label = deleteLabel,
            containerColor = DeleteContainerColor,
            iconTint = Color.White,
            onClick = onDelete
        )
    } else {
        SwipeAction(
            icon = Icons.Filled.Lock,
            label = lockedLabel,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            iconTint = MaterialTheme.colorScheme.outline,
            enabled = false,
            onClick = {}
        )
    }
    SwipeActionsBox(modifier = modifier, actions = listOf(action), actionWidth = deleteWidth) {
        content()
    }
}

/** 删除操作区警示背景色（Material Red 700），深浅色模式一致；多处左滑操作区共用一份 */
internal val DeleteContainerColor = Color(0xFFD32F2F)

/** 松手后按位移阈值归位：超过 40% 停留展开，否则回弹原状 */
private suspend fun settleOffset(offsetX: Animatable<Float, *>, totalWidthPx: Float) {
    val target = if (offsetX.value < -totalWidthPx * 0.4f) -totalWidthPx else 0f
    offsetX.animateTo(target, animationSpec = tween(150))
}
