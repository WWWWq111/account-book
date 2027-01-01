package com.example.accountbook.ui.bills

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.RecordListItem
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import com.example.accountbook.util.Formatters

/**
 * 暂存账单列表项（2026-12-03 批次 39 / R5，2026-12-04 改红点位置）。
 *
 * 红点叠在**分类图标右上角**、「暂存」做成时间行 inline 标签。
 * 左侧另开一列（原来 44dp）会把每行内容整体右移、行宽变窄，账单页与首页都会被挤。
 * 金额仍按语义色显示。
 */
@Composable
internal fun SuspendedRecordListItem(
    bill: SuspendedBill,
    category: Category?,
    accountLabel: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 快速定位命中：短暂高亮（2026-12-06）。只对已组合到屏幕上的行生效，等同「一屏内多条一起亮」 */
    highlighted: Boolean = false
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                color = if (highlighted) MaterialTheme.colorScheme.errorContainer else Color.Transparent,
                shape = MaterialTheme.shapes.small
            )
    ) {
        RecordListItem(
            record = bill.toPreviewRecord(),
            category = category,
            accountLabel = accountLabel,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            showSuspendedDot = true,
            showSuspendedTag = true
        )
    }
}

/**
 * 暂存账单详情弹窗：字段与正式账单一致，额外显示**待解决问题**（失败原因原文），
 * 主按钮「编辑并转为正式账单」进入可编辑表单（保存成功即转正）。
 */
@Composable
internal fun SuspendedBillDetailDialog(
    bill: SuspendedBill,
    category: Category?,
    accountLabel: String?,
    toAccountLabel: String?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val isTransfer = bill.type == RecordType.TRANSFER
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    isTransfer -> "转账详情（暂存）"
                    bill.type == RecordType.INCOME -> "收入详情（暂存）"
                    else -> "支出详情（暂存）"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isTransfer) {
                    SuspendedDetailLine(label = "转出账户", value = accountLabel ?: "—")
                    SuspendedDetailLine(label = "转入账户", value = toAccountLabel ?: "—")
                } else {
                    SuspendedDetailLine(label = "分类", value = category?.name ?: "分类已删除")
                    SuspendedDetailLine(label = "账户", value = accountLabel ?: "账户已不存在")
                }
                SuspendedDetailLine(
                    label = "金额",
                    value = when {
                        isTransfer -> "¥" + Formatters.formatAmount(bill.amountFen)
                        bill.type == RecordType.INCOME -> Formatters.formatPlusAmount(bill.amountFen)
                        else -> Formatters.formatSignedAmount(bill.amountFen)
                    },
                    valueColor = when {
                        isTransfer -> MaterialTheme.colorScheme.onSurfaceVariant
                        bill.type == RecordType.INCOME -> appIncomeColor()
                        else -> appExpenseColor()
                    }
                )
                SuspendedDetailLine(label = "日期时间", value = Formatters.formatDateTime(bill.recordTime))
                bill.remark?.takeIf { it.isNotBlank() }?.let { remark ->
                    SuspendedDetailLine(label = "备注", value = remark)
                }
                // 2026-12-06：正文只留失败原因；「原因会过期 / 保存时重新校验 / 不计入统计」
                // 属于解释，收进叹号（详情是二级弹窗 → 说明弹窗为三级，故传 dialogDepth = 1）
                SuspendedDetailLine(
                    label = "待解决问题",
                    value = bill.reason,
                    valueColor = MaterialTheme.colorScheme.error,
                    hintLines = listOf(
                        "这是**入账当时**的失败原因，余额 / 账户状态 / 分类变动后可能已过期",
                        "点「编辑并转为正式账单」保存时会按**最新余额重新校验**：通过即转正并联动账户余额，不通过则继续暂存、原因就地更新",
                        "暂存账单**不计入**余额、统计、预算与报表"
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onEdit) {
                Text("编辑并转为正式账单")
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "删除",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    )
}

@Composable
private fun SuspendedDetailLine(
    label: String,
    value: String,
    valueColor: Color = Color.Unspecified,
    /** 非空时在标签右侧显示叹号说明（该行属于二级弹窗内的内容 → 说明弹窗是三级） */
    hintLines: List<String>? = null
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (hintLines != null) {
                Spacer(modifier = Modifier.width(4.dp))
                InfoHint(
                    lines = hintLines,
                    contentDescription = "待解决问题说明",
                    dialogDepth = 1
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor,
            modifier = Modifier.weight(1f)
        )
    }
}

/** 列表项复用 [RecordListItem]：把暂存账单映射成只用于展示的 Record 预览 */
private fun SuspendedBill.toPreviewRecord() = com.example.accountbook.domain.model.Record(
    id = -id,
    type = type,
    amount = amountFen,
    categoryId = categoryId ?: -1L,
    recordTime = recordTime,
    remark = remark,
    createdAt = createdAt,
    updatedAt = updatedAt,
    accountId = accountId,
    toAccountId = toAccountId
)
