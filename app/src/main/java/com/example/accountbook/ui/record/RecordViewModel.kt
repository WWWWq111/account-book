package com.example.accountbook.ui.record

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.data.preferences.UserPreferences
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.PendingBillRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.data.repository.SuspendedBillRepository
import com.example.accountbook.data.repository.TagRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.usecase.GoalReachNotifier
import com.example.accountbook.domain.usecase.MerchantCategoryMemory
import com.example.accountbook.domain.usecase.RecordWriter
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.Tag
import com.example.accountbook.domain.model.matchesRecordType
import com.example.accountbook.domain.usecase.TransferManager
import com.example.accountbook.util.Formatters
import com.example.accountbook.domain.usecase.GoalReached
import com.example.accountbook.util.RecordChangeSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class RecordViewModel(
    private val recordRepository: RecordRepository,
    categoryRepository: CategoryRepository,
    private val accountRepository: AccountRepository,
    internal val transferManager: TransferManager,
    recordId: Long,
    /**
     * 新建账单的预填日期（账单页点分组日期标题进入）：只决定日期，时间取进入时的当前时间。
     * 编辑已有账单时以记录自带时间为准，本参数被忽略。
     */
    initialDate: LocalDate? = null,
    /** 待确认账单编辑（2026-10-06 批次 24 / R6）：非空时本页从 pending_bills 装载并只写回它 */
    internal val pendingBillId: Long? = null,
    /** 待确认账单仓库（仅 [pendingBillId] 非空时使用） */
    internal val pendingBillRepository: PendingBillRepository? = null,
    /** 暂存账单编辑（2026-12-03 批次 39 / R5）：非空时本页从 suspended_bills 装载，保存成功后转正 */
    internal val suspendedBillId: Long? = null,
    /** 暂存账单仓库（仅 [suspendedBillId] 非空时使用） */
    internal val suspendedBillRepository: SuspendedBillRepository? = null,
    /** 目标达成检查（2026-09-16）：账单保存成功后调用；旧构造点/单测不传则跳过 */
    private val goalReachNotifier: GoalReachNotifier? = null,
    /** 达成事件出口：由 AppRoot 弹窗展示 */
    private val pendingGoalReached: MutableStateFlow<List<GoalReached>>? = null,
    /**
     * 用户偏好流（2026-09-24 批次 17 R5 / R7）：提供账户选择器的隐藏集合与图标显示三态。
     * 默认空偏好 —— 既有构造点（含单测）不传也能编译，且行为与改动前一致（全部显示、图标+文字）。
     */
    private val preferences: Flow<UserPreferences> = flowOf(UserPreferences()),
    /**
     * 账单写入（2026-10-06 批次 24 / R7）：与「待确认账单」确认入账共用同一实现。
     * 默认由本类自行组装（单测 / 旧构造点不传也能编译，行为与改动前一致）；
     * 生产路径由 AppContainer 注入带 RoomTransactionRunner 的实例，使「写记录 + 改余额」成为整体事务。
     */
    recordWriter: RecordWriter? = null,
    /**
     * 标签仓库（2026-10-17 批次 29 / R2 二期）：提供可选标签、编辑时装载已打标签、
     * 以及新建标签。默认 null ⇒ 既有构造点（含待确认账单路径）不传也能编译、且行为不变。
     */
    internal val tagRepository: TagRepository? = null
) : ViewModel() {

    /** 保存 / 回滚的唯一实现；未注入时按旧行为自建（无事务执行器） */
    internal val writer: RecordWriter = recordWriter ?: RecordWriter(recordRepository, accountRepository)

    internal val _state = MutableStateFlow(
        RecordUiState(
            recordTime = initialDate?.atTime(LocalTime.now()) ?: LocalDateTime.now()
        )
    )
    val state: StateFlow<RecordUiState> = _state.asStateFlow()

    internal var existingRecord: Record? = null

    /** 编辑前的标签集合（未修改判定用：只改标签也必须真的落库） */
    internal var initialTagIds: List<Long> = emptyList()

    /**
     * 标签关联是否**可信**（2026-10-17 批次 32）。
     *
     * 默认 true（新建账单时本来就没有历史标签，必须把界面上的选择写进去）；
     * 只有「编辑已有账单、但读取标签失败」时才置 false —— 此时保存要传 null（= 本次不动标签），
     * 否则会用空集合覆盖掉用户真实标签，且界面上看不出任何异常（硬规则④）。
     * 2026-12-03 审查补充：暂存账单**转正**同样要按此口径传 tagIds——它写的是最终记录，
     * 用户选的标签若不传（null）就会被静默丢掉。
     */
    internal var tagsLoaded = true

    /** 商家索引（2026-12-06）：历史账单只遍历一次，避免每次输入都全表跑正则 */
    private var historyIndex: MerchantCategoryMemory.Index? = null

    /** 按当前备注 / 类型 / 可选分类重算建议（建议分类 == 当前分类时不提示） */
    private fun refreshSuggestion(state: RecordUiState): RecordUiState {
        // 索引还没建好就直接返回，别先白算一遍分类过滤（2026-12-06 审查 low）
        val index = historyIndex ?: return state
        val allowed = state.categories.filter { it.matchesRecordType(state.recordType) }
        val suggestion = MerchantCategoryMemory.suggest(
            remark = state.remark,
            index = index,
            type = state.recordType,
            allowedCategories = allowed,
            excludeRecordId = existingRecord?.id
        )?.takeIf { it.categoryId != state.categoryId }
        return if (suggestion == state.categorySuggestion) state else state.copy(categorySuggestion = suggestion)
    }

    init {
        viewModelScope.launch {
            // 只用于建索引的一次性快照，不必留成字段（2026-12-06 审查 low）
            val historyRecords = runCatching { recordRepository.getAll() }.getOrDefault(emptyList())
            historyIndex = MerchantCategoryMemory.buildIndex(historyRecords)
            _state.update { refreshSuggestion(it) }
        }
        // 标签全集（2026-10-17 批次 29 / R2 二期）：一直收集，新建后列表立刻更新
        tagRepository?.let { repository ->
            viewModelScope.launch {
                repository.observeAll().collect { tags -> _state.update { it.copy(allTags = tags) } }
            }
        }
        if (suspendedBillId != null && suspendedBillId > 0L) {
            viewModelScope.launch { loadSuspendedBill(suspendedBillId) }
        } else if (pendingBillId != null && pendingBillId > 0L) {
            viewModelScope.launch { loadPendingBill(pendingBillId) }
        } else if (recordId > 0L) {
            viewModelScope.launch {
                val record = recordRepository.observeById(recordId).first()
                if (record != null) {
                    existingRecord = record
                    // 已打标签（2026-10-17 批次 29 / R2 二期）：既用于渲染选中态，也作为「未修改判定」基线
                    val loadedTagIds = runCatching { tagRepository?.getRecordTags(recordId).orEmpty() }
                        .onFailure { tagsLoaded = false }
                        .getOrDefault(emptyList())
                    initialTagIds = loadedTagIds
                    _state.update { state ->
                        // 账户候选按被编辑记录的类型就地重算（账户流不会因类型变化重发）：
                        // 转账的转出仅资产/储蓄、转入还需排除转出账户，否则会短暂显示错误的候选
                        val options = filterHiddenAccounts(
                            options = buildAccountOptions(state.accounts, record.type),
                            hiddenIds = state.hiddenAccountIds,
                            keepId = record.accountId
                        )
                        val accountId = record.accountId ?: options.firstOrNull()?.account?.id
                        val toOptions = if (record.type == RecordType.TRANSFER) {
                            filterHiddenAccounts(
                                options = buildTransferTargetOptions(state.accounts, accountId),
                                hiddenIds = state.hiddenAccountIds,
                                keepId = record.toAccountId
                            )
                        } else {
                            emptyList()
                        }
                        state.copy(
                            isEditing = true,
                            recordType = record.type,
                            amountText = Formatters.formatAmountForInput(record.amount),
                            categoryId = record.categoryId,
                            recordTime = record.recordTime.atZone(ZoneId.systemDefault()).toLocalDateTime(),
                            remark = record.remark.orEmpty(),
                            accountId = accountId,
                            accountOptions = options,
                            toAccountOptions = toOptions,
                            toAccountId = record.toAccountId?.takeIf { id -> toOptions.any { it.account.id == id } }
                                ?: toOptions.firstOrNull()?.account?.id,
                            isTransferBill = record.type == RecordType.TRANSFER,
                            tagIds = loadedTagIds
                        )
                    }
                }
            }
        }

        viewModelScope.launch {
            categoryRepository.observeEnabled().collect { categories ->
                _state.update { state ->
                    val candidates = categories.filter { it.matchesRecordType(state.recordType) }
                    val currentId = state.categoryId
                    val categoryId = when {
                        currentId == null -> candidates.firstOrNull()?.id
                        candidates.any { it.id == currentId } -> currentId
                        // 编辑已有账单时保留原分类（可能已停用），避免保存时被静默改写
                        state.isEditing -> currentId
                        else -> candidates.firstOrNull()?.id
                    }
                    refreshSuggestion(
                        state.copy(
                            categories = categories,
                            // 切换收支后，可展示分类随之变化（列表侧再按类型过滤）
                            categoryId = categoryId
                        )
                    )
                }
            }
        }

        viewModelScope.launch {
            // 账户与偏好一起订阅（2026-09-24 批次 17 R5 / R7）：隐藏集合或图标三态变化时，
            // 选择列表要立即跟着变（用户在「编辑账户」页开关后返回即可看到）。
            combine(accountRepository.observeAll(), preferences) { accounts, prefs -> accounts to prefs }
                .collect { (accounts, prefs) ->
                    _state.update { state ->
                        val hidden = prefs.hiddenAccountIds
                        val options = filterHiddenAccounts(
                            options = buildAccountOptions(accounts, state.recordType),
                            hiddenIds = hidden,
                            keepId = keepSelectedAccountId(state.isEditing, state.accountId)
                        )
                        val currentId = state.accountId
                        val accountId = when {
                            state.isEditing && !state.isPendingBill -> currentId
                            currentId == null -> options.firstOrNull()?.account?.id
                            options.any { it.account.id == currentId } -> currentId
                            else -> options.firstOrNull()?.account?.id
                        }
                        val toOptions = if (state.isTransfer) {
                            filterHiddenAccounts(
                                options = buildTransferTargetOptions(accounts, accountId),
                                hiddenIds = hidden,
                                keepId = keepSelectedAccountId(state.isEditing, state.toAccountId)
                            )
                        } else {
                            emptyList()
                        }
                        state.copy(
                            accounts = accounts,
                            accountOptions = options,
                            accountId = accountId,
                            toAccountOptions = toOptions,
                            toAccountId = if (state.isTransfer) {
                                state.toAccountId?.takeIf { id -> toOptions.any { it.account.id == id } }
                                    ?: toOptions.firstOrNull()?.account?.id
                            } else {
                                state.toAccountId
                            },
                            hiddenAccountIds = hidden,
                            iconDisplayMode = prefs.iconDisplayMode
                        )
                    }
                }
        }
    }

    /** 切换记账类型：分类与可选账户随之切换，转账改选转入账户 */
    fun setRecordType(type: RecordType) {
        _state.update { state ->
            if (state.recordType == type) return@update state
            val candidates = state.categories.filter { it.matchesRecordType(type) }
            // 账户候选随类型变化（收入不含信用账户、转账转出仅资产/储蓄）：accountRepository 的流不会因类型变化重发，这里就地重算
            val options = filterHiddenAccounts(
                options = buildAccountOptions(state.accounts, type),
                hiddenIds = state.hiddenAccountIds,
                keepId = keepSelectedAccountId(state.isEditing, state.accountId)
            )
            val accountId = if (options.any { it.account.id == state.accountId }) {
                state.accountId
            } else {
                options.firstOrNull()?.account?.id
            }
            val toOptions = if (type == RecordType.TRANSFER) {
                filterHiddenAccounts(
                    options = buildTransferTargetOptions(state.accounts, accountId),
                    hiddenIds = state.hiddenAccountIds,
                    keepId = keepSelectedAccountId(state.isEditing, state.toAccountId)
                )
            } else {
                emptyList()
            }
            refreshSuggestion(
                state.copy(
                    recordType = type,
                    categoryId = candidates.firstOrNull()?.id ?: state.categoryId,
                    accountOptions = options,
                    accountId = accountId,
                    toAccountOptions = toOptions,
                    toAccountId = if (type == RecordType.TRANSFER) {
                        state.toAccountId?.takeIf { id -> toOptions.any { it.account.id == id } }
                            ?: toOptions.firstOrNull()?.account?.id
                    } else {
                        null
                    }
                )
            )
        }
    }

    fun setAmountText(text: String) {
        _state.update { it.copy(amountText = Formatters.sanitizeAmountInput(text)) }
    }

    /** 快捷比例填充：直接以「分」写入金额输入框（保持与手工输入同一份文本状态） */
    fun setAmountFen(fen: Long) {
        _state.update { it.copy(amountText = Formatters.formatAmountForInput(fen)) }
    }

    fun setCategory(categoryId: Long) {
        _state.update { refreshSuggestion(it.copy(categoryId = categoryId)) }
    }

    /** A2：采用商家→分类建议（只有用户点「采用」才真正改分类） */
    fun adoptCategorySuggestion() {
        val suggestion = _state.value.categorySuggestion ?: return
        _state.update { it.copy(categoryId = suggestion.categoryId, categorySuggestion = null) }
    }

    fun setRecordTime(dateTime: LocalDateTime) {
        _state.update { it.copy(recordTime = dateTime) }
    }

    fun setRemark(remark: String) {
        _state.update { refreshSuggestion(it.copy(remark = remark)) }
    }

    fun setAccount(accountId: Long) {
        _state.update {
            // 转账：转出账户变化后重算转入候选（不能转入自身）
            val toOptions = if (it.isTransfer) {
                filterHiddenAccounts(
                    options = buildTransferTargetOptions(it.accounts, accountId),
                    hiddenIds = it.hiddenAccountIds,
                    keepId = keepSelectedAccountId(it.isEditing, it.toAccountId)
                )
            } else {
                it.toAccountOptions
            }
            it.copy(
                accountId = accountId,
                toAccountOptions = toOptions,
                toAccountId = if (it.isTransfer) {
                    it.toAccountId?.takeIf { id -> toOptions.any { option -> option.account.id == id } }
                        ?: toOptions.firstOrNull()?.account?.id
                } else {
                    it.toAccountId
                }
            )
        }
    }

    /** 转账：选择转入账户 */
    fun setToAccount(accountId: Long) {
        _state.update { it.copy(toAccountId = accountId) }
    }

    fun consumeError() {
        _state.update { it.copy(errorMessage = null) }
    }

    /** 保存中标记：提交期间禁用按钮 + 忽略重复提交（2026-09-11 排查修复：连点会插入两条账单且余额扣两次） */
    internal val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    /**
     * 保存账单/转账。
     *
     * 2026-09-11 需求（提示按实际修改内容生成）：回调参数是**保存成功后的居中提示文案**，
     * `null` 表示「编辑时没有修改任何字段」——此时**不写库、不提示**，由界面直接关闭
     * （用户已确认的口径，见 docs/archive/20260911-需求分析.md 第 5 节）；新增账单没有基线，必然有变化。
     * 失败仍走既有 `errorMessage` 通道（页面内展示），不经过本回调。
     */

    fun save(onResult: (String?) -> Unit) {
        // 单飞：`viewModelScope.launch` 在 Main.immediate 下会同步执行到首个挂起点，因此第二次点击时标记已生效
        if (!_saving.compareAndSet(expect = false, update = true)) return
        val amount = Formatters.parseAmountToFen(_state.value.amountText) ?: run { _saving.value = false; return }
        // 暂存账单（R5）：保存 = 转正（走 RecordWriter 事务，成功后才删暂存行）
        if (_state.value.isSuspendedBill) {
            saveSuspendedBill(amount, onResult)
            return
        }
        // 待确认账单：只写回 pending_bills（不写 records、不动余额、不出目标提示）
        if (_state.value.isPendingBill) {
            savePendingBill(amount, onResult)
            return
        }
        if (_state.value.isTransfer) {
            saveTransfer(amount, onResult)
            return
        }
        saveRecord(amount, onResult)
    }

    private fun saveRecord(amount: Long, onResult: (String?) -> Unit) {
        val categoryId = _state.value.categoryId ?: run { _saving.value = false; return }
        val selectedAccountId = _state.value.accountId ?: run { _saving.value = false; return }
        val now = Instant.now()
        val time = _state.value.recordTime.atZone(ZoneId.systemDefault()).toInstant()
        viewModelScope.launch {
            try {
                val existing = existingRecord
                val type = _state.value.recordType
                // 2026-09-11 排查修复：编辑中的账单已被删除（账单页/首页删除，编辑页仍停在旧快照）时，
                // `@Update` 命中 0 行不会报错，但下面的余额增量照算 → 余额被改错。这里先复核存在性，
                // 不存在就提示并**直接结束**：不动余额、不写库（新增路径 existing 为 null，不受影响）。
                if (existing != null && !recordStillExists(existing.id)) {
                    _state.update { it.copy(errorMessage = DELETED_RECORD_MESSAGE) }
                    return@launch
                }
                val updated = existing?.copy(
                    type = type,
                    amount = amount,
                    categoryId = categoryId,
                    recordTime = time,
                    remark = _state.value.remark.trim().ifEmpty { null },
                    updatedAt = now,
                    accountId = selectedAccountId
                )
                val created = if (existing == null) {
                    Record(
                        type = type,
                        amount = amount,
                        categoryId = categoryId,
                        recordTime = time,
                        remark = _state.value.remark.trim().ifEmpty { null },
                        createdAt = now,
                        updatedAt = now,
                        accountId = selectedAccountId
                    )
                } else {
                    null
                }
                // 未修改判定（2026-09-11 需求）：编辑时没有任何字段变化 → 不写库、不提示、直接关闭。
                // 比较对象是**实际要写入的记录**（`updated`）；新增账单没有基线（changed == null）必然继续走写入。
                val written = updated ?: created!!
                val changed = existing?.let { before ->
                    RecordChangeSummary.changedFields(
                        RecordChangeSummary.snapshot(before),
                        RecordChangeSummary.snapshot(written)
                    )
                }
                // 标签也要参与「未修改判定」（2026-10-17 批次 29 / R2 二期）：
                // 只改了标签而字段没变时，若这里直接返回，用户的打标会被静默丢掉
                val tagsChanged = _state.value.tagIds.toSet() != initialTagIds.toSet()
                if (changed != null && changed.isEmpty() && !tagsChanged) {
                    onResult(null)
                    return@launch
                }
                // 校验 + 写记录 + 余额联动 + 标签关联全部交给 RecordWriter（记账页与确认弹窗同一实现、同一事务）；
                // 校验失败不写任何东西，返回文案走既有 errorMessage 通道就地提示
                // 标签读取失败时传 null（= 本次不动标签），绝不拿空集合覆盖（见 tagsLoaded 注释）
                val error = writer.save(existing, written, if (tagsLoaded) _state.value.tagIds else null)
                if (error != null) {
                    _state.update { it.copy(errorMessage = error) }
                    return@launch
                }
                notifyGoalReached(type)
                onResult(
                    when {
                        updated == null -> "已保存账单 · ${timeTextOf(time)}"
                        // 只改标签：字段列表为空，不能拼成「已更新账单 · 」这种半截文案
                        changed!!.isEmpty() -> "已更新账单 · 标签"
                        else -> RecordChangeSummary.updateMessage("已更新账单", changed) +
                            RecordChangeSummary.timeSuffix(changed, timeTextOf(time))
                    }
                )
            } catch (e: Exception) {
                // 2026-09-11 排查修复：普通账单保存原先没有兜底，insert/update 或余额写回抛错会让
                // viewModelScope 直接崩（用户只看到页面卡在「保存」上）。改动范围仅限异常兜底：
                // 文案经既有 errorMessage 通道回传，_saving 由 finally 复位，不改任何签名语义。
                _state.update { it.copy(errorMessage = RecordWriter.saveFailureMessage(e)) }
            } finally {
                _saving.value = false
            }
        }
    }

    /** 保存后用于提示的日期时间（沿用既有格式「M月D日 HH:mm」） */
    internal fun timeTextOf(time: Instant): String = Formatters.formatDateTime(time)

    /**
     * 账单保存成功后检查目标达成（2026-09-16 用户确认）：支出 → 消费上限、收入 → 攒钱目标。
     *
     * 检查失败**不影响**记账结果（runCatching 兜底）；命中时事件交给 [pendingGoalReached]，
     * 由 AppRoot 弹普通提示弹窗（记账页随后会 pop，挂在应用根上才不会被一起关掉）。
     */
    internal fun notifyGoalReached(type: RecordType) {
        val notifier = goalReachNotifier ?: return
        val pending = pendingGoalReached ?: return
        if (type == RecordType.TRANSFER) return
        viewModelScope.launch {
            val events = runCatching {
                notifier.onRecordSaved(
                    trigger = type,
                    accounts = accountRepository.getAll(),
                    records = recordRepository.getAll()
                )
            }.getOrDefault(emptyList())
            if (events.isNotEmpty()) pending.value = events
        }
    }

    /** 记录是否仍存在于数据库（编辑保存前的复核；查询本身失败按「仍存在」处理，交由写库路径兜底） */
    internal suspend fun recordStillExists(id: Long): Boolean =
        runCatching { recordRepository.getById(id) != null }.getOrDefault(true)

    // 保存校验 / 余额联动 / 写库兜底文案已上移到 domain/usecase/RecordWriter.kt
    // （2026-10-06 批次 24 / R7、D11）：记账页与「待确认账单」确认入账共用同一实现与同一事务。

    // 账户候选的排序与隐藏过滤已抽到同包的顶层纯函数（AccountSelection.kt）：
    // 记账页选择器与「编辑账户」页共用同一排序键，顺序一致性由单测钉住。

    companion object {
        /**
         * 2026-09-11 排查修复：编辑中的账单/转账已被删除（账单页或首页删掉，编辑页仍停在旧快照）时，
         * 保存前复核失败的统一文案——不写库、不动余额，提示用户自行返回列表。
         */
        internal const val DELETED_RECORD_MESSAGE = "该账单已被删除，请返回列表"

        /** 转账比较用的分类占位：转账没有分类概念，两侧同值即不会把「分类」报成变更 */
        internal const val TRANSFER_PLACEHOLDER_CATEGORY = 0L

        /** 标签名上限（2026-10-17 批次 29 / R2 二期）：与展示行宽匹配，超限就地报错不截断 */
        // 2026-10-17 批次 32：真正定义已下沉到 domain（导入路径也要用），这里只做转发，
    // 保留旧名字是为了不动调用点（TagDialogs 等处仍引用 RecordViewModel.MAX_TAG_NAME_CHARS）。
    internal const val MAX_TAG_NAME_CHARS = com.example.accountbook.domain.model.MAX_TAG_NAME_CHARS

        /** 新建标签按顺序循环取色（与分类/账户同一套色板口径；颜色只影响图例，不影响统计） */
        internal val TAG_COLORS = listOf(
            "#FF1E88E5", "#FF43A047", "#FFFB8C00", "#FF8E24AA",
            "#FF00897B", "#FFE53935", "#FF3949AB", "#FF6D4C41"
        )

        fun factory(recordId: Long, initialDate: LocalDate? = null): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                RecordViewModel(
                    recordRepository = app.container.recordRepository,
                    categoryRepository = app.container.categoryRepository,
                    accountRepository = app.container.accountRepository,
                    transferManager = app.container.transferManager,
                    recordWriter = app.container.recordWriter,
                    recordId = recordId,
                    initialDate = initialDate,
                    goalReachNotifier = app.container.goalReachNotifier,
                    pendingGoalReached = app.container.pendingGoalReached,
                    // R5 / R7：账户选择器的隐藏集合与图标显示三态都来自同一份用户偏好
                    preferences = app.container.preferencesRepository.preferences,
                    // R2 二期：标签选择与新建
                    tagRepository = app.container.tagRepository
                )
            }
        }

        /** 待确认账单编辑页工厂（2026-10-06 批次 24 / R6）：从 pending_bills 装载、只写回它 */
        fun pendingBillFactory(pendingBillId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                RecordViewModel(
                    recordRepository = app.container.recordRepository,
                    categoryRepository = app.container.categoryRepository,
                    accountRepository = app.container.accountRepository,
                    transferManager = app.container.transferManager,
                    recordWriter = app.container.recordWriter,
                    recordId = 0L,
                    pendingBillId = pendingBillId,
                    pendingBillRepository = app.container.pendingBillRepository,
                    // R2 二期：待确认账单编辑页同样可打标签（标签随账单一起入账）
                    tagRepository = app.container.tagRepository,
                    goalReachNotifier = app.container.goalReachNotifier,
                    pendingGoalReached = app.container.pendingGoalReached,
                    preferences = app.container.preferencesRepository.preferences
                )
            }
        }

        /**
         * 暂存账单编辑页工厂（2026-12-03 批次 39 / R5）：从 suspended_bills 装载，
         * 保存 = 走普通入账链路后转正（成功才删暂存行）。
         */
        fun suspendedBillFactory(suspendedBillId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                RecordViewModel(
                    recordRepository = app.container.recordRepository,
                    categoryRepository = app.container.categoryRepository,
                    accountRepository = app.container.accountRepository,
                    transferManager = app.container.transferManager,
                    recordWriter = app.container.recordWriter,
                    recordId = 0L,
                    suspendedBillId = suspendedBillId,
                    suspendedBillRepository = app.container.suspendedBillRepository,
                    tagRepository = app.container.tagRepository,
                    goalReachNotifier = app.container.goalReachNotifier,
                    pendingGoalReached = app.container.pendingGoalReached,
                    preferences = app.container.preferencesRepository.preferences
                )
            }
        }
    }
}
