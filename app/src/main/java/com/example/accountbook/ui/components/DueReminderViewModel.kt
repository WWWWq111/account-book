package com.example.accountbook.ui.components

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.data.preferences.UserPreferences
import com.example.accountbook.data.preferences.UserPreferencesRepository
import com.example.accountbook.data.preferences.dismissedReminderKeysOn
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.GoalRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.usecase.GoalCalculator
import com.example.accountbook.util.DueReminder
import com.example.accountbook.util.DueReminders
import com.example.accountbook.util.GoalReminderInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * 到期提醒界面状态。
 *
 * 2026-09-24 复核：原先的 `leadDays`（提前天数）随「提前 N 天」链路整体删除——
 * 目标提醒按自己的频率口径，不看提前天数。
 */
data class DueReminderUiState(
    /** 用户是否开启到期提醒（设置页开关） */
    val enabled: Boolean = true,
    /** 当前应展示的提醒（已排序、已剔除用户今天关闭过的） */
    val reminders: List<DueReminder> = emptyList()
)

/**
 * 由账户 / 账单 / 目标 / 偏好算出到期提醒（**纯函数**，单测直接调它）。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：信用还款日 / 出账日 / 分期到期三类提醒整体下线，
 * 这里只剩目标提醒——它需要账户与账单来算目标进度（`GoalCalculator.summary`）。
 */
internal fun buildDueReminderState(
    accounts: List<Account>,
    records: List<Record>,
    prefs: UserPreferences,
    today: LocalDate,
    /** 目标（2026-09-16 需求 2）：默认空，老调用点与单测不受影响 */
    goals: List<Goal> = emptyList()
): DueReminderUiState {
    if (!prefs.dueReminderEnabled) return DueReminderUiState(enabled = false)

    val zone = ZoneId.systemDefault()

    // 目标提醒（2026-09-16 需求 2）：只有「目标功能开启 + 未完成 + 设了提醒频率」才参与；
    // 与「到期提醒」总开关共用同一条提示条，因此同样受它约束。
    val goalInputs = if (!prefs.goalEnabled) {
        emptyList()
    } else {
        goals.filter { !it.isCompleted && it.remindEveryDays > 0 }.mapNotNull { goal ->
            val summary = GoalCalculator.summary(goal, accounts, records, today, zone)
            // 已达成的攒钱目标不再提醒（与手动点「完成」同一表现），避免一直提醒已经攒够的目标
            if (GoalCalculator.isAchieved(goal, summary)) return@mapNotNull null
            GoalReminderInput(
                goalId = goal.id,
                title = goal.title,
                remindEveryDays = goal.remindEveryDays,
                anchor = goal.startDate ?: today,
                detail = GoalCalculator.reminderDetail(goal, summary),
                isOver = GoalCalculator.isOver(goal, summary)
            )
        }
    }

    return DueReminderUiState(
        enabled = true,
        reminders = DueReminders.build(
            today = today,
            dismissedKeys = prefs.dismissedReminderKeysOn(today),
            goals = goalInputs
        )
    )
}

/**
 * 到期提醒数据源（2026-09-13 第三批 A4）：首页与账户页顶部提示条共用。
 *
 * 只做「读库 → 调纯函数 → 暴露状态 → 落关闭记录」；两个页面各持一个实例（各自跟随目的地生命周期），
 * 计算是本地聚合，开销可忽略。
 */
class DueReminderViewModel(
    private val accountRepository: AccountRepository,
    private val recordRepository: RecordRepository,
    /** 目标（2026-09-16 需求 2）：当前唯一的提醒类型 */
    private val goalRepository: GoalRepository,
    private val preferencesRepository: UserPreferencesRepository,
    /** 聚合重算所用调度器：默认后台线程，测试注入 TestDispatcher 保证确定性 */
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    /** 手动重算触发源（跨天后由页面调用 [syncToday] 自增） */
    private val refreshTrigger = MutableStateFlow(0)

    /** 已校正过的「今天」（null = 还没校正过，用系统日期） */
    private var currentDay: LocalDate? = null

    /** 账目侧的数据（combine 最多 5 个参数，先归成一组再与偏好、刷新信号合并） */
    private data class LedgerData(
        val accounts: List<Account>,
        val records: List<Record>,
        val goals: List<Goal>
    )

    private val ledgerData = combine(
        accountRepository.observeAll(),
        recordRepository.observeAll(),
        goalRepository.observeAll()
    ) { accounts, records, goals ->
        LedgerData(accounts, records, goals)
    }

    val uiState: StateFlow<DueReminderUiState> = combine(
        ledgerData,
        preferencesRepository.preferences,
        refreshTrigger
    ) { ledger, prefs, _ ->
        buildDueReminderState(
            accounts = ledger.accounts,
            records = ledger.records,
            prefs = prefs,
            today = currentDay ?: LocalDate.now(),
            goals = ledger.goals
        )
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = DueReminderUiState()
        )

    /** 关闭一条提醒（当天不再出现；跨天自动重新提醒） */
    fun dismiss(key: String) {
        val today = currentDay ?: LocalDate.now()
        viewModelScope.launch { preferencesRepository.dismissReminder(key, today) }
    }

    /** 跨天校正：日期变了才重算（与首页/账户页 `DayRolloverEffect` 同一约定） */
    fun syncToday(today: LocalDate = LocalDate.now()) {
        if (currentDay == today) return
        currentDay = today
        refreshTrigger.value++
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                DueReminderViewModel(
                    accountRepository = app.container.accountRepository,
                    recordRepository = app.container.recordRepository,
                    goalRepository = app.container.goalRepository,
                    preferencesRepository = app.container.preferencesRepository
                )
            }
        }
    }
}
