package com.example.accountbook.ui.bills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.data.local.likeContainsPattern
import com.example.accountbook.data.preferences.UserPreferences
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.data.repository.SuspendedBillRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.domain.usecase.CategoryDeleter
import com.example.accountbook.domain.usecase.RecordDeleter
import com.example.accountbook.domain.usecase.RecordWriter
import com.example.accountbook.ui.components.BillRow
import com.example.accountbook.util.Formatters
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 列表周期 */
enum class PeriodType(val label: String) {
    DAY("按日"),
    WEEK("按周"),
    MONTH("按月")
}

data class BillsUiState(
    val period: PeriodType = PeriodType.MONTH,
    val anchor: LocalDate = LocalDate.now(),
    val categoryId: Long? = null,
    val keyword: String = "",
    /** 启用分类：筛选行展示用（停用分类不展示，减少筛选行数量） */
    /** 启用分类（未过滤）：筛选行动态化的 fallback 数据源 */
    val enabledCategories: List<Category> = emptyList(),
    /** 当前周期窗口内出现过的分类 id（SQL 查询，不随分页缩减） */
    val usedCategoryIds: Set<Long> = emptySet(),
    val categories: List<Category> = emptyList(),
    /** 全部分类：记录项分类映射与搜索用（停用分类的账单仍需显示分类名） */
    val allCategories: List<Category> = emptyList(),
    /** 全部账户：记录项账户标签展示用 */
    val accounts: List<Account> = emptyList(),
    /** 选择列表图标显示三态（2026-09-24 批次 17 R7）：只作用于分类筛选 chip */
    val iconDisplayMode: IconDisplayMode = IconDisplayMode.DEFAULT,
    /** 已加载的正式账单（首批 [loadedCount] 条，滑动加载后按批累积） */
    val visibleRecords: List<Record> = emptyList(),
    /**
     * 合并后的可见行（正式账单 + 暂存账单，按时间倒序后截断到 [loadedCount]）。
     * 2026-12-03 批次 39 / R5：暂存账单在账单页**可见但未入账**，因此不能塞进 records，
     * 这里做内存合并（不做 SQL UNION ALL，理由见需求文档 §十八）。
     */
    val groupedRows: List<Pair<LocalDate, List<BillRow>>> = emptyList(),
    /** 当前筛选条件下命中的暂存账单（已按窗口 / 分类 / 关键词过滤） */
    val totalSuspendedCount: Long = 0L,
    /** 命中的暂存账单里还有没出现在当前页的（页尾「点击加载更多」要挂红点） */
    val suspendedBeyondLoaded: Boolean = false,
    val totalExpense: Long = 0L,
    /** 当前筛选条件下的收入合计（SQL 聚合，与分页解耦） */
    val totalIncome: Long = 0L,
    /** 当前筛选条件下的总条数（页尾「已显示 X / Y 条」的分母） */
    val totalCount: Long = 0L,
    /** 当前已加载条数上限：初始 20，每次「滑动查看更多数据」再加 20 */
    val loadedCount: Int = BillsViewModel.PAGE_SIZE,
    /** 当前筛选条件下是否还有未加载的账单 */
    val hasMore: Boolean = false,
    /** 正在加载下一批（底部提示文案切换用） */
    val isLoadingMore: Boolean = false
) {
    /** 当前周期的起止日期（含） */
    val window: Pair<LocalDate, LocalDate>
        get() = when (period) {
            PeriodType.DAY -> anchor to anchor
            PeriodType.WEEK -> {
                val monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                monday to monday.plusDays(6)
            }
            PeriodType.MONTH -> {
                val month = YearMonth.from(anchor)
                month.atDay(1) to month.atEndOfMonth()
            }
        }

    val periodTitle: String
        get() {
            val (start, end) = window
            return when (period) {
                PeriodType.DAY -> Formatters.formatDate(start)
                PeriodType.WEEK -> "${Formatters.formatDate(start)} ~ ${Formatters.formatDate(end)}"
                PeriodType.MONTH -> Formatters.formatMonth(YearMonth.from(start))
            }
        }
}

