package com.example.accountbook.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.util.Formatters

/**
 * 账单列表项：分类图标 + 分类名/备注 + 时间 + 金额；金额下方展示账户标签（父级·子级）。
 *
 * 暂存账单（2026-12-04）：`showSuspendedDot` 把红点叠在**分类图标右上角**（不另开一列、不改变行宽），
 * `showSuspendedTag` 在时间行内联「暂存」标签——红点在左会让所有行整体右移，账单页与首页都会变窄。
 */
@Composable
fun RecordListItem(
    record: Record,
    category: Category?,
    accountLabel: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showSuspendedDot: Boolean = false,
    showSuspendedTag: Boolean = false
) {
    val isTransfer = record.type == RecordType.TRANSFER
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(40.dp)) {
            CategoryIcon(category = category ?: Category(id = -1L, name = "未知", icon = "category", colorHex = "#FF78909C", type = com.example.accountbook.domain.model.CategoryType.GENERAL))
            if (showSuspendedDot) {
                RedDot(
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = 2.dp),
                    color = MaterialTheme.colorScheme.error,
                    contentDescription = "暂存账单，未入账"
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category?.name ?: "未知分类",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            record.remark?.takeIf { it.isNotBlank() }?.let { remark ->
                Text(
                    text = remark,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // 2026-09-11 排查修复：只设 maxLines 不设 overflow 是「硬切」，末字被拦腰截断
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = Formatters.formatDateTime(record.recordTime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (showSuspendedTag) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "暂存",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
            val isIncome = record.type == RecordType.INCOME
            Text(
                // 收入绿色「+¥x」、支出红色「-¥x」、转账中性色「¥x」（不计入收支）
                text = when {
                    isIncome -> Formatters.formatPlusAmount(record.amount)
                    isTransfer -> "¥${Formatters.formatAmount(record.amount)}"
                    else -> Formatters.formatSignedAmount(record.amount)
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                // 2026-09-11 排查修复：金额长（大额 + 千分位）时会换行把行高撑起来，同一列表里行高参差。
                // 限定单行 + 省略号：只写 maxLines = 1 时默认不换行但会硬裁末位数字，看不到「被截断」的迹象；
                // 不用 softWrap = false——那会让超长金额按自身固有宽度测量、溢出到左侧分类列上
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = when {
                    isIncome -> appIncomeColor()
                    isTransfer -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> appExpenseColor()
                }
            )
            // 转账行的转入账户改在详情弹窗查看（v5.3.0），此处只显示转出账户标签
            accountLabel?.takeIf { it.isNotBlank() }?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // 2026-09-11 排查修复：「父级 · 子级」层级标签很长（如「支付宝 · 花呗分期专享额度」），
                    // 原来只写了 maxLines = 1 会硬切文字，补上省略号
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
