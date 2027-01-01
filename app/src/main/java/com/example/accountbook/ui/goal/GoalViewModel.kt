package com.example.accountbook.ui.goal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.GoalRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.GoalPeriodType
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.usecase.GoalCalculator
import com.example.accountbook.domain.usecase.GoalSummary
import com.example.accountbook.domain.usecase.GoalTrend
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate

/** 单个目标的展示数据（目标 + 实时进度） */
data class GoalRow(
    val goal: Goal,
    val summary: GoalSummary,
    val achieved: Boolean,
    val over: Boolean,
    /** 攒钱目标达成趋势（A4）；非攒钱目标为 null */
    val trend: GoalTrend? = null
)

data class GoalUiState(
    val rows: List<GoalRow> = emptyList(),
    val accounts: List<Account> = emptyList(),
    /** 全部分类（2026-10-17 批次 29 / R2 二期）：编辑弹窗「统计分类范围」的候选 */
    val categories: List<Category> = emptyList(),
    /**
     * 账户选择三态（2026-09-24 批次 20 R2）：编辑目标弹窗的账户 chip 按它渲染
     * （只图标 / 只文字 / 图标+文字）。默认 = 图标+文字，与设置页同源。
     */
    val iconDisplayMode: IconDisplayMode = IconDisplayMode.DEFAULT
) {
    /** 进行中的目标（未完成）：首页卡与开屏概览取它 */
    val active: List<GoalRow> get() = rows.filter { !it.goal.isCompleted }
}

/** 目标 + 账户 + 账单 → 展示行（**纯函数**，单测直接调） */
internal fun buildGoalRows(
    goals: List<Goal>,
    accounts: List<Account>,
    records: List<Record>,
    today: LocalDate
): List<GoalRow> {
    // 趋势一次遍历算出全部目标（2026-12-06）：不要每行再各扫一遍账单
    val trends = GoalCalculator.trends(goals, accounts, records, today)
    return goals.map { goal ->
        val summary = GoalCalculator.summary(goal, accounts, records, today)
        GoalRow(
            goal = goal,
            summary = summary,
            achieved = GoalCalculator.isAchieved(goal, summary),
            over = GoalCalculator.isOver(goal, summary),
            trend = trends[goal.id]
        )
    }
}

/** 目标表单的字段：校验失败时把提示显示在**对应表单旁边**，而不是统一堆在弹窗底部 */
enum class GoalField { TITLE, NOTE, AMOUNT, PERIOD, PERIOD_DAYS, ACCOUNTS, REMIND, DATE }

/** 一条目标校验失败：出问题的字段 + 就地展示的文案 */
data class GoalValidationError(val field: GoalField, val message: String)

/**
 * 保存前校验（**纯函数**，便于单测）：返回 null = 通过，否则返回「字段 + 文案」。
 *
 * 与 AGENTS 的「不许静默失败或静默截断」一致：所有越界都报错，不在这里 clamp 后照常落库。
 * 带字段是为了让弹窗把提示渲染在对应输入框下面（参考账号/分类弹窗的 `DialogErrorText` 用法）。
 */
internal fun validateGoal(goal: Goal): GoalValidationError? {
    val title = goal.title.trim()
    if (title.isEmpty()) return GoalValidationError(GoalField.TITLE, "请输入目标名称")
    if (title.length > 30) return GoalValidationError(GoalField.TITLE, "目标名称不超过 30 个字")
    if ((goal.note?.length ?: 0) > 500) {
        return GoalValidationError(GoalField.NOTE, "备注不超过 500 个字")
    }
    if (goal.accountIds.size > GoalCalculator.MAX_GOAL_ACCOUNTS) {
        return GoalValidationError(
            GoalField.ACCOUNTS,
            "关联账户不超过 " + GoalCalculator.MAX_GOAL_ACCOUNTS + " 个"
        )
    }
    if (goal.remindEveryDays !in 0..GoalCalculator.MAX_REMIND_EVERY_DAYS) {
        return GoalValidationError(
            GoalField.REMIND,
            "提醒频率需在 0–" + GoalCalculator.MAX_REMIND_EVERY_DAYS + " 天之间"
        )
    }
    if (goal.startDate != null && goal.deadline != null && !goal.deadline!!.isAfter(goal.startDate)) {
        return GoalValidationError(GoalField.DATE, "截止日需晚于起始日")
    }
    when (goal.kind) {
        GoalKind.TEXT -> Unit
        GoalKind.SAVINGS -> {
            if (goal.targetAmount == null || goal.targetAmount!! <= 0L) {
                return GoalValidationError(GoalField.AMOUNT, "请输入储蓄目标金额")
            }
            if (goal.accountIds.isEmpty()) {
                return GoalValidationError(GoalField.ACCOUNTS, "请至少选择一个账户")
            }
        }

        GoalKind.SPEND_CAP -> {
            if (goal.targetAmount == null || goal.targetAmount!! <= 0L) {
                return GoalValidationError(GoalField.AMOUNT, "请输入消费上限金额")
            }
            if (goal.periodType == GoalPeriodType.NONE) {
                return GoalValidationError(GoalField.PERIOD, "请选择统计周期")
            }
            if (goal.periodType == GoalPeriodType.CUSTOM &&
                goal.periodDays !in 1..GoalCalculator.MAX_CUSTOM_PERIOD_DAYS
            ) {
                return GoalValidationError(
                    GoalField.PERIOD_DAYS,
                    "自定义周期天数需在 1–" + GoalCalculator.MAX_CUSTOM_PERIOD_DAYS + " 之间"
                )
            }
        }
    }
    return null
}

