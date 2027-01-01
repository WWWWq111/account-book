package com.example.accountbook.ui.home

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
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.data.repository.SuspendedBillRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.domain.usecase.DateRange
import com.example.accountbook.domain.usecase.RecordDeleter
import com.example.accountbook.domain.usecase.SummaryCalculator
import com.example.accountbook.util.accountLabelById
import com.example.accountbook.util.sumAccountTotalBalances
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 手动刷新的最短蒙版时长：数据本地读取得很快，短于此值蒙版一闪而过；过长又会显得卡顿（2026-09-10 由 1200ms 调回 600ms）。
 */
internal const val MIN_REFRESH_MASK_MS = 600L

/** 备份提醒阈值：距上次导出超过这么多天就在首页提醒（2026-10-22 批次 35 / N2） */
internal const val BACKUP_NOTICE_DAYS = 30

/**
 * 首页今日/本月窗口边界（左闭右开）。独立纯函数便于单测，
 * 与统计页（SummaryCalculator.monthRange）、账单页窗口口径一致。
 */
internal fun homeWindowRanges(
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault()
): Pair<DateRange, DateRange> {
    val today = now.atZone(zone).toLocalDate()
    val todayRange = DateRange(
        today.atStartOfDay(zone).toInstant(),
        today.plusDays(1).atStartOfDay(zone).toInstant()
    )
    val monthRange = SummaryCalculator.monthRange(YearMonth.from(today), zone)
    return todayRange to monthRange
}

/**
 * 首页汇总计算（纯函数，便于单测）。
 * 记录已按窗口划分好（今日/本月由 SQL 查询），仅做聚合与装配。
 */
internal fun computeHomeState(
    todayRecords: List<Record>,
    monthRecords: List<Record>,
    recentRecords: List<Record>,
    categories: List<Category>,
    accounts: List<Account>,
    /** 与窗口同源的「今天」：自定义统计项也用它，不再各自调 LocalDate.now() */
    today: LocalDate,
    /** 暂存账单（不计入任何金额口径，只参与「最近账单」列表合并） */
    suspendedBills: List<SuspendedBill> = emptyList()
): HomeUiState {
    val totalBalance = sumAccountTotalBalances(accounts)
    val labelById = accountLabelById(accounts)
    val categoryNameById = categories.associate { it.id to it.name }
    val monthIncome = monthRecords.filter { it.type == RecordType.INCOME }.sumOf { it.amount }
    return HomeUiState(
        today = today,
        todayExpense = SummaryCalculator.sumExpense(todayRecords),
        monthExpense = SummaryCalculator.sumExpense(monthRecords),
        monthIncome = monthIncome,
        totalBalance = totalBalance,
        // v5.1.0 起「本月结余」= 本月收入 − 本月支出（与统计页同口径）；
        // 旧口径「账户总余额 − 本月支出」会把已体现在余额里的本月收支再算一次，收入加入后已不成立
        monthBalance = monthIncome - SummaryCalculator.sumExpense(monthRecords),
        // 唯一信用口径（与账户页 / 信用详情同源）：剩余待还 = SummaryCalculator.creditOutstanding，
        // 负数先收敛到 0 再求和——原先直接 sumOf { balance ?: 0 } 会让负待还抵消别的账户的正待还
        creditDue = accounts.filter { it.isCredit && it.isActivated }
            .sumOf { SummaryCalculator.creditOutstanding(it.balance) },
        recentRecords = recentRecords,
        // 2026-12-03 批次 39 / R5：暂存账单不进任何金额口径（余额/统计/目标/报表），
        // 只与正式账单一起出现在「最近账单」里，渲染时按时间合并排序
        recentSuspended = suspendedBills,
        categories = categories,
        accounts = accounts,
        balanceBreakdown = accounts
            .filter { it.parentId != null && it.isActivated && !it.isCredit }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
            .map { AmountBreakdownItem(labelById[it.id] ?: it.name, it.balance ?: 0L) },
        monthExpenseBreakdown = expenseBreakdown(monthRecords, categoryNameById),
        monthIncomeBreakdown = amountBreakdown(monthRecords, categoryNameById, RecordType.INCOME),
        todayExpenseBreakdown = expenseBreakdown(todayRecords, categoryNameById),
        creditDueBreakdown = accounts
            .filter { it.isCredit && it.isActivated }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
            // 与 creditDue 同一口径（见上）：明细逐项收敛，保证「明细之和 == 合计」
            .map { AmountBreakdownItem(labelById[it.id] ?: it.name, SummaryCalculator.creditOutstanding(it.balance)) }
    )
}

