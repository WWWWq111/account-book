package com.example.accountbook.ui.settings

import android.app.Application
import android.os.Build
import com.example.accountbook.BuildConfig
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.data.backup.BackupManager
import com.example.accountbook.data.backup.RecordStream
import com.example.accountbook.data.backup.ExportScope
import com.example.accountbook.data.backup.exportRange
import com.example.accountbook.data.backup.ImportResult
import com.example.accountbook.data.network.DeepSeekBalance
import com.example.accountbook.data.network.DeepSeekClient
import com.example.accountbook.data.network.DeepSeekConsumption
import com.example.accountbook.data.network.DeepSeekUsage
import com.example.accountbook.data.preferences.DarkModeOption
import com.example.accountbook.data.preferences.FeatureToggles
import com.example.accountbook.data.preferences.HomeCarousel
import com.example.accountbook.data.preferences.NotificationDiagnosticEntry
import com.example.accountbook.data.preferences.NotificationDiagnostics
import com.example.accountbook.data.preferences.NotificationDiagnosticsStore
import com.example.accountbook.domain.model.HomeSummaryItem
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.NotificationExclusionRule
import com.example.accountbook.data.notification.NotificationShadeItem
import com.example.accountbook.data.preferences.UserPreferences
import com.example.accountbook.data.preferences.UserPreferencesRepository
import com.example.accountbook.data.preferences.toFeatureToggles
import com.example.accountbook.data.update.UpdateHistoryEntry
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.GoalRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.data.repository.SuspendedBillRepository
import com.example.accountbook.data.repository.ExclusionRuleRepository
import com.example.accountbook.data.repository.TagRepository
import com.example.accountbook.data.update.DownloadProgress
import com.example.accountbook.data.update.UpdateCheckResult
import com.example.accountbook.data.update.UpdateInfo
import com.example.accountbook.data.update.UpdateManager
import com.example.accountbook.domain.usecase.DateRange
import com.example.accountbook.domain.usecase.DirectTransactionRunner
import com.example.accountbook.domain.usecase.ReportBuilder
import com.example.accountbook.domain.usecase.TransactionRunner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/**
 * API Key 解密失败提示文案（2026-09-11 排查修复）。
 *
 * 系统密钥（Keystore 别名）变更/被清除后旧密文无法解密，密文保留不动、输入框为空：
 * 必须有一条可见提示告诉用户「不是没填，而是需要重新填写」，否则用户无法区分，
 * 一旦再保存就会用新密钥覆盖旧密文，原 Key 永久丢失。
 * 走 [SettingsUiState.message] 通道 —— 设置页的消息消费（`SettingsScreen` 的一次性消息 effect）
 * 已把它转成应用级提示，无需改界面。
 */
internal const val MESSAGE_API_KEY_DECRYPT_FAILED =
    "DeepSeek API Key 解密失败：系统密钥已变更，请重新填写"

