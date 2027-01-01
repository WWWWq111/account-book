package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp

/**
 * 输入框右侧的「一键清空」X（2026-12-03 批次 39 / R6）。
 *
 * 口径：
 * - 只在**有内容且可编辑**时出现：空框挂一个永远不显示的 X 会白占触摸区，禁用态则不该能改。
 * - 点击 = `onValueChange("")` + 收起键盘（清空后焦点留在框里反而是骚扰），错误提示由
 *   调用方的 onValueChange 自行复位（本项目所有校验错误都在 onValueChange 里清）。
 * - 只读字段（如报表导出的日期）**不加** X。
 */

/** 单独的 X 按钮：用在 trailingIcon 已被其它图标占用的输入框里（如 API Key 的显隐眼睛） */
@Composable
internal fun ClearInputButton(
    contentDescription: String = "清空输入",
    modifier: Modifier = Modifier.size(40.dp),
    onClear: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    IconButton(
        onClick = {
            onClear()
            focusManager.clearFocus()
        },
        modifier = modifier
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = contentDescription,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 直接赋给 `trailingIcon` 的写法：`trailingIcon = clearInputTrailingIcon(value) { onValueChange("") }`
 *
 * @return 空值 / 禁用时返回 null（OutlinedTextField 会当作「没有尾部图标」）
 */
@Composable
internal fun clearInputTrailingIcon(
    value: String,
    enabled: Boolean = true,
    contentDescription: String = "清空输入",
    onClear: () -> Unit
): (@Composable () -> Unit)? = if (!enabled || value.isEmpty()) {
    null
} else {
    { ClearInputButton(contentDescription = contentDescription, onClear = onClear) }
}

/** trailingIcon 已被占用时，把 X 和原图标并排放在同一行的写法（X 在左、原图标在右） */
@Composable
internal fun ClearableTrailingRow(
    value: String,
    enabled: Boolean = true,
    onClear: () -> Unit,
    trailing: @Composable () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (enabled && value.isNotEmpty()) {
            ClearInputButton(onClear = onClear)
        }
        trailing()
    }
}
