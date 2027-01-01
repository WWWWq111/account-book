package com.example.accountbook.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 按钮风格：PRIMARY=实底主按钮，OUTLINED=描边次级按钮 */
enum class AppButtonStyle { PRIMARY, OUTLINED }

/**
 * 统一圆角胶囊按钮：所有页面/弹窗的确认/取消/动作按钮统一使用。
 * 按钮本身即点击范围（实底或描边），去除纯文字按钮；高度内定 44dp 便于触控。
 */
@Composable
fun AppCapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: AppButtonStyle = AppButtonStyle.PRIMARY,
    isDanger: Boolean = false,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(50)
    when (style) {
        AppButtonStyle.PRIMARY -> {
            Button(
                onClick = onClick,
                shape = shape,
                enabled = enabled,
                colors = if (isDanger) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = modifier.defaultMinSize(minHeight = 44.dp)
            ) { Text(text) }
        }
        AppButtonStyle.OUTLINED -> {
            OutlinedButton(
                onClick = onClick,
                shape = shape,
                enabled = enabled,
                border = BorderStroke(
                    1.dp,
                    if (isDanger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (isDanger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                ),
                modifier = modifier.defaultMinSize(minHeight = 44.dp)
            ) { Text(text) }
        }
    }
}

/**
 * 弹窗底部按钮组合：次级（取消/关闭）居左 + 主（确定/添加/删除/保存等）居右，均为胶囊样式。
 * [dismissText] 为空时只渲染主按钮。
 *
 * 宽度：不设固定宽，由文本内容决定（「外框跟随文字」），避免短文案出现大片空腔。
 */
@Composable
fun DialogButtons(
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    confirmIsDanger: Boolean = false,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dismissText != null && onDismiss != null) {
            AppCapsuleButton(
                text = dismissText,
                onClick = onDismiss,
                style = AppButtonStyle.OUTLINED
            )
        }
        AppCapsuleButton(
            text = confirmText,
            onClick = onConfirm,
            isDanger = confirmIsDanger
        )
    }
}