/** 账单页查询参数（窗口 + 筛选 + 分页），任一字段变化即重订阅 */
private data class BillsQuery(
    val start: Instant,
    val endExclusive: Instant,
    val categoryId: Long?,
    /** 已转义的 LIKE 模式串（空串 = 不带关键词筛选），由 [likeContainsPattern] 生成 */
    val pattern: String,
    val limit: Int
)

/**
 * 账单页默认周期锚点是否应跟随日期前进（纯函数，便于单测）。
 *
 * 2026-09-11 排查修复：页面常驻前台跨过零点后 `anchor` 仍停在旧日期，
 * 「按日/按周/按月」窗口与账单一动不动。规则是**只在用户没主动翻页时跟随**：
 * 仅当旧锚点仍落在「旧日期所属的那一格」（同一日 / 同一周 / 同一月）才把锚点推到新日期，
 * 否则说明用户手动选过日期（例如回看上月账单），不能把他的选择冲掉。
 *
 * `today` 是校正后的新日期（调用方传入，不在这里调 `LocalDate.now()`，否则单测无法注入日期）；
 * `previousDay` 是上次校正时的日期，只用于判断「旧锚点是否还在旧的那一格」。
 */
internal fun anchorFollowingToday(
    anchor: LocalDate,
    today: LocalDate,
    previousDay: LocalDate,
    period: PeriodType
): LocalDate? {
    val follows = when (period) {
        PeriodType.DAY -> anchor == previousDay
        PeriodType.WEEK -> anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) ==
            previousDay.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        PeriodType.MONTH -> YearMonth.from(anchor) == YearMonth.from(previousDay)
    }
    return if (follows) today else null
}

/**
 * 周期锚点归一化（2026-09-16 需求 3 / D10，纯函数便于单测）。
 *
 * 按周时把任意日期落到**所在周的周一**：锚点恒等于窗口起点，「上一周/下一周」翻页、
 * 标题范围、以及从「按周」切到「按日」时的展示都更直观（此前锚点保留用户点的星期几，
 * 会出现「在同一周内换一天、界面完全没变化」的无反馈操作）。
 * 按日（锚点即窗口本身）与按月（月选择器直接给月初）保持原样。
 */
internal fun periodAnchor(period: PeriodType, date: LocalDate): LocalDate = when (period) {
    PeriodType.WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    PeriodType.DAY, PeriodType.MONTH -> date
}

/**
 * 筛选行展示的分类（纯函数，便于单测）：启用分类 ∩ 本周期已使用分类；
 * `usedCategoryIds` 为空（本周期尚无账单）时只留「全部分类」，避免筛选行空着没法操作。
 *
 * 2026-09-11 排查修复：**已选中的分类即使在候选集合之外也强制保留**——筛选仍在生效时 chip 行
 * 必须能显示高亮，否则用户面对的是「列表空 + 没有任何选中项」，以为数据丢了。
 * （正常情况下 [BillsViewModel] 会在候选集合变化后把失效的筛选复位为「全部分类」。）
 */
internal fun filterRowCategories(state: BillsUiState): List<Category> {
    val used = if (state.usedCategoryIds.isEmpty()) {
        emptyList()
    } else {
        state.enabledCategories.filter { it.id in state.usedCategoryIds }
    }
    val selected = state.categoryId?.let { id -> state.enabledCategories.firstOrNull { it.id == id } }
    return if (selected != null && used.none { it.id == selected.id }) used + selected else used
}