/** 按分类聚合支出组成（降序） */
private fun expenseBreakdown(records: List<Record>, categoryNameById: Map<Long, String>): List<AmountBreakdownItem> =
    amountBreakdown(records, categoryNameById, RecordType.EXPENSE)

/** 按分类聚合指定类型的金额组成（降序） */
private fun amountBreakdown(
    records: List<Record>,
    categoryNameById: Map<Long, String>,
    type: RecordType
): List<AmountBreakdownItem> =
    records.filter { it.type == type }
        .groupBy { it.categoryId }
        .map { (id, rs) -> AmountBreakdownItem(categoryNameById[id] ?: "其他", rs.sumOf { it.amount }) }
        .sortedByDescending { it.amount }

/** 组成明细项：名称 + 金额（分） */
data class AmountBreakdownItem(val label: String, val amount: Long)

data class HomeUiState(
    /** 汇总卡使用的「今天」：跨天校正后与窗口同源，自定义统计项不再各自取系统日期 */
    val today: LocalDate = LocalDate.now(),
    val todayExpense: Long = 0L,
    val monthExpense: Long = 0L,
    /** 本月收入合计（v5.1.0 起） */
    val monthIncome: Long = 0L,
    /** 账户总余额：全部已激活资产+储蓄子账户余额之和（信用不计入） */
    val totalBalance: Long = 0L,
    /** 本月结余：本月收入 − 本月支出（与统计页同口径） */
    val monthBalance: Long = 0L,
    /** 信用应还合计：全部已激活信用子账户剩余待还之和（逐项经 creditOutstanding 收敛到 ≥0） */
    val creditDue: Long = 0L,
    val recentRecords: List<Record> = emptyList(),
    /** 暂存账单：只用于「最近账单」列表合并，绝不参与任何金额汇总 */
    val recentSuspended: List<SuspendedBill> = emptyList(),
    val categories: List<Category> = emptyList(),
    /** 全部账户：最近账单账户标签展示用 */
    val accounts: List<Account> = emptyList(),
    /** 账户总余额组成（已激活资产+储蓄子账户） */
    val balanceBreakdown: List<AmountBreakdownItem> = emptyList(),
    /** 本月支出组成（按分类） */
    val monthExpenseBreakdown: List<AmountBreakdownItem> = emptyList(),
    /** 本月收入组成（按分类） */
    val monthIncomeBreakdown: List<AmountBreakdownItem> = emptyList(),
    /** 今日支出组成（按分类） */
    val todayExpenseBreakdown: List<AmountBreakdownItem> = emptyList(),
    /** 待还合计组成（已激活信用子账户） */
    val creditDueBreakdown: List<AmountBreakdownItem> = emptyList(),
)

