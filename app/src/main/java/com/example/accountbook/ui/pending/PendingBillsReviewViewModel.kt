package com.example.accountbook.ui.pending

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.domain.model.BillNotificationSources
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.preferences.NotificationDiagnosticEntry
import com.example.accountbook.data.preferences.NotificationDiagnosticsStore
import com.example.accountbook.data.preferences.NotificationDropReason
import com.example.accountbook.domain.model.PendingBill
import com.example.accountbook.data.preferences.UserPreferencesRepository
import com.example.accountbook.data.repository.PendingBillRepository
import com.example.accountbook.data.repository.SuspendedBillRepository
import com.example.accountbook.data.repository.ExclusionRuleRepository
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.domain.model.matchesRecordType
import com.example.accountbook.domain.usecase.AccountOrdering
import com.example.accountbook.domain.usecase.NotificationExclusionPolicy
import com.example.accountbook.domain.model.BillPresetMemory
import com.example.accountbook.domain.usecase.PendingBillPreset
import com.example.accountbook.domain.usecase.PendingBillExpiry
import com.example.accountbook.domain.usecase.PendingBillRetention
import com.example.accountbook.domain.usecase.RecordWriter
import com.example.accountbook.domain.usecase.TransferManager
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

class PendingBillsReviewViewModel(
    private val pendingBillRepository: PendingBillRepository,
    /** 暂存账单（2026-12-03 批次 39 / R5）：确认添加失败的单条账单落到这里，不丢、不挡整批 */
    private val suspendedBillRepository: SuspendedBillRepository,
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val recordWriter: RecordWriter,
    /**
     * 转账入账（2026-10-09 批次 26）：转账**必须**走它与 [recordWriter] 分工——
     * `BalanceDelta.of()` 对 TRANSFER 返回 0，走 RecordWriter 会「落记录但两端余额不动」，违反账目自洽。
     */
    private val transferManager: TransferManager,
    /** 偏好读写（子开关等）；排除清单本身已于 2026-12-06 搬到独立 Room 库 */
    private val preferencesRepository: UserPreferencesRepository,
    /** 排除清单（2026-12-06 存储重构）：独立 Room 库，按行读写、不设上限 */
    private val exclusionRuleRepository: ExclusionRuleRepository? = null,
    /** 清理结果的诊断落点（2026-10-06 批次 25）；默认 null → 单测不写诊断，行为不变 */
    private val diagnosticsStore: NotificationDiagnosticsStore? = null
) : ViewModel() {

    /**
     * 被标记「已移除」的草稿 id（2026-10-17 批次 29 / R1）。
     *
     * **只存在于内存**：它是弹窗内的草稿态，杀进程 / 重开后回到未标记（但已写入排除清单的规则仍然生效，
     * 这类通知也不会再生成草稿）。点「确认添加」时才写入排除清单并丢弃这些草稿。
     */
    private val _excludedIds = MutableStateFlow<Set<Long>>(emptySet())
    val excludedIds: StateFlow<Set<Long>> = _excludedIds.asStateFlow()

    /**
     * 批量确认的选择态（2026-10-22 批次 35 / N5）：**默认全选**，只记「被取消勾选」的 id，
     * 这样新到的草稿自动是选中态，不需要监听 rows 变化去同步集合。
     */
    private val _deselectedIds = MutableStateFlow<Set<Long>>(emptySet())

    /** 勾选 / 取消勾选一行 */
    fun toggleSelected(id: Long) {
        _deselectedIds.update { if (id in it) it - id else it + id }
    }

    /** 全选 / 全不选（传当前全部行 id） */
    fun setAllSelected(allIds: Collection<Long>, selected: Boolean) {
        _deselectedIds.value = if (selected) emptySet() else allIds.toSet()
    }

    /** 标记 / 取消「已移除」 */
    fun toggleExcluded(id: Long) {
        _excludedIds.update { if (id in it) it - id else it + id }
    }

    val rows: StateFlow<List<PendingBillRow>> = combine(
        pendingBillRepository.observeAll(),
        accountRepository.observeAll(),
        categoryRepository.observeAll(),
        pendingBillRepository.observeMergedSources(),
        // 预设记忆（N5 的「依据」）：只读，用来解释「为什么预选了这个账户 / 分类」
        preferencesRepository.preferences
    ) { bills, accounts, categories, mergedSources, prefs ->
        val parentNameById = accounts.filter { it.parentId == null }.associate { it.id to it.name }
        val accountLabelById = accounts.associate { account ->
            val parentName = account.parentId?.let { parentNameById[it] }
            account.id to (if (parentName.isNullOrEmpty()) account.name else parentName + "·" + account.name)
        }
        val categoryById = categories.associateBy { it.id }
        val accountById = accounts.associateBy { it.id }
        bills.map { bill ->
            val category = bill.categoryId?.let { categoryById[it] }
            // R2 兼容旧草稿（2026-10-10 批次 28）：草稿里可能存着**父账户 / 未激活账户**（本版之前的选择层
            // 允许选到）。这类 id 一律按「未选择」呈现并标红，逼用户重选——不许拿它入账，否则支出 / 收入
            // 走 RecordWriter 时余额联动会被静默跳过（「有账单、没余额变化」= 账目不自洽）。
            val selectableIds = AccountOrdering.selectableAccounts(accounts, bill.type).map { it.id }.toSet()
            val accountId = bill.accountId?.takeIf { it in selectableIds }
            val toAccountId = bill.toAccountId?.takeIf { id ->
                bill.type == RecordType.TRANSFER &&
                    AccountOrdering.transferTargets(accounts, accountId).any { it.id == id }
            }
            // 依据（N5 / 批次 37）：**与监听服务落草稿时调用同一个函数**，禁止界面侧另写判定——
            // 此前就是两套逻辑，才出现「依据说上次用过、实际是碰巧默认」的假证据。
            // 只用于界面提示；用户改名/删账户后依据可能变，可接受。
            // 与监听服务落草稿时**完全同参**（同样剔除隐藏账户），否则「依据」会与真实取值错开。
            val presetCandidates = AccountOrdering.selectableAccounts(accounts, bill.type)
                .filter { it.id !in prefs.hiddenAccountIds }
            val rememberedAccount = prefs.billPresetAccount[bill.sourcePackage]
            val preset = PendingBillPreset.pickAccount(bill.rawText, presetCandidates, rememberedAccount)
            val accountBasis = when {
                accountId == null -> null
                preset.account?.id == accountId -> preset.basisText()
                else -> "账户：默认"
            }
            val merchantKey = PendingBillPreset.normalizeMerchant(bill.rawText)
            val rememberedCategory = merchantKey?.let {
                prefs.billPresetCategory[BillPresetMemory.categoryKey(bill.sourcePackage, it)]
            }
            val categoryBasis = when {
                category == null -> null
                category.id == rememberedCategory -> "分类：上次用过"
                else -> "分类：默认"
            }
            PendingBillRow(
                id = bill.id,
                sourceLabel = BillNotificationSources.labelOf(bill.sourcePackage),
                sourcePackage = bill.sourcePackage,
                amountText = Formatters.formatAmount(bill.amountFen),
                type = bill.type,
                category = category,
                accountId = accountId,
                accountLabel = accountId?.let { accountLabelById[it] },
                account = accountId?.let { accountById[it] },
                toAccountId = toAccountId,
                toAccountLabel = toAccountId?.let { accountLabelById[it] },
                toAccount = toAccountId?.let { accountById[it] },
                mergedSources = mergedSources[bill.id].orEmpty().map { BillNotificationSources.labelOf(it) },
                timeText = Formatters.formatDateTime(bill.recordTime),
                rawText = bill.rawText,
                basis = listOfNotNull(accountBasis, categoryBasis).joinToString(" · ").ifEmpty { null }
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 当前被勾选的草稿 id（= 全部行 − 被取消勾选的）；默认全选 */
    val selectedIds: StateFlow<Set<Long>> = combine(rows, _deselectedIds) { all, deselected ->
        all.map { it.id }.filterNot { it in deselected }.toSet()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * 已启用分类（快速选择用，2026-10-06 批次 25）：界面按当前行的性质再筛（[matchesRecordType]），
     * 保证「支出行只列支出 + 通用分类」，与记账页同一口径。
     */
    val enabledCategories: StateFlow<List<Category>> = categoryRepository.observeEnabled()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 账户选择层用（2026-10-09 批次 26）：转出 / 转入两张 chip 与各自的选择层共用。
     * 刻意**不套用记账页的隐藏集合**——这里是「补一笔已发生的转账」，用户可能要选记账页里隐藏的账户；
     * 合法性由 [TransferManager] 兜底（未激活 / 信用做转出 / 两端相同都会给出明确文案）。
     */
    val enabledAccounts: StateFlow<List<Account>> = accountRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 快速改分类（2026-10-06 批次 25）：只写回草稿，不入账、不动余额；失败回传文案。
     * 调用方只传「同一性质下已启用」的分类 id，因此这里不做性质校验。
     */
    fun updateCategory(id: Long, categoryId: Long, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val error = runCatching {
                val bill = pendingBillRepository.getById(id) ?: error("该账单已被处理")
                pendingBillRepository.update(bill.copy(categoryId = categoryId))
            }.exceptionOrNull()
            onResult(error?.let { "保存失败：" + (it.message ?: it.javaClass.simpleName) })
        }
    }

    /**
     * 快速改性质（2026-10-06 批次 25；2026-10-09 批次 26 支持「转账」）：写回草稿，并**顺手消掉非法组合**——
     * ① 收入不可选信用账户、**转账的转出必须是资产 / 储蓄**（TransferManager 的既有校验）
     *    ⇒ 切到收入或转账且当前账户是信用账户时把账户清空（该行标红让用户重选）；
     * ② 分类必须与性质匹配 ⇒ 当前分类不适用于新性质时清空；转账不需要分类，直接清空
     *    （转账分类由 TransferManager 自己确保）；
     * ③ 离开转账时清掉**转入账户**，避免留下过期组合。
     * 三项都**不静默**：清空后界面按缺账户/缺分类标红，用户必须补齐才能确认。
     */
    fun updateType(id: Long, type: RecordType, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val error = runCatching {
                val bill = pendingBillRepository.getById(id) ?: error("该账单已被处理")
                val account = bill.accountId?.let { accountRepository.getById(it) }
                val creditOut = account?.isCredit == true
                val accountId = if (creditOut && (type == RecordType.INCOME || type == RecordType.TRANSFER)) {
                    // 收入不能用信用账户；转账的转出必须是资产 / 储蓄（与 TransferManager 同口径）
                    null
                } else {
                    bill.accountId
                }
                val category = bill.categoryId?.let { categoryRepository.getById(it) }
                val categoryId = if (type == RecordType.TRANSFER) {
                    // 转账不需要业务分类（TransferManager 会确保内置「转账」分类）
                    null
                } else {
                    category?.takeIf { it.matchesRecordType(type) }?.id
                }
                pendingBillRepository.update(
                    bill.copy(
                        type = type,
                        accountId = accountId,
                        categoryId = categoryId,
                        toAccountId = if (type == RecordType.TRANSFER) bill.toAccountId else null
                    )
                )
            }.exceptionOrNull()
            onResult(error?.let { "保存失败：" + (it.message ?: it.javaClass.simpleName) })
        }
    }

    /**
     * 快速改**账户**（2026-10-09 批次 26）：性质为转账时它就是**转出账户**，否则是普通记账账户。
     * 只写回草稿，不入账、不动余额。
     */
    fun updateAccount(id: Long, accountId: Long, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val error = runCatching {
                val bill = pendingBillRepository.getById(id) ?: error("该账单已被处理")
                // 收入不能用信用账户；转账的转出只能是资产 / 储蓄（与 [updateType] / TransferManager 同口径）。
                // 选择层已经过滤掉这些项，这里是**兜底**：手滑 / 旧草稿也要就地挡下（不许静默写入）。
                if (bill.type != RecordType.EXPENSE) {
                    val account = accountRepository.getById(accountId)
                        ?: error("该账户已不存在，请重新选择")
                    if (account.isCredit) {
                        error(
                            if (bill.type == RecordType.TRANSFER) {
                                "转账的转出账户只能是资产 / 储蓄"
                            } else {
                                "收入不能用信用账户，请改选资产 / 储蓄账户"
                            }
                        )
                    }
                }
                // R2 守门（2026-10-10 批次 28）：账户必须是**已激活的子账户**且性质用得上。
                // 父账户 / 未激活账户一律挡下——支出与收入走 RecordWriter 时未激活账户会**静默跳过余额联动**，
                // 写成「有账单、没余额变化」的不自洽账目，因此不能靠下游沉默兜底。
                if (AccountOrdering.selectableAccounts(accountRepository.getAll(), bill.type)
                        .none { it.id == accountId }
                ) {
                    error("该账户不能用于记账（未激活 / 账户组 / 性质不符），请重选")
                }
                pendingBillRepository.update(bill.copy(accountId = accountId))
            }.exceptionOrNull()
            onResult(error?.let { "保存失败：" + (it.message ?: it.javaClass.simpleName) })
        }
    }

    /** 快速改**转入账户**（仅转账行用，2026-10-09 批次 26）：只写回草稿；失败回传文案 */
    fun updateToAccount(id: Long, toAccountId: Long, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val error = runCatching {
                val bill = pendingBillRepository.getById(id) ?: error("该账单已被处理")
                // R2 守门：转入必须是 transferTargets 里的账户（排除转出自身 / 未激活 / 父账户）
                if (AccountOrdering.transferTargets(accountRepository.getAll(), bill.accountId)
                        .none { it.id == toAccountId }
                ) {
                    error("该账户不能作为转入账户（未激活 / 账户组 / 与转出相同），请重选")
                }
                pendingBillRepository.update(bill.copy(toAccountId = toAccountId))
            }.exceptionOrNull()
            onResult(error?.let { "保存失败：" + (it.message ?: it.javaClass.simpleName) })
        }
    }

    /**
     * 确认添加：逐条入账，成功即从暂存表删除。
     * **按性质分流**（2026-10-09 批次 26）：支出 / 收入走 [RecordWriter]（与记账页同一实现、同一事务）；
     * **转账走 [TransferManager]**（同一事务，两端余额联动 + 还款语义）——绝不用 RecordWriter 处理转账。
     * 全部成功回调 null（宿主关弹窗 + 成功提示）；任一条失败回传第一条错误文案，
     * **失败行保留待处理**（弹窗保持打开）。
     */
    fun confirmAll(onResult: (ConfirmResult) -> Unit) {
        viewModelScope.launch {
            var firstError: String? = null
            var bookedCount = 0
            var suspendedCount = 0
            var duplicateCount = 0
            // 2026-10-06 sweep（R4）：getAll / deleteById 都可能抛（Room 异常），
            // 没有这层兜底时协程直接失败、onResult 永不回调 → 弹窗永久停在「正在添加…」。
            try {
                // 排除清单（2026-10-17 批次 29 / R1，2026-12-04 改）：先把被标记「已移除」的草稿提炼成规则写进清单，
                // 写进去的对应草稿丢弃；清单满的少数留在待确认里，不因此中止其余账目的入账。
                val excludedNow = _excludedIds.value
                if (excludedNow.isNotEmpty()) {
                    val excludedBills = pendingBillRepository.getAll().filter { it.id in excludedNow }
                    if (excludedBills.isNotEmpty()) {
                        // 2026-12-06 存储重构：在独立 Room 库里按行读写（不再解码 / 重写整份 JSON）。
                        // 写入抛错时草稿保留在待确认里，由外层 catch 报告，不静默丢弃。
                        val repo = exclusionRuleRepository ?: error("排除清单存储未初始化")
                        val applied = NotificationExclusionPolicy.applyExcluded(
                            existing = repo.getAll(),
                            excluded = excludedBills.map { it.sourcePackage to it.rawText },
                            nowMillis = System.currentTimeMillis()
                        )
                        if (applied.added > 0 || applied.reenabled > 0) {
                            repo.applyDiff(applied.rules)
                        }
                        excludedBills.forEach { pendingBillRepository.deleteById(it.id) }
                        _excludedIds.update { it - excludedBills.map { bill -> bill.id }.toSet() }
                    }
                }
                // 同步算选中集（2026-10-22 自审）：`selectedIds` 是 stateIn 派生的，刚打开弹窗时可能还是初始空集，
                // 若直接读它，会「一条都不入账却弹已添加」——这里用原始 rows 与取消集合现算，避免竞态。
                val selectedNow = rows.value.map { it.id }.filterNot { it in _deselectedIds.value }.toSet()
                pendingBillRepository.getAll().forEach { bill ->
                    // 已排除的行一律不入账（即使上面的规则写入失败，它们也必须留在待确认里等用户处理）
                    if (bill.id in excludedNow) return@forEach
                    // 未勾选的行也不入账，原样留在待确认里（N5）
                    if (bill.id !in selectedNow) return@forEach
                    // R5（2026-12-03）：单条失败不再中断整批，也不丢草稿——转成「暂存账单」可见可改可转正。
                    val reason = tryBook(bill) { accountId, categoryId ->
                        rememberBookPreset(bill, accountId, categoryId)
                    }
                    if (reason == null) {
                        // 草稿已在写入事务内删除（tryBook 的 alsoInTransaction），这里不再单独删
                        bookedCount++
                        return@forEach
                    }
                    when (val outcome = suspendBill(bill, reason)) {
                        SuspendOutcome.Inserted -> {
                            suspendedCount++
                            pendingBillRepository.deleteById(bill.id)
                        }
                        // C2（2026-12-06 brooks 审查）：先去重键是「pending:草稿自增 id」，恢复备份后
                        // 新草稿 id 会撞上已导入的暂存行；Duplicate 被判成功就会删草稿且无任何提示。
                        // 现在去重键改为内容稳定键，命中重复只计数、不重复入账，并告知用户。
                        SuspendOutcome.Duplicate -> duplicateCount++
                        is SuspendOutcome.Failed -> if (firstError == null) {
                            // 暂存也写不进去（已达 200 条上限 / 库异常）：草稿必须留在待确认里，说清真正的原因
                            firstError = outcome.message
                        }
                    }
                }
            } catch (e: CancellationException) {
                // 协程被取消（ViewModel 被清掉）不是业务失败：原样抛出，别被下面的兜底吞掉（ocr 审查 #9）
                throw e
            } catch (e: Exception) {
                if (firstError == null) {
                    firstError = "入账失败：" + (e.message ?: e.javaClass.simpleName)
                }
            } finally {
                // 无论如何都要回调：宿主只在 onResult 里复位 confirming（硬规则：不许静默失败）
                onResult(ConfirmResult(firstError, bookedCount, suspendedCount, duplicateCount))
            }
        }
    }

    /**
     * 试写入账（R5）：成功返回 null，失败返回给用户看的**原因原文**。
     *
     * 缺账户 / 缺分类、账户不可记账、余额不足、转账两端不合法都走这里——不再让一条账单挡住整批。
     */
    /** 预设学习尽力而为：任何异常都吞掉（账已入账，预设没记住不影响数据），但取消必须继续上抛 */
    private suspend fun rememberBookedPreset(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 忽略：账已入账，预设没记住不影响数据
        }
    }

    private suspend fun tryBook(
        bill: PendingBill,
        onBooked: suspend (accountId: Long, categoryId: Long) -> Unit
    ): String? {
        val accountId = bill.accountId
        val categoryId = bill.categoryId
        if (bill.type == RecordType.TRANSFER) {
            val toAccountId = bill.toAccountId
            if (accountId == null || toAccountId == null) return "缺少转出或转入账户"
            val transferError = transferManager.create(
                fromAccountId = accountId,
                toAccountId = toAccountId,
                amount = bill.amountFen,
                recordTime = bill.recordTime,
                remark = bill.remark,
                // W5（2026-12-06 brooks 审查）：删草稿必须与入账同事务，否则删除失败会让同一条钱再记一次
                alsoInTransaction = { pendingBillRepository.deleteById(bill.id) }
            )
            if (transferError == null) {
                // 2026-12-06 发布前审查（Critical）：预设学习要查分类表 + 写偏好，若它抛异常，
                // 转账已经提交却会计成「失败」——草稿不删、用户再点一次就是重复转账。
                rememberBookedPreset { onBooked(accountId, categoryId ?: transferCategoryId()) }
            }
            return transferError
        }
        if (accountId == null || categoryId == null) return "缺少账户或分类"
        // R2 守门：入账前复核账户仍可记账（父账户 / 未激活若进了 RecordWriter，余额联动会被静默跳过）
        if (AccountOrdering.selectableAccounts(accountRepository.getAll(), bill.type).none { it.id == accountId }) {
            return "账户不可用于记账（未激活 / 账户组）"
        }
        val now = Instant.now()
        val error = recordWriter.save(
            null,
            Record(
                type = bill.type,
                amount = bill.amountFen,
                categoryId = categoryId,
                recordTime = bill.recordTime,
                remark = bill.remark,
                accountId = accountId,
                createdAt = now,
                updatedAt = now
            ),
            alsoInTransaction = { pendingBillRepository.deleteById(bill.id) }
        )
        if (error == null) {
            // 2026-12-03 审查 W11：预设学习是尽力而为，抛异常不能把整批「确认添加」带崩
            rememberBookedPreset { onBooked(accountId, categoryId) }
        }
        return error
    }

    /** 转账账单没有分类（转账分类固定），学习预设时用它兜底 */
    private suspend fun transferCategoryId(): Long =
        categoryRepository.getAll().firstOrNull { it.name == com.example.accountbook.util.DefaultCategories.TRANSFER_NAME }?.id
            ?: 0L

    /**
     * 学习（2026-10-17 批次 33 / D9）：记住这次入账用的账户 / 分类，下次同来源直接预设。
     * 不用 runCatching —— 它会把 CancellationException 也吞成「失败值」，让协程取消语义失效（ocr 审查 W1）。
     */
    private suspend fun rememberBookPreset(bill: PendingBill, accountId: Long, categoryId: Long) {
        // 转账分类兜底失败时 categoryId 为 0：宁可不记预设，也不写一条指向不存在分类的记忆
        if (categoryId <= 0L) return
        try {
            preferencesRepository.rememberBillPreset(
                sourcePackage = bill.sourcePackage,
                accountId = accountId,
                categoryId = categoryId,
                merchantKey = PendingBillPreset.normalizeMerchant(bill.rawText)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 忽略：学习是尽力而为
        }
    }

    /**
     * 写入一条暂存账单；返回 null = 已暂存（含「这条草稿之前就暂存过」），否则返回给用户看的原因。
     *
     * 2026-12-03 审查 W4：四种结果分开处理 —— 上限 / 写库异常不能让用户以为是「重复」，也不能都报成「上限」。
     */
    private suspend fun suspendBill(bill: PendingBill, reason: String): SuspendOutcome {
        val now = Instant.now()
        val result = suspendedBillRepository.insert(
            SuspendedBill(
                sourcePackage = bill.sourcePackage,
                rawText = bill.rawText,
                amountFen = bill.amountFen,
                type = bill.type,
                categoryId = bill.categoryId,
                accountId = bill.accountId,
                toAccountId = bill.toAccountId,
                recordTime = bill.recordTime,
                remark = bill.remark,
                reason = reason,
                // C2：去重键必须由内容推导，不能用草稿自增 id —— 备份导入后 id 会从 1 重新计数，
                // 新草稿会撞上已导入的 "pending:N"，整条账单被判重复而静默消失。
                dedupKey = "pending:" + bill.recordTime.toEpochMilli() + ":" + bill.amountFen + ":" +
                    (bill.sourcePackage?.hashCode() ?: 0) + ":" + (bill.rawText?.hashCode() ?: 0),
                createdAt = now,
                updatedAt = now
            )
        )
        return when (result) {
            SuspendedBillRepository.InsertResult.Inserted -> SuspendOutcome.Inserted
            // 已经暂存过同一条内容：不重复入账，但也不能当成功删掉草稿还不吭声
            SuspendedBillRepository.InsertResult.Duplicate -> SuspendOutcome.Duplicate
            SuspendedBillRepository.InsertResult.LimitReached ->
                SuspendOutcome.Failed(suspendedBillRepository.limitMessage())
            is SuspendedBillRepository.InsertResult.Failed ->
                SuspendOutcome.Failed("暂存失败：" + result.message)
        }
    }
    /**
     * 进入前台时的保留期 / 上限清理（2026-10-06 批次 25 / 用户拍板 7 天、50 条、丢最旧）。
     *
     * 返回**给用户看的清理文案**（null = 本次没清理任何东西，界面不显示）；同时按类别写诊断。
     * 查询/删除异常一律吞掉并返回 null —— 清理是维护动作，不能因此让弹窗路径崩掉；
     * 但「清理了几条」绝不静默：有清理就一定有文案与诊断。
     */
    suspend fun expireStaleDrafts(): String? {
        val expiry = runCatching { pendingBillRepository.expireByPolicy() }.getOrNull() ?: return null
        if (expiry.isEmpty) return null
        recordExpiry(expiry)
        return expiry.message()
    }

    private suspend fun recordExpiry(expiry: PendingBillExpiry) {
        val store = diagnosticsStore ?: return
        val now = System.currentTimeMillis()
        runCatching {
            if (expiry.expiredIds.isNotEmpty()) {
                store.append(
                    NotificationDiagnosticEntry(
                        occurredAt = now,
                        packageName = "",
                        label = "待确认账单",
                        reason = NotificationDropReason.PENDING_EXPIRED,
                        text = "清理 " + expiry.expiredIds.size + " 条（超过 " +
                            PendingBillRetention.MAX_AGE_DAYS + " 天）"
                    )
                )
            }
            if (expiry.overflowIds.isNotEmpty()) {
                store.append(
                    NotificationDiagnosticEntry(
                        occurredAt = now,
                        packageName = "",
                        label = "待确认账单",
                        reason = NotificationDropReason.PENDING_OVERFLOW,
                        text = "清理 " + expiry.overflowIds.size + " 条（超过上限 " +
                            PendingBillRetention.MAX_COUNT + " 条，已丢最旧）"
                    )
                )
            }
        }
    }

    /** 左滑删除一条草稿（R8）：只删 pending_bills，不动 records / 余额；失败回传文案 */
    fun delete(id: Long, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val error = runCatching { pendingBillRepository.deleteById(id) }.exceptionOrNull()
            // 行都没了，「已移除」标记也要一并清掉，否则会一直挂在内存里
            _excludedIds.update { it - id }
            onResult(error?.let { "删除失败：" + (it.message ?: it::class.java.simpleName) })
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                PendingBillsReviewViewModel(
                    pendingBillRepository = app.container.pendingBillRepository,
                    suspendedBillRepository = app.container.suspendedBillRepository,
                    accountRepository = app.container.accountRepository,
                    categoryRepository = app.container.categoryRepository,
                    recordWriter = app.container.recordWriter,
                    transferManager = app.container.transferManager,
                    preferencesRepository = app.container.preferencesRepository,
                    exclusionRuleRepository = app.container.exclusionRuleRepository,
                    diagnosticsStore = app.container.notificationDiagnosticsStore
                )
            }
        }
    }
}

/** 单条暂存的结果（2026-12-06 C2）：重复必须可与「已暂存」区分，不能都当成功 */
private sealed interface SuspendOutcome {
    data object Inserted : SuspendOutcome
    data object Duplicate : SuspendOutcome
    data class Failed(val message: String) : SuspendOutcome
}

/** 确认添加的结果（R5，2026-12-03）：入账几条、暂存几条、重复跳过几条、整体错误（null = 没有整体失败） */
data class ConfirmResult(
    val error: String?,
    val bookedCount: Int,
    val suspendedCount: Int,

    /** 与已有暂存账单内容重复、未重复入账的条数（2026-12-06 C2） */
    val duplicateCount: Int = 0
)