class SettingsViewModel(
    application: Application,
    private val recordRepository: RecordRepository,
    private val categoryRepository: CategoryRepository,
    private val accountRepository: AccountRepository,
    /** 目标（2026-09-16 需求 2）：导出/导入都要带上；「清空全部账目」按 D9 保留目标 */
    private val goalRepository: GoalRepository,
    /**
     * 标签（2026-10-17 批次 29 / R2 二期，备份 v11）：导出带上标签与账单关联，导入重建它们。
     */
    private val tagRepository: TagRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val backupManager: BackupManager,
    private val updateManager: UpdateManager,
    /**
     * 暂存账单（2026-12-03 批次 39 / R5）：报表脚注要写明「另有 N 条暂存未计入」。
     * 默认 null 便于既有构造点（含单测）不改即可编译。
     */
    private val suspendedBillRepository: SuspendedBillRepository? = null,
    /** 排除清单（2026-12-06 存储重构）：独立 Room 库，按行读写、不设条数上限 */
    private val exclusionRuleRepository: ExclusionRuleRepository? = null,
    /**
     * 事务执行器（2026-09-11 排查修复）：「清空全部账目」是多步写入，必须整体成功或整体回滚。
     * 带默认值，保证既有构造点（含单测）不改也能编译；生产由 [Factory] 注入 `RoomTransactionRunner`。
     */
    private val transactionRunner: TransactionRunner = DirectTransactionRunner,
    /**
     * 通知栏记账的设备侧能力端口（2026-10-06 sweep）：默认 null → 按 [AndroidNotificationGateway] 自建，
     * 生产行为与改动前完全一致；单测可注入假实现覆盖「读不到通知栏」「重绑结果回传」等分支。
     */
    notificationGateway: NotificationGateway? = null,
    /**
     * 通知诊断读写端口（2026-10-06 sweep / T6；2026-10-09 批次 27 起**必填**）：生产注入 Room 实现
     * （[com.example.accountbook.data.preferences.RoomNotificationDiagnosticsStore]）。注入假实现后，
     * 通知侧状态与文案就能在纯 JVM 里被覆盖（见 NotificationDiagnosticsStore 的 KDoc）。
     */
    notificationDiagnosticsStore: NotificationDiagnosticsStore,
    /** 「重试连接」后等多久自动复读通知栏（可注入，便于用 `runTest` 的虚拟时间推进） */
    private val rebindSettleMillis: Long = 3_000L
) : AndroidViewModel(application) {

    /** 端口实例：注入优先，否则包装现有静态对象 */
    private val gateway: NotificationGateway = notificationGateway ?: AndroidNotificationGateway(application)

    private val diagnosticsStore: NotificationDiagnosticsStore = notificationDiagnosticsStore

    private val _state = MutableStateFlow(SettingsUiState())

    /** 排除清单（独立 Room 库）：设置弹窗直接观察这份行级数据 */
    val exclusionRules: StateFlow<List<NotificationExclusionRule>> =
        (exclusionRuleRepository?.observeAll() ?: emptyFlow())
            // 2026-12-06 审查 high：不能用 WhileSubscribed——首次订阅前/上游重启窗口里弹窗会拿到空清单，
            // 用户点确认就 applyDiff(emptyList()) 把整份清单删光。Eagerly 在 ViewModel 创建时就开始加载，
            // 打开弹窗前值已经就绪；Room 的 Flow 本身只在行变化时重查，长期订阅成本可忽略。
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _exclusionRulesLoaded = MutableStateFlow(false)

    /**
     * 清单是否已经从独立库读到第一份数据（2026-12-06 审查 high 的兜底）。
     *
     * 弹窗只在这之后才允许打开：拿到「空清单」和「还没读到」在界面上长得一样，一旦把后者当成
     * 用户清空并 applyDiff(emptyList())，整份排除清单会被删光。
     */
    val exclusionRulesLoaded: StateFlow<Boolean> = _exclusionRulesLoaded.asStateFlow()

    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    /** API Key 解密失败是否已提示过（2026-09-11 排查修复）：同一失败只提示一次，避免每次发射都弹 */
    private var apiKeyDecryptFailureNotified = false

    init {
        viewModelScope.launch {
            exclusionRules.collect { _exclusionRulesLoaded.value = true }
        }
        viewModelScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                val presentation = apiKeyPresentation(prefs, apiKeyDecryptFailureNotified)
                apiKeyDecryptFailureNotified = presentation.failureNotified
                _state.update {
                    it.copy(
                        preferences = prefs,
                        deepSeekApiKey = presentation.key,
                        // 解密失败提示只在首次出现时写入；不覆盖其它操作正在展示的消息
                        message = presentation.message ?: it.message,
                        // 余额快照一变就重算消耗估算（写入与展示都只走这一条路径，避免两处口径分叉）
                        deepSeekConsumption = DeepSeekUsage.summarize(
                            DeepSeekUsage.parse(prefs.deepSeekBalanceSnapshots),
                            nowMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
        viewModelScope.launch {
            // 记录条数随数据库变化自动刷新（增删账单/导入/清空后即时更新）
            recordRepository.observeCount().collect { count ->
                _state.update { it.copy(recordCount = count) }
            }
        }
        viewModelScope.launch {
            // 通知诊断（2026-10-06 批次 24 追加）：监听服务写入后即时反映到设置页
            diagnosticsStore.observe().collect { diagnostics ->
                _state.update { it.copy(notificationDiagnostics = diagnostics) }
            }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
        // 控制器里的 message 也要一起消费：镜像只在控制器状态**变化**时写入，
        // 若不一起清掉，下一次「读取通知栏」之类不含 message 的更新会把旧文案重新抛出来（sweep 自检发现）
        diagnosticsController.consumeMessage()
    }

    /**
     * 通知诊断的控制器（2026-10-06 sweep / T6）：状态与逻辑都在 [NotificationDiagnosticsController] 里，
     * 本类只负责把它镜像进 [SettingsUiState]（界面接线因此完全不用改）并把点击转成调用。
     * 控制器只依赖两个端口 ⇒ 它自己可以在纯 JVM 单测里被覆盖。
     */
    private val diagnosticsController = NotificationDiagnosticsController(
        gateway = gateway,
        store = diagnosticsStore,
        appVersionName = BuildConfig.VERSION_NAME,
        appVersionCode = BuildConfig.VERSION_CODE,
        deviceSummary = "Android " + Build.VERSION.RELEASE + " / " +
            Build.MANUFACTURER + " " + Build.MODEL,
        settleMillis = rebindSettleMillis
    )

    init {
        // 控制器状态 → 界面状态（单向镜像；界面仍只读 SettingsUiState，接线不变）
        viewModelScope.launch {
            diagnosticsController.state.collect { d ->
                _state.update {
                    it.copy(
                        notificationShade = d.shade,
                        notificationShadeError = d.shadeError,
                        notificationShadeScanned = d.shadeScanned,
                        notificationRebindResult = d.rebindResult,
                        message = d.message ?: it.message
                    )
                }
            }
        }
    }

    fun copyNotificationDiagnostics() {
        viewModelScope.launch {
            diagnosticsController.copyDiagnostics(
                diagnostics = _state.value.notificationDiagnostics,
                notificationBillEnabled = _state.value.preferences.notificationBillEnabled
            )
        }
    }

    fun clearNotificationDiagnostics() {
        viewModelScope.launch { diagnosticsController.clear() }
    }

    fun refreshNotificationShade() {
        viewModelScope.launch { diagnosticsController.readShade() }
    }

    /** 「重试连接」：请求系统重绑 → 结果就地回显 → 系统处理完自动复读一次通知栏 */
    fun retryNotificationListener() {
        viewModelScope.launch { diagnosticsController.retryConnect() }
    }

    fun setDarkMode(mode: String) {
        viewModelScope.launch {
            preferencesRepository.setDarkMode(mode)
        }
    }

    /**
     * 打开「查看更新历史」弹窗并拉取最近三个版本（2026-09-13 需求）。
     *
     * 取不到时**保留上次结果并给出可读提示**（「网络不可用，无法获取更新历史」）——
     * 网络失败不是「没有历史」，不能显示成空列表（AGENTS 禁止静默失败）。
     */
    fun showUpdateHistory() {
        _state.update {
            it.copy(updateHistoryVisible = true, updateHistoryLoading = true, updateHistoryError = null)
        }
        viewModelScope.launch {
            val entries = runCatching { updateManager.fetchHistory() }.getOrNull()
            _state.update {
                it.copy(
                    updateHistoryLoading = false,
                    updateHistory = entries ?: it.updateHistory,
                    updateHistoryError = if (entries == null) "网络不可用，无法获取更新历史" else null
                )
            }
        }
    }

    /** 关闭更新历史弹窗 */
    fun dismissUpdateHistory() {
        _state.update { it.copy(updateHistoryVisible = false) }
    }

    /**
     * 一次应用「功能开关」弹窗里的全部改动（2026-09-13 追加）。
     *
     * 弹窗内是草稿态，只有用户在**强制提醒弹窗**里再点一次确认才会走到这里；因此本方法只管落库与提示。
     * 三个值一起写（DataStore 的 edit 是顺序写，未改动的字段写回同值，语义上等价于「没动」），
     * 提示只在真的改动时给出——界面侧已用 `featureToggleChanges` 判断过，空改动根本不会调用本方法。
     */
    fun applyFeatureToggles(toggles: FeatureToggles) {
        viewModelScope.launch {
            preferencesRepository.applyToggles(toggles)
            _state.update { it.copy(message = "已更新显示与提醒设置") }
        }
    }

    /**
     * 应用「首页金额统计」弹窗的改动（2026-10-17 批次 29 / R4 轻档）。
     *
     * 弹窗侧是草稿态，只有点「确认」且确有改动才走到这里；归一化（按预设去重 / 限长 / 上限 =
     * 预设项总数）统一在 [UserPreferencesRepository.applyHomeSummaryStats] 里做，界面不再判一遍。
     */
    fun applyHomeSummaryStats(items: List<HomeSummaryItem>) {
        viewModelScope.launch {
            // 2026-10-17 批次 32 修（硬规则④）：DataStore 写失败时协程原先直接死掉，
            // 界面既不报错也不提示，用户以为已保存。失败给错误语义的提示，成功才说「已更新」。
            val failure = runCatching { preferencesRepository.applyHomeSummaryStats(items) }.exceptionOrNull()
            _state.update {
                it.copy(
                    message = if (failure == null) "已更新首页金额统计"
                    else "保存首页金额统计失败：" + (failure.message ?: failure::class.java.simpleName)
                )
            }
        }
    }

    /**
     * 旧版自定义统计项已迁移为预设项的一次性提示（2026-11-27 批次 37 / B7）。
     *
     * 迁移本身在解析配置时就完成了（不允许静默丢弃，硬规则④），这里只负责**告知 + 置位**：
     * 先写「已提示」标记再提示，写失败也要提示（否则用户永远看不到这次迁移），只是不阻断。
     */
    fun notifyHomeSummaryMigration() {
        viewModelScope.launch {
            runCatching { preferencesRepository.markHomeSummaryMigrationNoticed() }
            _state.update { current ->
                val merged = current.preferences.homeSummaryMergedCount
                current.copy(
                    message = if (merged > 0) {
                        "首页金额统计已改为 5 个预设项：原自定义项已按口径映射到最接近的一项" +
                            "（其中 $merged 项口径相同，已合并）"
                    } else {
                        "首页金额统计已改为 5 个预设项：原自定义项已按口径映射到最接近的一项"
                    }
                )
            }
        }
    }

    // 通知栏记账开关（2026-10-06 批次 24）：2026-10-06 追加改动后，开关移进「功能开关」弹窗，
    // 由 FeatureTogglesDialog 的草稿 + confirm 一次写库（applyFeatureToggles），本类不再提供单独的 setter。

    /**
     * 应用「图标显示」弹窗的改动（2026-11-27 批次 37 / B6）。
     *
     * 三选一互斥、只影响显示；弹窗侧草稿态 + 「确认」才走到这里。写失败给出错误提示（硬规则④：
     * 不静默失败），成功才提示「已更新」。
     */
    fun applyIconDisplayMode(mode: IconDisplayMode) {
        viewModelScope.launch {
            val failure = runCatching { preferencesRepository.setIconDisplayMode(mode) }.exceptionOrNull()
            _state.update {
                it.copy(
                    message = if (failure == null) "已更新图标显示"
                    else "保存图标显示失败：" + (failure.message ?: failure::class.java.simpleName)
                )
            }
        }
    }

    /**
     * 应用「实验性 → DeepSeek API」开关（2026-11-27 批次 37 / B1、B6）。
     *
     * 关掉只是隐藏该分区，**不清除已保存的 Key 与余额快照**；写失败就地提示（硬规则④）。
     */
    fun applyDeepSeekEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val failure = runCatching { preferencesRepository.setDeepSeekEnabled(enabled) }.exceptionOrNull()
            _state.update {
                it.copy(
                    message = if (failure == null) {
                        if (enabled) "已打开 DeepSeek API 分区" else "已关闭 DeepSeek API 分区"
                    } else {
                        "保存 DeepSeek 开关失败：" + (failure.message ?: failure::class.java.simpleName)
                    }
                )
            }
        }
    }

    /**
     * 应用「排除清单」管理弹窗的改动（2026-10-17 批次 29 / R1）。
     *
     * 弹窗侧是草稿态，只有点「确认」且确有改动时才会走到这里；清单只写 DataStore 偏好：
     * **不进数据库、不进备份、不进 Android 自动备份**。
     */
    fun applyExclusionRules(
        rules: List<NotificationExclusionRule>,
        onResult: (String?) -> Unit = {}
    ) {
        viewModelScope.launch {
            val repo = exclusionRuleRepository
            if (repo == null) {
                onResult("排除清单存储未初始化")
                return@launch
            }
            val failure = runCatching { repo.applyDiff(rules) }.exceptionOrNull()
            val error = failure?.let {
                "保存排除清单失败：" + (it.message ?: it::class.java.simpleName)
            }
            // 弹窗内保存失败必须就地提示（ui/AGENTS.md）；成功仍给应用级成功提示
            if (error != null) {
                onResult(error)
            } else {
                onResult(null)
                _state.update { it.copy(message = "已更新排除清单") }
            }
        }
    }

    /** 清掉一条新功能红点（2026-12-03 批次 39 / R4）：点击入口 / 打开弹窗时调用 */
    fun clearFeatureDot(id: String) {
        viewModelScope.launch { preferencesRepository.clearFeatureDots(setOf(id)) }
    }

    /** 设置页「扫把」：清空全部 A 类红点，暂存账单的 B 类点不受影响（R4） */
    fun clearAllFeatureDots() {
        viewModelScope.launch { preferencesRepository.clearAllFeatureDots() }
    }


    /**
     * 应用「首页卡片」弹窗的改动（2026-09-23 批次 15 / 阶段 2）。
     *
     * 弹窗侧是草稿态，只有用户点「确认」且确有改动时才会走到这里；归一化（去重 / 丢弃未知 id /
     * 上限 5 张）统一在 [UserPreferencesRepository.applyHomeCarousel] 里做，界面不再判一遍。
     */
    fun applyHomeCarousel(carousel: HomeCarousel) {
        viewModelScope.launch {
            val failure = runCatching { preferencesRepository.applyHomeCarousel(carousel) }.exceptionOrNull()
            _state.update {
                it.copy(
                    message = if (failure == null) "已更新首页卡片设置"
                    else "保存首页卡片设置失败：" + (failure.message ?: failure::class.java.simpleName)
                )
            }
        }
    }

    /**
     * 导出（v5.2.0 起支持范围）：范围只裁剪账单，分类与账户始终整份导出
     * （否则导入会把记录静默挂到本地第一个分类、或丢失账户关联，见需求分析 2.5）。
     */
    fun export(uri: Uri, scope: ExportScope = ExportScope.ALL, month: YearMonth = YearMonth.now()) {
        viewModelScope.launch {
            runCatching {
                val range = exportRange(scope, month)
                // 2026-12-06 流式导出：按 (recordTime, id) 键集分页从库里取，内存只保留一页；
                // 不再 getAll() 后整份拼 JSON（记录越多越吃内存）。
                val records = RecordStream { block ->
                    var beforeTime: Instant? = null
                    var beforeId = Long.MAX_VALUE
                    while (true) {
                        val page = recordRepository.getPageBefore(
                            start = range?.start,
                            endExclusive = range?.endExclusive,
                            beforeTime = beforeTime,
                            beforeId = beforeId,
                            limit = EXPORT_PAGE_SIZE
                        )
                        if (page.isEmpty()) break
                        page.forEach { block(it) }
                        val last = page.last()
                        beforeTime = last.recordTime
                        beforeId = last.id
                        if (page.size < EXPORT_PAGE_SIZE) break
                    }
                }
                val categories = categoryRepository.getAll()
                val accounts = accountRepository.getAll()
                // 目标（2026-09-16 需求 2）
                val goals = goalRepository.getAll()
                // 标签（v11）：标签本体 + 每条账单的标签关联
                val tags = tagRepository.getAll()
                val recordTags = tagRepository.getRecordTags()
                // 暂存账单（2026-12-03 批次 39 / R5，备份 v12）：用户数据，必须无损往返。
                // 范围导出时同样按 recordTime 裁剪，与账单范围口径一致。
                val suspendedBills = suspendedBillRepository?.getAll().orEmpty().filter { bill ->
                    range == null || (!bill.recordTime.isBefore(range.start) && bill.recordTime.isBefore(range.endExclusive))
                }
                val output = getApplication<Application>().contentResolver.openOutputStream(uri)
                    ?: error("无法创建文件")
                output.use {
                    backupManager.export(
                        records, categories, accounts, it, goals, tags, recordTags, suspendedBills
                    )
                }
            }.onSuccess {
                // 2026-10-22 批次 35 / N2：记录导出时间，首页据此提醒「多久没备份」。
                // 失败不写（导出失败不算备份）。
                runCatching { preferencesRepository.markExported(System.currentTimeMillis()) }
                _state.update { it.copy(message = "导出成功") }
            }.onFailure { e ->
                _state.update { it.copy(message = "导出失败：${e.message}") }
            }
        }
    }

    /**
     * 导出可读报表（2026-11-27 批次 37 / A1）。
     *
     * 区间按本地日期解释：`[start.atStartOfDay, endInclusive + 1 天.atStartOfDay)`，含首尾两天。
     * 报表只读聚合（[ReportBuilder]），**不写库**；写文件失败/打开失败走 message 提示，不静默。
     */
    fun exportReport(uri: Uri, start: LocalDate, endInclusive: LocalDate) {
        viewModelScope.launch {
            runCatching {
                val zone = ZoneId.systemDefault()
                val range = DateRange(
                    start = start.atStartOfDay(zone).toInstant(),
                    endExclusive = endInclusive.plusDays(1).atStartOfDay(zone).toInstant()
                )
                val records = recordRepository.getInRange(range.start, range.endExclusive)
                val html = ReportBuilder.buildHtml(
                    ReportBuilder.Report(
                        start = start,
                        endInclusive = endInclusive,
                        records = records,
                        categories = categoryRepository.getAll(),
                        accounts = accountRepository.getAll(),
                        zone = zone,
                        suspendedNotCounted = suspendedBillRepository
                            ?.countInRange(range.start, range.endExclusive)
                            ?.toInt() ?: 0
                    )
                )
                val output = getApplication<Application>().contentResolver.openOutputStream(uri)
                    ?: error("无法创建文件")
                output.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                records.size
            }.onSuccess { count ->
                _state.update {
                    it.copy(
                        message = if (count == 0) {
                            "报表已导出（所选区间没有账单）"
                        } else {
                            "报表已导出：$count 条账单"
                        }
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(message = "导出报表失败：${e.message}") }
            }
        }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                backupManager.import(
                    context = getApplication(),
                    uri = uri,
                    recordRepository = recordRepository,
                    categoryRepository = categoryRepository,
                    accountRepository = accountRepository,
                    goalRepository = goalRepository,
                    tagRepository = tagRepository,
                    suspendedBillRepository = suspendedBillRepository,
                    // 2026-09-18 批次 12：导入的写库段必须整体成功或整体回滚
                    transactionRunner = transactionRunner
                )
            }.onSuccess { result ->
                _state.update {
                    it.copy(
                        importResult = result,
                        recordCount = recordRepository.count()
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(importError = "导入失败：${e.message}") }
            }
        }
    }

    fun consumeImport() {
        _state.update { it.copy(importResult = null, importError = null) }
    }

    /**
     * 清空全部账目（v5.4.0 起口径修正）：删除全部账单记录，
     * 并把**所有已激活账户的余额/待还清零**。
     *
     * 为什么必须一起清零（2026-09-11 审计）：只删记录会把账户余额留在「被这些记录扣减过」的状态，
     * 清空后账目恒等式必然不成立（余额没有任何账单能解释），用户会看到一堆对不上账的数字。
     * 暂存账单（suspended_bills）一并删除：它们只是「没入账的记录」，留在空账目里无法解释。
     * 未激活账户（balance=null）保持未激活；账户、分类、图标等设置全部保留。
     * 2026-09-24 批次 17 起不再有分期计划 / 出账快照表，「清空必须一并清快照」那条要求随表删除消失。
     *
     * 2026-09-11 排查修复：这三步是 N+2 次独立写，且旧实现无 `runCatching`。现在整体包进一个
     * [TransactionRunner] 事务（任一失败全部回滚，不会留下「记录已删、余额未清零」的不可解释状态），
     * 失败时经 `message` 提示「清空失败：…」而不是让异常崩掉 `viewModelScope`。
     */
    fun deleteAllRecords() {
        viewModelScope.launch {
            runCatching {
                transactionRunner.run {
                    recordRepository.deleteAll()
                    // 2026-12-04：暂存账单也是「没入账的账目」，清空账目却留着它们，用户会看到
                    // 一堆无法解释的孤儿行（且它们的 reason 早已过期）。一并删除，文案里写明。
                    suspendedBillRepository?.deleteAll()
                    accountRepository.getAll()
                        .filter { it.balance != null && it.balance != 0L }
                        .forEach { accountRepository.update(it.copy(balance = 0L)) }
                }
            }.onSuccess {
                _state.update {
                    it.copy(message = "已清空全部账目（余额与待还已清零，暂存账单已清除）", recordCount = 0L)
                }
            }.onFailure { e ->
                _state.update { it.copy(message = "清空失败：${e.message ?: "未知错误"}") }
            }
        }
    }

    // ---------- 版本更新 ----------

    fun checkForUpdate() {
        viewModelScope.launch {
            when (val result = updateManager.checkNow()) {
                is UpdateCheckResult.Available -> _state.update {
                    it.copy(updateInfo = result.info, updateProgress = null)
                }
                is UpdateCheckResult.NoUpdate -> _state.update { it.copy(message = "已是最新版本") }
                is UpdateCheckResult.Failed -> _state.update {
                    it.copy(message = "检查更新失败：${result.reason}")
                }
                is UpdateCheckResult.NotDue -> Unit // 手动检查不受频率限制，不会出现
            }
        }
    }

    fun downloadUpdate() {
        val info = _state.value.updateInfo ?: return
        viewModelScope.launch {
            _state.update { it.copy(updateProgress = DownloadProgress(fraction = 0f, bytesPerSecond = null)) }
            // 2026-09-11 排查修复：下载与安装拆成两段独立 try。
            // 旧实现共用一个 try：安装阶段抛异常（FileProvider 取 uri 失败、startActivity 被拒等）
            // 会被报成「下载更新失败」，用户以为包没下下来反复重下，实际卡在安装环节。
            val file = try {
                updateManager.download(info) { progress ->
                    _state.update { it.copy(updateProgress = progress) }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        message = "下载更新失败：${e.message ?: "未知错误"}",
                        updateInfo = null,
                        updateProgress = null
                    )
                }
                return@launch
            }
            try {
                // 2026-09-11 排查修复：签名校验拆三态（安装包损坏 / 签名不一致 / 通过），
                // 文案由 UpdateManager 统一给出，不再出现「请卸载旧版」这类会引导用户清数据的措辞
                val installError = updateManager.installOrFailureMessage(file)
                if (installError == null) {
                    _state.update { it.copy(updateInfo = null, updateProgress = null) }
                } else {
                    _state.update {
                        it.copy(message = installError, updateInfo = null, updateProgress = null)
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        message = "安装失败：${e.message ?: "未知错误"}",
                        updateInfo = null,
                        updateProgress = null
                    )
                }
            }
        }
    }

    fun dismissUpdate() {
        _state.update { it.copy(updateInfo = null, updateProgress = null) }
    }

    // ---------- DeepSeek 余额 ----------

    /** 保存 API Key（即时持久化，输入即生效） */
    fun setDeepSeekApiKey(key: String) {
        _state.update { it.copy(deepSeekApiKey = key) }
        viewModelScope.launch {
            preferencesRepository.setDeepSeekApiKey(key)
        }
    }

    /** 查询账户余额（仅查看；key 为空或请求失败时在卡片内给出提示） */
    fun refreshDeepSeekBalance() {
        val apiKey = _state.value.deepSeekApiKey.trim()
        if (apiKey.isEmpty()) {
            _state.update { it.copy(deepSeekError = "请先填写 DeepSeek API Key") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(deepSeekLoading = true, deepSeekError = null) }
            runCatching { DeepSeekClient.fetchBalance(apiKey) }
                .onSuccess { balance ->
                    // 2026-09-18 批次 12（D4）：查成功就落一条本机快照（拿不到币种/金额时返回 null → 不记录，不猜值）
                    val now = System.currentTimeMillis()
                    DeepSeekUsage.snapshotFrom(balance, now)?.let { snapshot ->
                        val updated = DeepSeekUsage.append(
                            existing = DeepSeekUsage.parse(_state.value.preferences.deepSeekBalanceSnapshots),
                            snapshot = snapshot,
                            nowMillis = now
                        )
                        preferencesRepository.setDeepSeekBalanceSnapshots(DeepSeekUsage.encode(updated))
                    }
                    _state.update { it.copy(deepSeekBalance = balance, deepSeekLoading = false) }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(deepSeekBalance = null, deepSeekLoading = false, deepSeekError = "余额查询失败：${e.message}")
                    }
                }
        }
    }

    private val EXPORT_PAGE_SIZE = 500

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                SettingsViewModel(
                    application = app,
                    recordRepository = app.container.recordRepository,
                    categoryRepository = app.container.categoryRepository,
                    accountRepository = app.container.accountRepository,
                    goalRepository = app.container.goalRepository,
                    tagRepository = app.container.tagRepository,
                    preferencesRepository = app.container.preferencesRepository,
                    backupManager = app.container.backupManager,
                    updateManager = app.container.updateManager,
                    // 2026-09-11 排查修复：清空全部账目走真实 Room 事务
                    transactionRunner = app.container.transactionRunner,
                    suspendedBillRepository = app.container.suspendedBillRepository,
                    exclusionRuleRepository = app.container.exclusionRuleRepository,
                    notificationDiagnosticsStore = app.container.notificationDiagnosticsStore
                )
            }
        }
    }
}

