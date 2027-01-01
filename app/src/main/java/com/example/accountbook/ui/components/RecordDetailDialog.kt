package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.util.Formatters

/**
 * 账单详情弹窗（v5.4.0 由「转账详情」通用化而来，账单页与首页共用）：
 * 展示该条账单的完整信息，并提供编辑 / 删除入口，替代过去「点击直接进编辑页」的跳转。
 *
 * - 支出 / 收入：分类、金额（红 −¥ / 绿 +¥）、日期时间、账户、备注；
 * - 转账：转出账户 → 转入账户、金额（中性色）、日期时间、备注，并说明不计入收支统计。
 */
@Composable
fun RecordDetailDialog(
    record: Record,
    category: Category?,
    accountLabel: String?,
    toAccountLabel: String?,
    /**
     * 编辑入口。**null = 只读模式**（2026-10-17 批次 30）：统计页只允许查看，
     * 弹窗里不出现任何操作按钮，也不存在「跳到编辑页」这条路。
     */
    onEdit: (() -> Unit)? = null,
    /** 删除入口。null = 只读模式（同上） */
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val isTransfer = record.type == RecordType.TRANSFER
    val isIncome = record.type == RecordType.INCOME
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        isTransfer -> "转账详情"
                        isIncome -> "收入详情"
                        else -> "支出详情"
                    }
                )
                // 2026-09-12：原来铺在正文末尾的转账说明收进叹号弹窗（弹窗内触发 → 二级）
                if (isTransfer) {
                    InfoHint(
                        lines = listOf(
                            "转账不计入收支统计，仅调整两个账户的余额",
                            "转出账户余额减少；转入为资产 / 储蓄时余额增加，转入为信用时待还减少"
                        ),
                        contentDescription = "转账说明",
                        dialogDepth = 1
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isTransfer) {
                    DetailLine(label = "转出账户", value = accountLabel ?: "—")
                    DetailLine(label = "转入账户", value = toAccountLabel ?: "—")
                } else {
                    DetailLine(label = "分类", value = category?.name ?: "未知分类")
                    DetailLine(label = "账户", value = accountLabel ?: "未指定账户")
                }
                DetailLine(
                    label = "金额",
                    value = when {
                        isTransfer -> "¥${Formatters.formatAmount(record.amount)}"
                        isIncome -> Formatters.formatPlusAmount(record.amount)
                        else -> Formatters.formatSignedAmount(record.amount)
                    },
                    valueColor = when {
                        isTransfer -> MaterialTheme.colorScheme.onSurfaceVariant
                        isIncome -> appIncomeColor()
                        else -> appExpenseColor()
                    }
                )
                DetailLine(label = "日期时间", value = Formatters.formatDateTime(record.recordTime))
                record.remark?.takeIf { it.isNotBlank() }?.let { remark ->
                    DetailLine(label = "备注", value = remark)
                }

            }
        },
        confirmButton = {
            // 编辑 / 删除用同义图标（v5.4.0）；不再提供「关闭」按钮——点击弹窗外部或系统返回键关闭。
            // 2026-10-17 批次 30：两个回调都为 null 时（统计页只读）整个按钮行不渲染。
            if (onEdit != null || onDelete != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    onDelete?.let { remove ->
                        IconButton(onClick = remove) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    onEdit?.let { edit ->
                        IconButton(onClick = edit) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "编辑",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun DetailLine(
    label: String,
    value: String,
    valueColor: Color = Color.Unspecified
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor
        )
    }
}
