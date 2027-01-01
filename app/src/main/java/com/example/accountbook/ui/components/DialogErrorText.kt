package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 弹窗内错误提示（v5.4.0）：**就近的常驻红字**。
 *
 * 与 [DialogErrorBanner] 的分工（2026-09-11 定稿）：
 * - **提交失败 / 必填缺失** 等「刚才那一下为什么没成功」→ 顶部 [DialogErrorBanner]（醒目、滚动区之外，第一眼可见）；
 * - **字段级常驻说明**（例如某个输入的格式要求）→ 本组件，跟在对应字段附近，随内容滚动。
 *
 * 注意：**不要把实时校验文案经组合期传进来**——本组件按「传入即渲染」工作，
 * 若将来把逐键校验的文案接上，会出现「每敲一个字符弹一次红字」的抖动。
 *
 * 为什么不用应用级居中提示：已实测（雷电 API 28）——`Popup` 是挂在 Activity 窗口上的子窗口，
 * 而 `AlertDialog` 是独立应用窗口且创建更晚，居中提示**永远在弹窗之下**（像素采样可证），
 * 因此弹窗内的提示只能在弹窗自己的窗口内做到醒目。页面级（无弹窗）的提示走 [AppToastHost]。
 *
 * @param message null / 空白时不渲染（不占位）
 * @param isError true = 错误色（红），false = 弱化的辅助说明
 */
@Composable
fun DialogErrorText(
    message: String?,
    modifier: Modifier = Modifier,
    isError: Boolean = true
) {
    if (message.isNullOrBlank()) return
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}
