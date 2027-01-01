package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 「信用彻底简化」升级强提示（2026-09-24 批次 17，破坏性清理的强制告知）。
 *
 * DB v17 → v18 走**破坏性清理**（用户已确认路线①，见 `docs/20260924-需求分析.md` 第五、六节）：
 * 分期计划、出账快照与还款记录等历史结构数据在升级那一刻被永久删除，**不可恢复**。
 * 因此升级后首次进入必须弹一次不可忽略的说明——这是硬规则「破坏性清理须用户确认 + 数据已导出 +
 * 升级强提示」里的最后一条，**不许静默**（`docs/archive/数据库版本清理规则-2026-08-25.md` 第二节）。
 *
 * 只有「我知道了」一个按钮（不是二选一确认）：升级已经发生，这里只承担告知义务；
 * 点掉后由 `UserPreferencesRepository.markCreditSimplificationNoticeShown()` 落库，不再打扰。
 * 结论句原样平铺、不收进叹号（`ui/AGENTS.md` 第一节「不得收进叹号的四类」）。
 *
 * **文案口径（2026-09-24 复核）**：本弹窗只在升级**之后**出现，因此正文一律用回顾式陈述
 * （「升级时已删除…」）。**不许再写「升级前请先导出备份」这类已经不可执行的指令**——它与
 * 下一句「升级已完成、数据已删除」自相矛盾。可执行的只有「只能靠升级前导出的 JSON v8 备份恢复」。
 *
 * @param onConfirm 点「我知道了」时调用：调用方在协程里落库，并把结果回调交回本组件
 *   （`null` = 成功、非 null = 失败文案）。**落库失败时就地显示红字并保持弹窗打开**，
 *   成功才由偏好流驱动本弹窗消失（`ui/AGENTS.md` 硬规则：弹窗内触发的操作失败必须在弹窗内提示）。
 */
@Composable
fun CreditSimplificationNoticeDialog(onConfirm: ((String?) -> Unit) -> Unit) {
    // 落库失败文案（null = 无错误）：本地状态。失败必须留在弹窗里——应用级居中提示会被
    // 独立窗口的 AlertDialog 整个挡住（见 DialogErrorText 的说明），所以只能在弹窗内提示。
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { /* 破坏性后果必须显式确认，点外部不关闭 */ },
        icon = {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(24.dp)
            )
        },
        title = {
            Text(
                text = "信用功能已彻底简化",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "升级时已删除分期计划、出账快照与还款记录等历史结构数据，且不可恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "只能靠升级前导出的 JSON v8 备份恢复；升级后再导出的备份是 v9，" +
                        "不再包含分期与出账快照。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "信用账户现在只有一个数字：剩余待还（记支出累加、还款扣减，也可手动设置）。" +
                        "出账日 / 还款日 / 本期应还 / 逾期提醒 / 分期功能均已下线。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "历史分期账单按普通信用支出处理：可照常查看与删除，删除时只回补本金" +
                        "（分期利息数据已随升级删除，无法一并回补）。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 落库失败就地红字（null 不占位）；成功时弹窗由偏好流驱动消失，这里不会闪
                DialogErrorText(errorText)
            }
        },
        confirmButton = {
            AppCapsuleButton(text = "我知道了", onClick = { onConfirm { errorText = it } })
        }
    )
}
