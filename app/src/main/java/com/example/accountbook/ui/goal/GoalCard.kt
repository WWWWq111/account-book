package com.example.accountbook.ui.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.GoalDisplayMode
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.usecase.GoalCalculator
import com.example.accountbook.ui.theme.appIncomeColor
import com.example.accountbook.util.Formatters

@Composable
internal fun GoalCard(
    row: GoalRow,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleComplete: (Boolean) -> Unit
) {
    val goal = row.goal
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = goal.title.ifBlank { "未命名目标" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = goal.kind.tag,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (goal.isCompleted) {
                Spacer(Modifier.height(4.dp))
                // 完成时间记在 completedAt（随备份导出），这里显示出来
                val completedAt = goal.completedAt
                Text(
                    text = if (completedAt != null) {
                        "已完成 · " + Formatters.formatDate(completedAt)
                    } else {
                        "已完成"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = appIncomeColor()
                )
            } else if (row.achieved) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "已达成",
                    style = MaterialTheme.typography.bodySmall,
                    color = appIncomeColor()
                )
            }

            GoalProgressContent(row)

            if (!goal.note.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = goal.note!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 消费上限按周期滚动，不提供「完成」（否则会误停提醒）
                if (goal.kind != GoalKind.SPEND_CAP) {
                    // 完成按钮改为「打勾」图标，点击后变绿（2026-09-16 反馈）；
                    // 已达成的攒钱目标同样按完成态着色
                    val done = goal.isCompleted || row.achieved
                    IconButton(onClick = { onToggleComplete(!goal.isCompleted) }) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = if (goal.isCompleted) "恢复进行中" else "标记完成",
                            tint = if (done) appIncomeColor() else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = "编辑目标")
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "删除目标",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun GoalProgressContent(row: GoalRow) {
    val goal = row.goal
    val summary = row.summary
    // 目标管理页也按同一个「首页显示」渲染（2026-09-18 用户要求，与首页卡效果一致）：
    // 数值 → 只给数字；进度条 → 条 + 剩余文案。回落规则仍只有一处 GoalCalculator.displayMode（自由目标 → 数值）。
    val progress = GoalCalculator.displayMode(goal) == GoalDisplayMode.PROGRESS
    when (goal.kind) {
        GoalKind.TEXT -> Unit

        GoalKind.SAVINGS -> {
            Spacer(Modifier.height(8.dp))
            if (summary.accountsMissing) {
                Text(
                    text = "关联账户已删除，进度按 0 计算",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                val target = summary.target ?: 0L
                if (progress && target > 0L) {
                    GoalProgressBar(
                        fraction = GoalCalculator.barFraction(summary),
                        tone = GoalProgressTone.SAVINGS,
                        state = if (row.achieved) GoalProgressState.ACHIEVED else GoalProgressState.NORMAL
                    )
                } else {
                    Text(
                        text = "已存 ¥" + Formatters.formatAmount(summary.current ?: 0L) +
                            " / ¥" + Formatters.formatAmount(target),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
                GoalRemainingLine(row)
                GoalTrendLine(row)
            }
        }

        GoalKind.SPEND_CAP -> {
            Spacer(Modifier.height(8.dp))
            val target = summary.target ?: 0L
            val spent = summary.current ?: 0L
            if (progress && target > 0L) {
                GoalProgressBar(
                    fraction = GoalCalculator.barFraction(summary),
                    tone = GoalProgressTone.CAP,
                    state = if (row.over) GoalProgressState.OVER else GoalProgressState.NORMAL
                )
            } else {
                Text(
                    text = "本期已花 ¥" + Formatters.formatAmount(spent) +
                        " / ¥" + Formatters.formatAmount(target),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (row.over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
            }
            // 超支与剩余统一由 remainingLabel 给文案（既不静默截断，也不重复显示两遍）
            GoalRemainingLine(row)
            if (summary.periodStart != null && summary.periodEnd != null) {
                Text(
                    text = "周期 " + Formatters.formatDate(summary.periodStart!!) +
                        " ~ " + Formatters.formatDate(summary.periodEnd!!),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun GoalTrendLine(row: GoalRow) {
    // A4：只对攒钱目标、且未达成时给趋势估算；文案口径（过去 30 天账单净额）由
    // GoalCalculator.trendLabel 统一给出，这里不拼字符串。
    val text = GoalCalculator.trendLabel(row.trend) ?: return
    Spacer(Modifier.height(4.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun GoalRemainingLine(row: GoalRow) {
    // 攒钱目标达成时上面已经有「已达成」一行，这里不重复
    if (row.achieved) return
    val text = GoalCalculator.remainingLabel(row.goal, row.summary) ?: return
    Spacer(Modifier.height(4.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (row.over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}