/**
 * 目标管理数据源（2026-09-16 需求 2）：读库 → 调纯函数算进度 → 暴露状态。
 * 变更（保存/删除/完成）失败文案通过回调交回弹窗就地展示（弹窗是独立窗口，应用级提示会被挡住）。
 */
class GoalViewModel(
    private val goalRepository: GoalRepository,
    private val accountRepository: AccountRepository,
    private val recordRepository: RecordRepository,
    /** 分类仓库（2026-10-17 批次 29 / R2 二期「分类预算」）：编辑弹窗的统计分类范围选择用 */
    private val categoryRepository: CategoryRepository,
    /**
     * 账户选择三态（2026-09-24 批次 20 R2）：编辑目标弹窗「统计账户范围 / 关联账户」的
     * 账户 chip 按它渲染。默认 = 图标+文字，既有构造点（含单测）不传也能编译且行为不变。
     */
    private val iconDisplayMode: Flow<IconDisplayMode> = flowOf(IconDisplayMode.DEFAULT),
    /** 派生状态重算所用调度器：默认后台线程，测试注入 TestDispatcher 保证确定性 */
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val today = MutableStateFlow(LocalDate.now())

    val state: StateFlow<GoalUiState> = combine(
        goalRepository.observeAll(),
        accountRepository.observeAll(),
        // 第 3 路合并「账单 + 分类」：kotlinx 的 combine 只提供到 5 路带类型参数的重载
        combine(recordRepository.observeAll(), categoryRepository.observeAll()) { records, categories ->
            records to categories
        },
        today,
        iconDisplayMode
    ) { goals, accounts, recordsAndCategories, day, mode ->
        val (records, categories) = recordsAndCategories
        GoalUiState(
            rows = buildGoalRows(goals, accounts, records, day),
            accounts = accounts,
            // 分类范围只列**已启用的支出分类**：预算只统计支出，列收入分类只会让人选了却看不到任何数
            categories = categories.filter { it.type == CategoryType.EXPENSE && it.enabled },
            iconDisplayMode = mode
        )
    }
        .flowOn(computeDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalUiState())

    /** 跨天校正（消费上限的本周期窗口要跟着「今天」走） */
    fun syncToday(day: LocalDate = LocalDate.now()) {
        if (today.value != day) today.value = day
    }

    fun save(goal: Goal, onResult: (String?) -> Unit) {
        val error = validateGoal(goal)
        if (error != null) {
            onResult(error.message)
            return
        }
        viewModelScope.launch {
            var failure: String? = null
            runCatching {
                val now = Instant.now()
                if (goal.id == 0L) {
                    goalRepository.insert(goal.copy(updatedAt = now))
                } else {
                    goalRepository.update(goal.copy(updatedAt = now))
                }
            }.onFailure { failure = "保存失败：" + (it.message ?: "未知错误") }
            if (failure == null) autoCompleteIfAchieved(goal)
            onResult(failure)
        }
    }

    /**
     * 攒钱目标保存后若已达成，补写完成时间（2026-09-16 用户确认：自然达成自动写完成）。
     *
     * 覆盖「新建时账户里已有金额、建完就已达成」这种情况；记账路径的自动完成在
     * `GoalReachNotifier` 里（它同时负责弹窗与去重）。
     */
    private suspend fun autoCompleteIfAchieved(goal: Goal) {
        if (goal.kind != GoalKind.SAVINGS || goal.isCompleted) return
        runCatching {
            val summary = GoalCalculator.summary(
                goal, accountRepository.getAll(), recordRepository.getAll(), LocalDate.now()
            )
            if (GoalCalculator.isAchieved(goal, summary)) {
                val now = Instant.now()
                goalRepository.update(goal.copy(completedAt = now, updatedAt = now))
            }
        }
    }

    fun delete(goalId: Long, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val failure = runCatching { goalRepository.delete(goalId) }
                .exceptionOrNull()?.let { "删除失败：" + (it.message ?: "未知错误") }
            onResult(failure)
        }
    }

    /** 标记完成 / 恢复进行中 */
    fun setCompleted(goal: Goal, completed: Boolean, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val updated = goal.copy(
                completedAt = if (completed) Instant.now() else null,
                updatedAt = Instant.now()
            )
            val failure = runCatching { goalRepository.update(updated) }
                .exceptionOrNull()?.let { "更新失败：" + (it.message ?: "未知错误") }
            onResult(failure)
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                GoalViewModel(
                    goalRepository = app.container.goalRepository,
                    accountRepository = app.container.accountRepository,
                    categoryRepository = app.container.categoryRepository,
                    recordRepository = app.container.recordRepository,
                    // R2：编辑目标弹窗的账户选择三态与设置页同源（DataStore 偏好流）
                    iconDisplayMode = app.container.preferencesRepository.preferences
                        .map { it.iconDisplayMode }
                )
            }
        }
    }
}