class BillsViewModel(
    recordRepository: RecordRepository,
    categoryRepository: CategoryRepository,
    accountRepository: AccountRepository,
    private val categoryDeleter: CategoryDeleter,
    private val recordDeleter: RecordDeleter,
    /** 暂存账单仓库（2026-12-03 批次 39 / R5）：列表合并与删除 */
    private val suspendedBillRepository: SuspendedBillRepository,
    /**
     * 用户偏好流（2026-09-24 批次 17 R7）：分类筛选 chip 的图标显示三态。
     * 默认空偏好 = 图标+文字，既有构造点（含单测）不传也能编译且行为不变。
     */
    private val preferences: Flow<UserPreferences> = flowOf(UserPreferences())
) : ViewModel() {

    private val zone = ZoneId.systemDefault()
    private val _state = MutableStateFlow(BillsUiState())
    val state: StateFlow<BillsUiState> = _state.asStateFlow()

    /**
     * 上次校正日期时用的「当天」：默认周期的锚点是**构造时**取的 [LocalDate.now]，
     * 跨天/跨月后不会自己前进。页面在每次可见（或恢复前台）时调用 [syncToday]，
     * 由这里比对日期后决定是否重算锚点（比对是纯内存比较，不查库，可放心频繁调用）。
     */
    private var lastKnownDay: LocalDate = _state.value.anchor

    // 这三个字段必须在 init 之前初始化：init 里的 viewModelScope.launch 在 Main.immediate 上
    // 可能同步执行到 applyLoaded → rebuildRows，若此时字段还是 JVM 默认值 null，
    // 会抛 NPE（2026-12-03 实测：进入账单页直接崩溃）。
    /** 最新一批 records 查询结果（含多取的那条，仅用于 hasMore 判定） */
    private var lastLoadedRecords: List<Record> = emptyList()

    /** 全部暂存账单（≤ [SuspendedBillRepository.MAX_SUSPENDED] 条，仓库流推送） */
    private var allSuspended: List<SuspendedBill> = emptyList()

    /** 当前窗口 / 分类 / 关键词下命中的暂存账单（已排序） */
    private var filteredSuspended: List<SuspendedBill> = emptyList()


    init {
        viewModelScope.launch {
            // 分页订阅：窗口 / 筛选 / 已加载条数任一变化都重订阅。
            // 查询按 limit = 已加载条数 + 1 取，多出的那一条只用于判断是否还有下一页。
            // 筛选与关键词已下沉 SQL，因此分页结果不会「只在已加载的页里搜」。
            _state.map { it.query(it.loadedCount + SuspendedBillRepository.MAX_SUSPENDED + 1) }
                .distinctUntilChanged()
                .flatMapLatest { q ->
                    recordRepository.observePage(q.start, q.endExclusive, q.categoryId, q.pattern, q.limit)
                }
                .collect { loaded -> applyLoaded(loaded) }
        }
        viewModelScope.launch {
            // 合计走 SQL 聚合、按类型分开统计：与分页解耦，滚动加载时合计保持不变
            _state.map { it.query(PAGE_SIZE) }
                .distinctUntilChanged()
                .flatMapLatest { q ->
                    recordRepository.observeSumInRange(
                        q.start, q.endExclusive, q.categoryId, q.pattern, RecordType.EXPENSE
                    )
                }
                .collect { sum -> _state.update { it.copy(totalExpense = sum) } }
        }
        viewModelScope.launch {
            _state.map { it.query(PAGE_SIZE) }
                .distinctUntilChanged()
                .flatMapLatest { q ->
                    recordRepository.observeSumInRange(
                        q.start, q.endExclusive, q.categoryId, q.pattern, RecordType.INCOME
                    )
                }
                .collect { sum -> _state.update { it.copy(totalIncome = sum) } }
        }
        viewModelScope.launch {
            // 当前窗口内已使用的分类（筛选行数据源）：只按窗口查询，不随分页与分类筛选缩减
            _state.map { it.query(PAGE_SIZE) }
                .distinctUntilChanged()
                .map { it.start to it.endExclusive }
                .flatMapLatest { (start, end) -> recordRepository.observeUsedCategoryIdsInRange(start, end) }
                .collect { ids ->
                    _state.update { it.copy(usedCategoryIds = ids.toSet()) }
                    // 2026-09-11 排查修复：窗口变化会带来新的「已使用分类」集合，先校验筛选是否还成立
                    validateCategoryFilter()
                    recomputeCategories()
                }
        }
        viewModelScope.launch {
            // 筛选条件下的总条数：页尾展示「已显示 X / Y 条」，让分页边界可见
            _state.map { it.query(PAGE_SIZE) }
                .distinctUntilChanged()
                .flatMapLatest { q ->
                    recordRepository.observeCountInRange(q.start, q.endExclusive, q.categoryId, q.pattern)
                }
                .collect { count -> _state.update { it.copy(totalCount = count) } }
        }
        viewModelScope.launch {
            // 启用分类与全量分类合并存储；筛选行实际展示项由 recomputeCategories 结合「已使用」计算
            // （used 为空即当前周期尚无账单时不展示分类，避免筛选行为空无法操作）
            combine(
                categoryRepository.observeEnabled(),
                categoryRepository.observeAll()
            ) { enabled, all -> enabled to all }
                .collect { (enabled, all) ->
                    _state.update { it.copy(enabledCategories = enabled, allCategories = all) }
                    // 2026-09-11 排查修复：分类被删除 / 停用后，之前选中的分类也要跟着复位
                    validateCategoryFilter()
                    recomputeCategories()
                }
        }
        viewModelScope.launch {
            accountRepository.observeAll().collect { accounts ->
                _state.update { it.copy(accounts = accounts) }
            }
        }
        viewModelScope.launch {
            // 暂存账单（2026-12-03 批次 39 / R5）：条数上限 200，全量收集后按当前筛选在内存过滤
            suspendedBillRepository.observeAll().collect { all ->
                allSuspended = all
                applySuspendedFilter()
            }
        }
        viewModelScope.launch {
            // 图标显示三态（R7）：设置页改完即时生效，无需重进页面
            preferences.collect { prefs ->
                _state.update { it.copy(iconDisplayMode = prefs.iconDisplayMode) }
            }
        }
    }

    /** 状态 → 查询参数（窗口左闭右开；关键词在此**转义一次**后拼成 LIKE 模式串） */
    private fun BillsUiState.query(limit: Int): BillsQuery {
        val (startDate, endDate) = window
        return BillsQuery(
            start = startDate.atStartOfDay(zone).toInstant(),
            endExclusive = endDate.plusDays(1).atStartOfDay(zone).toInstant(),
            categoryId = categoryId,
            pattern = likeContainsPattern(keyword.trim()),
            limit = limit
        )
    }

    /** 写入一批查询结果：与暂存账单合并 → 截断到 loadedCount（多取的那条只用于 hasMore 判定） */
    private fun applyLoaded(loaded: List<Record>) {
        lastLoadedRecords = loaded
        rebuildRows()
    }

    /**
     * 重算可见行：records 页 + 暂存账单按 recordTime / id 倒序合并，再截断到 [BillsUiState.loadedCount]。
     *
     * records 查询 limit 已加上 [SuspendedBillRepository.MAX_SUSPENDED]，保证暂存账单插进来后
     * 正式账单的数量仍然够；合计与计数仍只来自 records（暂存不计入统计口径）。
     */
    private fun rebuildRows() {
        val state = _state.value
        val limit = state.loadedCount
        // 2026-12-06 发布前审查：查询按 limit + MAX_SUSPENDED + 1 备了缓冲，这里不能再 take(limit)
        // 把缓冲丢掉——否则暂存插进窗口后，正式账单会少于已加载数（页面看起来「少了几条」）。
        val recordsPage = lastLoadedRecords
        val merged = buildList {
            recordsPage.forEach { add(BillRow.RecordRow(it)) }
            filteredSuspended.forEach { add(BillRow.SuspendedRow(it)) }
        }.sortedWith(
            compareByDescending<BillRow> { it.sortTime }.thenByDescending { it.sortId }
        )
        val visible = merged.take(limit)
        val visibleSuspendedIds = visible.filterIsInstance<BillRow.SuspendedRow>()
            .mapTo(mutableSetOf()) { it.bill.id }
        // 2026-12-03 审查 W5：records 查询本身就按「loadedCount + MAX_SUSPENDED + 1」封顶，
        // 若正好取满这个上限，说明库里可能还有更旧的正式账单，不能因为合并后的行数刚好等于 limit 就判没有更多。
        val recordQueryLimit = limit + SuspendedBillRepository.MAX_SUSPENDED + 1
        _state.update {
            it.copy(
                visibleRecords = visible.filterIsInstance<BillRow.RecordRow>().map { row -> row.record },
                groupedRows = groupRowsByDate(visible),
                hasMore = merged.size > limit || lastLoadedRecords.size >= recordQueryLimit,
                suspendedBeyondLoaded = filteredSuspended.any { bill -> bill.id !in visibleSuspendedIds },
                isLoadingMore = false
            )
        }
    }

    /** 按窗口 / 分类 / 关键词过滤暂存账单（≤200 条，直接在内存里过滤，避免三套 SQL 条件各写一遍） */
    private fun applySuspendedFilter() {
        val all = allSuspended
        val state = _state.value
        val (startDate, endDate) = state.window
        val start = startDate.atStartOfDay(zone).toInstant()
        val endExclusive = endDate.plusDays(1).atStartOfDay(zone).toInstant()
        val keyword = state.keyword.trim()
        val filtered = all.filter { bill ->
            !bill.recordTime.isBefore(start) && bill.recordTime.isBefore(endExclusive) &&
                (state.categoryId == null || bill.categoryId == state.categoryId) &&
                (
                    keyword.isEmpty() ||
                        bill.remark?.contains(keyword, ignoreCase = true) == true ||
                        bill.rawText?.contains(keyword, ignoreCase = true) == true
                    )
        }.sortedWith(compareByDescending<SuspendedBill> { it.recordTime }.thenByDescending { it.id })
        filteredSuspended = filtered
        _state.update { it.copy(totalSuspendedCount = filtered.size.toLong()) }
        rebuildRows()
    }

    /** 分组在 ViewModel 侧完成（UI 重组时直接消费，避免每次重组全量 groupBy + 排序） */
    private fun groupRowsByDate(rows: List<BillRow>): List<Pair<LocalDate, List<BillRow>>> =
        rows.groupBy { it.sortTime.atZone(zone).toLocalDate() }
            .toSortedMap(compareByDescending { it })
            .toList()

    /**
     * 2026-09-11 排查修复：筛选状态悬空保护。
     *
     * 选中某分类后切到「该分类没有账单」的周期、或该分类被删除 / 停用，筛选依然生效但候选集合里
     * 已经没有它：列表空、chip 行也没有任何高亮，用户以为数据丢了。这里在分类集合或窗口变化后
     * 校验一次，失效即自动复位为 null（「全部分类」），并把分页退回首批（筛选变了就要重新取数据）。
     */
    private fun validateCategoryFilter() {
        _state.update { s ->
            val selected = s.categoryId ?: return@update s
            val candidate = s.enabledCategories.any { it.id == selected } && selected in s.usedCategoryIds
            if (candidate) s
            else s.copy(categoryId = null, loadedCount = PAGE_SIZE, isLoadingMore = false)
        }
    }

    private fun recomputeCategories() {
        _state.update { s -> s.copy(categories = filterRowCategories(s)) }
    }

    /**
     * 筛选/周期变化：**只有查询参数真的变了**才重置分页、清掉已取到的 records。
     *
     * 分页查询流是 `_state.map { 查询参数 }.distinctUntilChanged().flatMapLatest { … }`：
     * 参数没变时不会重新取数。旧实现无条件 `lastLoadedRecords = emptyList()` + 重渲染，
     * 于是重复点同一个分类 chip（含「点已选中的那个」「连点两次」）会把列表清空且再也填不回来
     * （2026-12-07 用户反馈「点分类列表变空，换个分类又好了」）。这里改成参数没变就一次都不动。
     *
     * S8（2026-12-06 brooks 审查）保留：切窗口时旧 records 仍在上一个区间里，先清掉再重算，
     * 否则会有一帧把「上个月的账单」按新日期分组显示。
     */
    private fun updateFilter(transform: (BillsUiState) -> BillsUiState) {
        // 用 update 而不是「读 _state.value → 赋回」，保留 CAS 语义（并发写入不会被静默覆盖）
        var queryChanged = false
        _state.update { s ->
            val next = transform(s)
            queryChanged = s.window != next.window ||
                s.categoryId != next.categoryId ||
                s.keyword.trim() != next.keyword.trim()
            if (queryChanged) next.copy(loadedCount = PAGE_SIZE, isLoadingMore = false) else next
        }
        if (!queryChanged) return
        lastLoadedRecords = emptyList()
        // 窗口 / 分类 / 关键词变化也要重算暂存账单命中集（records 侧由查询流负责）
        applySuspendedFilter()
    }

    fun setPeriod(period: PeriodType) = updateFilter { it.copy(period = period) }

    /** 日期/月份选择器选中后设置周期锚点（按日/周/月窗口随之重算；按周会归一化到周一） */
    fun setAnchor(date: LocalDate) = updateFilter { state -> state.copy(anchor = periodAnchor(state.period, date)) }

    fun movePeriod(offset: Int) = updateFilter { state ->
        val anchor = when (state.period) {
            PeriodType.DAY -> state.anchor.plusDays(offset.toLong())
            PeriodType.WEEK -> state.anchor.plusWeeks(offset.toLong())
            PeriodType.MONTH -> state.anchor.plusMonths(offset.toLong())
        }
        state.copy(anchor = anchor)
    }

    fun setCategoryFilter(categoryId: Long?) = updateFilter { it.copy(categoryId = categoryId) }

    fun setKeyword(keyword: String) = updateFilter { it.copy(keyword = keyword) }

    /**
     * 2026-09-11 排查修复：跨天/跨月后校正日期基准。
     *
     * 默认周期锚点是构造时取的「今天」，应用常驻前台跨过零点（或跨月）后不会自己前进，
     * 账单页会一直停在前一天/上一月。页面在进入或恢复可见时调用本方法：
     * 日期变了且用户没有手动翻页（见 [anchorFollowingToday]）→ 锚点推到新日期并把分页退回首批
     * （窗口变了就要重新取数据）；日期没变则是一次纯比较，直接返回，不做任何写库或重订阅。
     */
    fun syncToday(today: LocalDate = LocalDate.now()) {
        if (today == lastKnownDay) return
        val previousDay = lastKnownDay
        lastKnownDay = today
        val newAnchor = anchorFollowingToday(_state.value.anchor, today, previousDay, _state.value.period)
        if (newAnchor != null) updateFilter { state -> state.copy(anchor = newAnchor) }
    }

    /** 底部「滑动查看更多数据」：再加载一批，每批条数与初始数量一致 */
    fun loadMore() {
        val s = _state.value
        if (!s.hasMore || s.isLoadingMore) return
        _state.update { it.copy(loadedCount = it.loadedCount + PAGE_SIZE, isLoadingMore = true) }
    }

    /** 左滑删除账单：复用 RecordDeleter（分期清理 + 余额回补），列表流自动刷新；转账删除可能被拒（余额不足） */
    fun deleteRecord(record: Record, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            onResult(recordDeleter.delete(record))
        }
    }

    /**
     * 快速定位用（2026-12-06）：当前筛选下暂存账单的 id，顺序与列表一致（时间倒序）。
     * 每次点击时现取，避免页面上的 state 快照过期。
     */
    fun suspendedIdOrder(): List<Long> = filteredSuspended.map { it.id }

    /**
     * 快速定位用：把指定暂存账单加载进当前可见页（必要时自动「点击加载更多」）。
     *
     * 返回 true = 已在当前行里，可以滚动定位；false = 已经没有更多可加载（多半是刚被转正 / 删除），
     * 由调用方提示并重置游标，**不静默失败**。
     */
    suspend fun ensureSuspendedVisible(id: Long): Boolean {
        while (true) {
            val visibleIds = _state.value.groupedRows
                .flatMap { it.second }
                .filterIsInstance<BillRow.SuspendedRow>()
                .map { it.bill.id }
            if (id in visibleIds) return true
            if (!_state.value.hasMore) return false
            loadMore()
            // loadMore 同步把 isLoadingMore 置 true；等这次查询 + 合并落地（rebuildRows 置回 false）
            _state.first { !it.isLoadingMore }
        }
    }

    /** 删除暂存账单（没有余额联动：它从未入账）；成功后列表流自动刷新 */
    fun deleteSuspendedBill(bill: SuspendedBill, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            try {
                suspendedBillRepository.deleteById(bill.id)
                onResult(null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onResult(RecordWriter.saveFailureMessage(e))
            }
        }
    }

    /** 批量删除分类（删除后其账单归入「其他」分类），结果文案回调给 UI 展示 */

    companion object {
        /** 每批加载条数：初始显示与每次「滑动查看更多数据」加载的数量一致 */
        const val PAGE_SIZE = 20

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                BillsViewModel(
                    recordRepository = app.container.recordRepository,
                    categoryRepository = app.container.categoryRepository,
                    accountRepository = app.container.accountRepository,
                    categoryDeleter = app.container.categoryDeleter,
                    recordDeleter = app.container.recordDeleter,
                    suspendedBillRepository = app.container.suspendedBillRepository,
                    // R7：分类筛选 chip 的图标显示三态来自用户偏好
                    preferences = app.container.preferencesRepository.preferences
                )
            }
        }
    }
}
