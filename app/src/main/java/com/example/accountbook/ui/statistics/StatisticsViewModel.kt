package com.example.accountbook.ui.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.data.preferences.UserPreferences
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.GoalRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.data.repository.TagRepository
import com.example.accountbook.domain.model.StatisticsFilter
import com.example.accountbook.domain.usecase.StatisticsState
import com.example.accountbook.domain.usecase.SummaryCalculator
import com.example.accountbook.domain.usecase.computeStatisticsState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 统计页的**状态装配与调度**（2026-10-22 重构）：
 * 只负责订阅数据源、串行化重算、把用户动作转成状态变更；
 * 统计口径本身已下沉到 [com.example.accountbook.domain.usecase.computeStatisticsState]。
 */
class StatisticsViewModel(
    recordRepository: RecordRepository,
    categoryRepository: CategoryRepository,
    accountRepository: AccountRepository,
    /** 目标仓库：为 null 时「消费上限」分区不渲染（单测可省略） */
    goalRepository: GoalRepository? = null,
    /**
     * 标签仓库（2026-10-17 批次 29 / R2 二期）：为 null 时标签切片与标签筛选维度整体为空
     * （既有构造点不传也能编译、行为与改动前一致）。
     */
    tagRepository: TagRepository? = null,
    /**
     * 用户偏好流（2026-09-24 批次 18 R4-1）：「分类占比」图例的分类图标显示三态。
     * 默认空偏好 = 图标+文字，既有构造点（含单测）不传也能编译且行为不变。
     */
    private val preferences: Flow<UserPreferences> = flowOf(UserPreferences()),
    /** 统计重算所用调度器：默认后台线程，测试注入 TestDispatcher 保证确定性 */
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val zone = ZoneId.systemDefault()
    private val _state = MutableStateFlow(StatisticsState())
    val state: StateFlow<StatisticsState> = _state.asStateFlow()

    /** 串行化重算：多个订阅并发「读改写」同一份 state，必须串行（见 recomputeWith 注释） */
    private val recomputeMutex = Mutex()

    /**
     * 上次校正日期时用的「当天」。默认统计月份是构造时（[StatisticsState.month] 默认值）取的
     * `YearMonth.now()`，应用常驻前台跨过月末后不会自己前进，页面进入或恢复可见时用 [syncToday] 校正。
     * 初始为 null：状态里的 month 可能由测试或恢复状态注入，首次调用不视为「跨月」。
     */
    private var lastKnownDay: LocalDate? = null

    init {
        viewModelScope.launch {
            // 双月窗口 SQL 查询：订阅「上月 + 当前月」，环比无需再发起查询。
            // 切月时窗口边界变化，flatMapLatest 切换订阅
            _state.map { s ->
                val prevStart = SummaryCalculator.monthRange(s.month.minusMonths(1), zone).start
                val currentEnd = SummaryCalculator.monthRange(s.month, zone).endExclusive
                prevStart to currentEnd
            }
                .distinctUntilChanged()
                .flatMapLatest { (start, endExclusive) ->
                    recordRepository.observeInRange(start, endExclusive)
                }
                .collect { records ->
                    recomputeWith { it.copy(allRecords = records) }
                }
        }
        viewModelScope.launch {
            categoryRepository.observeAll().collect { categories ->
                recomputeWith { it.copy(categories = categories) }
            }
        }
        viewModelScope.launch {
            accountRepository.observeAll().collect { accounts ->
                recomputeWith { it.copy(accounts = accounts) }
            }
        }
        // 目标（消费预算）：只读订阅，供统计页「超支天数」分区用；仓库为 null 时整体跳过
        goalRepository?.let { repo ->
            viewModelScope.launch {
                repo.observeAll().collect { goals ->
                    recomputeWith { it.copy(goals = goals) }
                }
            }
        }
        // 标签（R2 二期）：标签本体与「账单 ↔ 标签」关联都要订阅 —— 打标/改名/删除后统计立刻联动
        tagRepository?.let { repo ->
            viewModelScope.launch {
                repo.observeAll().collect { tags ->
                    recomputeWith { it.copy(tags = tags) }
                }
            }
            viewModelScope.launch {
                repo.observeRecordTags().collect { links ->
                    recomputeWith { it.copy(recordTags = links) }
                }
            }
        }
        viewModelScope.launch {
            // 图标显示三态（R4-1）：设置页改完即时生效，无需重进统计页
            preferences.collect { prefs ->
                recomputeWith { it.copy(iconDisplayMode = prefs.iconDisplayMode) }
            }
        }
    }

    /**
     * 应用状态变更并重算派生统计。
     * 重算含多轮过滤/聚合，统一放到 computeDispatcher，
     * 避免任意一次写库都在主线程上重算（掉帧主因之一），也避免 3 个订阅各自阻塞主线程。
     *
     * 注意：3 个订阅都是「读 _state → 改 → 写回」的模式，computeDispatcher 是并行调度器，
     * 不加锁会互相覆盖（例如分类先到、账单后到却写回旧分类快照 → 分类占比恒为空）。
     * 之前重算跑在主线程上天然串行，移出主线程后必须显式串行化。
     */
    private suspend fun recomputeWith(transform: (StatisticsState) -> StatisticsState) {
        recomputeMutex.withLock {
            withContext(computeDispatcher) {
                _state.value = computeStatisticsState(transform(_state.value), zone)
            }
        }
    }

    /** 应用全局筛选（R2）：设置后全页图表联动刷新；[StatisticsFilter] 全空 = 不限 */
    fun setFilter(filter: StatisticsFilter) {
        viewModelScope.launch { recomputeWith { it.copy(filter = filter) } }
    }

    fun setMonth(month: YearMonth) {
        viewModelScope.launch { recomputeWith { it.copy(month = month) } }
    }

    fun moveMonth(offset: Long) {
        viewModelScope.launch { recomputeWith { it.copy(month = it.month.plusMonths(offset)) } }
    }

    /**
     * 2026-09-11 排查修复：跨月后校正日期基准。
     *
     * 统计页默认月份是 `YearMonth.now()`，应用常驻前台跨过月末后不会自己前进（页面仍显示上个月）。
     * 页面在进入或恢复可见时调用本方法：日期变了**且用户没有手动翻月**
     * （展示月份仍等于上次校正日期所在月）→ 月份推到新日期所在月；否则保留用户选择的月份。
     * 日期没变时是一次纯比较，直接返回。
     */
    fun syncToday(today: LocalDate = LocalDate.now()) {
        val previousDay = lastKnownDay
        lastKnownDay = today
        if (previousDay == null || today == previousDay) return
        viewModelScope.launch {
            recomputeWith { state ->
                if (YearMonth.from(state.month) == YearMonth.from(previousDay)) {
                    state.copy(month = YearMonth.from(today))
                } else {
                    state
                }
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                StatisticsViewModel(
                    recordRepository = app.container.recordRepository,
                    categoryRepository = app.container.categoryRepository,
                    accountRepository = app.container.accountRepository,
                    goalRepository = app.container.goalRepository,
                    tagRepository = app.container.tagRepository,
                    preferences = app.container.preferencesRepository.preferences
                )
            }
        }
    }
}