class HomeViewModel(
    private val recordRepository: RecordRepository,
    private val categoryRepository: CategoryRepository,
    private val accountRepository: AccountRepository,
    private val recordDeleter: RecordDeleter,
    private val preferencesRepository: UserPreferencesRepository,
    private val suspendedBillRepository: SuspendedBillRepository,

    /** 汇总重算所用调度器：默认后台线程，测试注入 TestDispatcher 保证确定性 */
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    // 手动刷新触发源：自增以重算窗口边界并重新订阅窗口查询（跨天/跨月后停留首页时使用）
    private val refreshTrigger = MutableStateFlow(0)

    /**
     * 已校正过的「当天」（null = 还没校正过，窗口直接取系统当前日期）。
     *
     * 2026-09-11 排查修复：它同时是窗口计算的**唯一日期来源**——旧实现只拿它做比较、
     * 窗口却各自再调 `LocalDate.now()`，于是 `syncToday` 推了新日期、窗口仍停在旧的一天
     * （汇总不重算，等于跨天校正失效）；也让单测无法注入「今天」。
     */
    private var currentDay: LocalDate? = null

    /** 当前生效的今日/本月窗口：以 [currentDay] 为准（未校正过则按系统当前日期） */
    private fun windowRanges(): Pair<DateRange, DateRange> {
        val day = currentDay ?: return homeWindowRanges()
        return homeWindowRanges(day.atStartOfDay(ZoneId.systemDefault()).toInstant())
    }

    /** 当前生效的「今天」（与窗口同一来源；未校正过则取系统当前日期） */
    private fun today(): LocalDate = currentDay ?: LocalDate.now()

    val uiState: StateFlow<HomeUiState> = refreshTrigger.flatMapLatest {
        val day = today()
        val (todayRange, monthRange) = windowRanges()
        // 今日/本月/最近 10 条分别走 SQL 窗口查询，避免全量订阅全表。
        // 2026-11-27 批次 37 / B7：自定义统计项退役后不再需要「全量账单 + 账单标签」两路订阅
        // （旧实现只在配置里真有自定义项时才订阅全表，现在这条分支整体删除）。
        // 暂存账单最多 MAX_SUSPENDED（200）条，整表订阅代价可接受；只取前 10 条合并展示
        combine(
            combine(
                recordRepository.observeInRange(todayRange.start, todayRange.endExclusive),
                recordRepository.observeInRange(monthRange.start, monthRange.endExclusive)
            ) { today, month -> today to month },
            // 2026-12-03 审查 W5：最近账单要和暂存账单合并后取前 10 条。只取 10 条正式账单时，
            // 一旦出现暂存账单，末尾几条正式账单会被挤出首页且永远补不回来 —— 多取 MAX_SUSPENDED 条兜底。
            recordRepository.observeRecent(10 + SuspendedBillRepository.MAX_SUSPENDED),
            categoryRepository.observeAll(),
            accountRepository.observeAll(),
            suspendedBillRepository.observeAll()
        ) { todayMonth, recent, categories, accounts, suspended ->
            computeHomeState(todayMonth.first, todayMonth.second, recent, categories, accounts, day, suspended)
        }
        // 汇总/分组是组合期之外的纯计算，放到后台调度器，避免写库后与列表滚动争抢主线程
        .flowOn(computeDispatcher)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    /**
     * 首页「备份提醒」（2026-10-22 批次 35 / N2）。
     *
     * 值 = 距上次导出的天数（**-1 = 从未导出过**）；null = 不需要提醒。
     * 阈值 [BACKUP_NOTICE_DAYS]；当天点过 ✕ 就不再出现（复用 dismissedReminderKeys，key = backup:<日期>）。
     * 只读偏好，不触发任何网络与数据库写入。
     */
    val backupNoticeDays: StateFlow<Int?> = combine(
        preferencesRepository.preferences,
        // 跨天校正与手动刷新都会推进触发源：零点后 / 刷新时重新按「今天」判断，
        // 否则「已 N 天没导出」与「今天已忽略」会一直停在旧日期。
        refreshTrigger
    ) { prefs, _ ->
        backupNoticeDaysFor(prefs, today())
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 备份提醒的纯计算：today 与汇总窗口同源，避免零点后仍按旧日期判断 */
    private fun backupNoticeDaysFor(prefs: UserPreferences, today: LocalDate): Int? {
        if (("backup:" + today) in prefs.dismissedReminderKeysOn(today)) return null
        val last = prefs.lastExportAtMillis ?: return -1
        val lastDate = Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()).toLocalDate()
        val days = java.time.temporal.ChronoUnit.DAYS.between(lastDate, today).toInt()
        return if (days >= BACKUP_NOTICE_DAYS) days else null
    }

    /**
     * 首页「有暂存账单未入账」提示条是否显示（2026-12-03 批次 39 / R5）。
     *
     * 与备份提醒同一套「当天忽略」机制：点 ✕ 后当天不再出现，跨天自动恢复（D23）。
     * 只读偏好，不写盘。
     */
    val suspendedNoticeCount: StateFlow<Int?> = combine(
        uiState.map { it.recentSuspended.size },
        preferencesRepository.preferences,
        refreshTrigger
    ) { suspendedCount, prefs, _ ->
        val today = today()
        if (("suspended:" + today) in prefs.dismissedReminderKeysOn(today)) null
        else suspendedCount.takeIf { it > 0 }
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 点「今天不再提醒」：写入当天已忽略（跨天自动恢复） */
    fun dismissBackupNotice() {
        val today = today()
        viewModelScope.launch {
            runCatching { preferencesRepository.dismissReminder("backup:" + today, today) }
        }
    }

    /** 点暂存提示条的 ✕：当天不再提示（不改任何账单状态） */
    fun dismissSuspendedNotice() {
        val today = today()
        viewModelScope.launch {
            runCatching { preferencesRepository.dismissReminder("suspended:" + today, today) }
        }
    }

    /** 删除一条暂存账单（不联动任何账户余额：它从未入账） */
    fun deleteSuspendedBill(bill: SuspendedBill, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            runCatching { suspendedBillRepository.deleteById(bill.id) }
                .onSuccess { onResult(null) }
                .onFailure { onResult(com.example.accountbook.domain.usecase.RecordWriter.saveFailureMessage(it)) }
        }
    }

    /** 刷新中标记：首页据此盖一层蒙版并显示进度（最短展示 [MIN_REFRESH_MASK_MS]，保证用户看得见） */
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /**
     * 2026-09-11 排查修复：刷新失败文案（读取成功恒为 null）。
     *
     * 原实现用 `runCatching {}` 丢弃结果，无论读库成功还是抛错都会提示「数据已刷新」——
     * 数据库读取失败时用户被明确告知成功，属于「静默失败 + 假成功」。这里把结果回传给
     * 首页（沿用 [isRefreshing] 那套既有提示通道），由 UI 决定提示成功还是失败。
     */
    private val _refreshError = MutableStateFlow<String?>(null)
    val refreshError: StateFlow<String?> = _refreshError.asStateFlow()

    /**
     * 手动刷新（2026-09-10 起是**真刷新**，不只是样式）：
     * 1. 自增 [refreshTrigger] → 汇总流重新订阅窗口查询，跨天/跨月后重算今日、本月窗口；
     * 2. 同时直连数据库把今日/本月账单与账户、分类各读一遍（真实 SQL 往返，不依赖缓存）；
     * 3. 完成后 [isRefreshing] 归位，首页按 [refreshError] 弹「数据已刷新」或「刷新失败：…」。
     * 刷新期间重复点击直接忽略。
     */
    fun refresh() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        // 刷新前先推进「今天」：跨过零点后手动刷新必须按新窗口查询（日期变了 completeDaySync 会自增触发源，
        // 没变才由这里自增；两者只推进一次，避免重复重订阅）。
        // 注意这里必须取系统当前日期，不能取 today()——today() 返回的是 currentDay，
        // 跨过零点但心跳还没跑时它仍是昨天，completeDaySync 会误判「日期没变」，刷新继续查旧窗口。
        val dayChanged = completeDaySync(LocalDate.now())
        if (!dayChanged) refreshTrigger.value++
        viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            // 2026-09-11 排查修复：保留 runCatching 的结果（原来是丢弃），失败也要说出来
            val failure = runCatching {
                withContext(computeDispatcher) {
                    val (todayRange, monthRange) = windowRanges()
                    recordRepository.getInRange(todayRange.start, todayRange.endExclusive)
                    recordRepository.getInRange(monthRange.start, monthRange.endExclusive)
                    categoryRepository.getAll()
                    accountRepository.getAll()
                }
            }.exceptionOrNull()
            // 先写结果再复位刷新标记：首页的提示 effect 以 isRefreshing 归位为触发点，读到的一定是最新结果
            _refreshError.value = failure?.let { "刷新失败：${it.message ?: it::class.java.simpleName}" }
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < MIN_REFRESH_MASK_MS) delay(MIN_REFRESH_MASK_MS - elapsed)
            _isRefreshing.value = false
        }
    }

    /**
     * 2026-09-11 排查修复：跨天/跨月后校正日期基准（首页「今日支出/本月支出/本月结余」）。
     *
     * 今日/本月窗口是订阅时按 [homeWindowRanges] 现算的，应用常驻前台跨过零点后不会自己前进。
     * 页面在进入或恢复可见时调用本方法（**不弹蒙版、不算一次手动刷新**）：
     * 日期变了才 [refreshTrigger] 自增一次，让窗口查询重新订阅并按新窗口重算；日期没变直接返回。
     */
    fun syncToday(today: LocalDate = LocalDate.now()) {
        completeDaySync(today)
    }

    /**
     * [syncToday] 的落地逻辑（独立出来便于单测注入「今天」，与 [refresh] 共用同一套窗口重算机制）。
     * 返回是否真的触发了重算。
     */
    internal fun completeDaySync(today: LocalDate): Boolean {
        if (today == currentDay) return false
        currentDay = today
        refreshTrigger.value++
        return true
    }

    /** 左滑删除最近账单：复用 RecordDeleter（分期清理 + 余额回补），列表与汇总流自动刷新；转账删除可能被拒 */
    fun deleteRecord(record: Record, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            onResult(recordDeleter.delete(record))
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                HomeViewModel(
                    recordRepository = app.container.recordRepository,
                    categoryRepository = app.container.categoryRepository,
                    accountRepository = app.container.accountRepository,
                    recordDeleter = app.container.recordDeleter,
                    preferencesRepository = app.container.preferencesRepository,
                    suspendedBillRepository = app.container.suspendedBillRepository
                )
            }
        }
    }
}
