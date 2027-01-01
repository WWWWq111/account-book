package com.example.accountbook.ui.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.GoalPeriodType
import com.example.accountbook.domain.usecase.GoalCalculator
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.EmptyState
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.ui.components.ToastSeverity
import java.time.LocalDate

/** 新增目标的初始值（起算日默认今天，便于提醒频率从今天算起） */
private fun newGoal(): Goal = Goal(
    title = "",
    // 2026-09-18 修复：默认类型必须是「可选类型」之一。此前默认 TEXT（自由目标），而 TEXT 已随 D5
    // 停用、不在 SELECTABLE_KINDS 里，于是新建弹窗一打开就显示「自由目标已停用…只能改名称与备注」
    // 且没有「目标金额」字段，与下方就能选类型自相矛盾。默认攒钱目标 = 第一个可选类型。
    kind = GoalKind.SAVINGS,
    periodType = GoalPeriodType.NONE,
    startDate = LocalDate.now()
)

/**
 * 目标管理页（2026-09-16 需求 2）。
 *
 * 与「账户管理 / 分类管理」同一形态：列表 + 右下角新增 + 行内编辑/删除/完成；
 * 进度由 GoalViewModel 调 GoalCalculator 实时算出（消费上限的周期窗口随「今天」滚动）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalScreen(container: AppContainer, onBack: () -> Unit) {
    val viewModel: GoalViewModel = viewModel(factory = GoalViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toast = LocalAppToast.current

    var editing by remember { mutableStateOf<Goal?>(null) }
    var deleting by remember { mutableStateOf<Goal?>(null) }
    /** 删除失败要在删除弹窗内就地提示（弹窗是独立窗口，应用级提示会被挡住） */
    var deleteError by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("目标") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = newGoal() }) {
                Icon(Icons.Filled.Add, contentDescription = "新增目标")
            }
        }
    ) { padding ->
        if (state.rows.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                EmptyState("暂无目标，点击右下角添加")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.rows, key = { it.goal.id }) { row ->
                    GoalCard(
                        row = row,
                        onEdit = { editing = row.goal },
                        onDelete = {
                            deleteError = null
                            deleting = row.goal
                        },
                        onToggleComplete = { completed ->
                            viewModel.setCompleted(row.goal, completed) { error ->
                                toast?.showOrIgnore(
                                    error ?: if (completed) "目标已完成" else "目标已恢复",
                                    if (error == null) ToastSeverity.SUCCESS else ToastSeverity.ERROR
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    editing?.let { goal ->
        GoalEditDialog(
            initial = goal,
            accounts = state.accounts,
            categories = state.categories,
            // R2：账户选择三态从 ViewModel 状态传入，与记账页 / 账单页同源
            iconDisplayMode = state.iconDisplayMode,
            onSave = { draft, report -> viewModel.save(draft) { error -> report(error) } },
            onDismiss = { editing = null }
        )
    }

    deleting?.let { goal ->
        AlertDialog(
            onDismissRequest = {
                deleting = null
                deleteError = null
            },
            title = { Text("删除目标") },
            text = {
                Column {
                    Text("确认删除「" + goal.title + "」？删除后不可撤销。")
                    DialogErrorText(deleteError)
                }
            },
            confirmButton = {
                AppCapsuleButton(
                    text = "删除",
                    isDanger = true,
                    onClick = {
                        viewModel.delete(goal.id) { error ->
                            if (error == null) {
                                deleting = null
                                deleteError = null
                                toast?.showOrIgnore("已删除目标", ToastSeverity.SUCCESS)
                            } else {
                                deleteError = error
                            }
                        }
                    }
                )
            },
            dismissButton = {
                AppCapsuleButton(
                    text = "取消",
                    onClick = {
                        deleting = null
                        deleteError = null
                    },
                    style = AppButtonStyle.OUTLINED
                )
            }
        )
    }
}
