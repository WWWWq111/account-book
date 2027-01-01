package com.example.accountbook.ui.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.accountbook.di.AppContainer
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.domain.usecase.GoalCalculator
import java.time.LocalDate

/**
 * 启动目标概览弹窗（2026-09-16 需求 2 / D4-a）。
 *
 * 只列勾选「参与启动概览」的进行中目标；文案复用 [GoalCalculator.reminderDetail]（唯一来源）。
 * 一级弹窗（挂在应用根，屏幕上只有它一层），用系统 AlertDialog。
 */
@Composable
fun GoalOverviewDialog(rows: List<GoalRow>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("目标概览") },
        text = {
            DialogScrollColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { row ->
                    Column {
                        Text(
                            text = row.goal.title.ifBlank { "未命名目标" },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        val detail = GoalCalculator.reminderDetail(row.goal, row.summary)
                        Text(
                            text = detail ?: if (row.goal.isCompleted) "已完成" else "进行中",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (row.over) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(text = "知道了", onClick = onDismiss)
        }
    )
}

/**
 * 启动概览宿主：挂在 AppRoot。冷启动后每天最多展示一次（按 DataStore 里的日期记账，
 * 同一天不重复弹；跨天自然恢复）。
 *
 * 只在「目标功能开启 + 启动概览开关开启 + 今天还没展示过」时才读库计算，
 * 其余情况直接返回，不产生任何查询。
 */
@Composable
fun GoalLaunchSummaryHost(container: AppContainer) {
    val prefs by container.preferencesRepository.preferences
        .collectAsStateWithLifecycle(initialValue = null)
    var rows by remember { mutableStateOf<List<GoalRow>?>(null) }

    LaunchedEffect(prefs) {
        val current = prefs ?: return@LaunchedEffect
        if (!current.goalEnabled || !current.goalLaunchSummaryEnabled) return@LaunchedEffect
        val today = LocalDate.now()
        if (current.goalLaunchShownDate == today.toString()) return@LaunchedEffect
        // 今天已展示（即使没有参与概览的目标，也记账，避免每次偏好发射都查库）
        container.preferencesRepository.setGoalLaunchShownDate(today.toString())
        val goals = container.goalRepository.getAll().filter { !it.isCompleted && it.showOnLaunch }
        if (goals.isEmpty()) return@LaunchedEffect
        val accounts = container.accountRepository.getAll()
        val records = container.recordRepository.getAll()
        rows = buildGoalRows(goals, accounts, records, today)
    }

    rows?.let { list ->
        GoalOverviewDialog(rows = list, onDismiss = { rows = null })
    }
}
