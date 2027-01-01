package com.example.accountbook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.IconTextChip
import com.example.accountbook.ui.components.InfoHint

/**
 * 「图标显示」弹窗（2026-11-27 批次 37 / B6：从「功能开关」弹窗独立出来）。
 *
 * 为什么独立：它是**三选一互斥**而不是开关，原先挤在功能开关弹窗里，既让「一次写整组」把无关偏好
 * 一起写回旧值，也让那个弹窗同时承担「开关 + 单选 + 说明」三件事。独立后设置页入口与
 * 「首页卡片」「首页金额统计」并列，语义一致。
 *
 * 从页面打开 → 屏幕上只有它一层 → 一级弹窗（系统 AlertDialog）；草稿态 + 「确认」才生效，
 * 不改任何金额故无强制提醒（与「首页卡片」「排除清单」同一口径）。未改动点「确认」直接关闭（D7）。
 */
@Composable
internal fun IconDisplayDialog(
    current: IconDisplayMode,
    onConfirm: (IconDisplayMode) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(current) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "图标显示",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                InfoHint(
                    lines = listOf(
                        "作用于记账页的账户与分类选择、账单页的分类筛选，以及编辑目标、还款弹窗的账户选择",
                        "只影响列表里「图标 / 文字」怎么显示，不改变任何金额与账目数据"
                    ),
                    contentDescription = "图标显示说明",
                    dialogDepth = 1    // 本弹窗是一级 → 本说明弹窗为二级
                )
            }
        },
        text = {
            // 三个 chip **本身就是可点选项**（示例即按钮），选中态由 IconTextChip 的主色描边 + 18% 容器体现
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconDisplayMode.entries.forEach { mode ->
                    IconDisplayModeOptionChip(
                        mode = mode,
                        selected = draft == mode,
                        onClick = { draft = mode }
                    )
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确认",
                onClick = {
                    // 没有改动：静默关闭，不写库、不提示（D7「未改动不提示」）
                    if (draft == current) onDismiss() else onConfirm(draft)
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}

/**
 * 三态**可点选项** chip（2026-09-24 批次 17 R7 起为说明示例；批次 18 R2-2 改为选项本体）。
 *
 * 「示例即按钮」：三个 chip 直接就是互斥选项，选中态由 [IconTextChip] 的主色描边 + 18% 容器体现，
 * 没有第二排文字 FilterChip，也没有独立预览行。三态判定收口到 [IconTextChip]（批次 20 D1 / R1），
 * 与真实列表同源，示例与实际表现不会分叉。
 * 「只图标」这一项没有可见文字，靠 [semantics] 的 contentDescription 与选中态区分——此时图标
 * 自身 desc 为 null，desc 由本处提供，是选项控件的无障碍需要。
 */
@Composable
private fun IconDisplayModeOptionChip(
    mode: IconDisplayMode,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tint = MaterialTheme.colorScheme.primary
    IconTextChip(
        mode = mode,
        label = "账户",
        selected = selected,
        accentColor = tint,
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = mode.label },
        icon = {
            Icon(
                imageVector = Icons.Filled.AccountBalanceWallet,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
    )
}
