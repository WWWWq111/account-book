package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 应用来源行（2026-12-07）：**「应用图标 + 内容」的唯一入口**。
 *
 * 用在任何「这里要让人一眼认出是哪个应用」的地方：待确认账单行、排除清单列表行、排除清单二级弹窗标题。
 * 只负责**布局与取图口径**，不负责取名字（名称解析仍走 `NotificationSourceLabels` / 内置名单，见调用方）：
 * - 图标尺寸 / 右间距 / 圆角全部由 [AppIcon] 统一（默认 24dp + 8dp 间距），调用方不要再写一套；
 * - [packageName] 为空、应用已卸载或包不可见时 [AppIcon] 不渲染，本组件自动退化为「只有内容」，
 *   **禁止**调用方自己 `PackageManager.getApplicationIcon` 或再写一层 if 判空；
 * - [content] 是同一行里的兄弟内容（名称、副标题、开关等），可直接用 `Modifier.weight(1f)`；
 * - 不做点击语义：点击、勾选、开关一律由内容自己挂（待确认行点整行、排除清单点名称区）。
 */
@Composable
fun AppSourceRow(
    packageName: String?,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    iconGap: Dp = 8.dp,
    content: @Composable RowScope.() -> Unit
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (!packageName.isNullOrBlank()) {
            AppIcon(
                packageName = packageName,
                size = iconSize,
                modifier = Modifier.padding(end = iconGap)
            )
        }
        content()
    }
}
