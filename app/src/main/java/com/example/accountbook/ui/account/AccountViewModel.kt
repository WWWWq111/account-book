package com.example.accountbook.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.usecase.AccountDeleter
import com.example.accountbook.domain.usecase.AccountOrdering
import com.example.accountbook.domain.usecase.SummaryCalculator
import com.example.accountbook.domain.usecase.TransferManager
import com.example.accountbook.util.ChangeSummary
import com.example.accountbook.util.DefaultAccounts
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AccountViewModel(
    private val accountRepository: AccountRepository,
    private val recordRepository: RecordRepository,
    private val accountDeleter: AccountDeleter,
    private val transferManager: TransferManager,
    /**
     * 「可用额度」显示开关（2026-09-13 需求：与到期提醒一样由用户自己决定开不开）。
     * 注入的是偏好流而非仓库，单测不构造 Android Context 也能驱动；默认恒为 true ——
     * 老行为（额度非空即显示）不受影响。
     */
    private val creditLimitVisible: Flow<Boolean> = flowOf(true),
    /**
     * 记账页账户选择器的隐藏集合（2026-09-24 批次 17 R5）：默认空集 = 全部显示，
     * 既有构造点（含单测）不传也能编译且行为不变。
     */
    private val hiddenAccountIds: Flow<Set<Long>> = flowOf(emptySet()),
    /**
     * 账户选择三态（2026-09-24 批次 20 R3）：还款弹窗「还款来源」的账户 chip 按它渲染。
     * 默认 = 图标+文字，既有构造点（含单测）不传也能编译且行为不变。
     */
    private val iconDisplayMode: Flow<IconDisplayMode> = flowOf(IconDisplayMode.DEFAULT),
    /**
     * 落库隐藏集合；默认空实现（单测不传即不落库）。生产接 DataStore 的
     * UserPreferencesRepository.setHiddenAccountIds——不改数据库、不动备份。
     */
    private val persistHiddenAccountIds: suspend (Set<Long>) -> Unit = {},
    /** 派生状态重算所用调度器：默认后台线程，测试注入 TestDispatcher 保证确定性 */
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val _state = MutableStateFlow(AccountUiState())

    /**
     * 提交中（单飞）：还款 / 重置子账户等写操作期间忽略重复提交。
     * 2026-09-11 排查修复：此前弹窗按钮提交期间不禁用、ViewModel 也无标记，
     * 连点两次会跑两条协程 → 两条转账 / 还款记录（或两次余额增量），账目立刻不自洽。
     *
     * 界面侧已用本标记禁用确认按钮（`AccountScreen` 的还款 / 重置弹窗），因此
     * [guarded] 里「已有提交在跑」的分支只是**兜底**（正常路径点不到）：它是纯粹的空操作、
     * 不改任何数据，用户在飞的那次提交完成时同样会拿到提示，所以这里不额外回一条提示
     * （不属于 AGENTS 禁止的「静默失败」——既没有失败，也没有数据变更被丢掉）。
     */
    private val _submitting = MutableStateFlow(false)
    val submitting: StateFlow<Boolean> = _submitting.asStateFlow()

    private inline fun guarded(crossinline block: suspend () -> Unit) {
        if (!_submitting.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                block()
            } finally {
                _submitting.value = false
            }
        }
    }
    val state: StateFlow<AccountUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                accountRepository.observeAll(),
                creditLimitVisible,
                hiddenAccountIds,
                iconDisplayMode
            ) { accounts, limitVisible, hidden, iconMode ->
                AccountUiState(
                    rows = AccountRules.groupParents(accounts),
                    creditLimitVisible = limitVisible,
                    hiddenAccountIds = hidden,
                    iconDisplayMode = iconMode
                )
            }.flowOn(computeDispatcher).collect { _state.value = it }
        }
    }

    /**
     * 信用账户还款（v5.2.0：还款=转账，资产 / 储蓄 → 信用），走 [TransferManager]，
     * 两端余额与转账记录在同一事务内写入，账单页与统计口径随之更新。
     * 校验（金额、来源、余额、是否超过待还）由 [TransferManager] 统一处理。
     */
    fun repay(
        creditAccountId: Long,
        sourceAccountId: Long,
        amount: Long,
        onResult: (String?) -> Unit
    ) = guarded {
        // 2026-09-11 排查修复：写库异常也要落回弹窗内提示，不让协程崩（异常兜底，签名语义不变）
        onResult(
            runCatching {
                // 2026-09-23 批次 15 需求：还款生成的转账记录要写明还款信息，账单页能一眼看懂。
                // 只在这条**新记录**上写 remark（remark 本就是既有字段，不改备份格式）；
                // 用户已填的备注也不会被覆盖。
                val source = accountRepository.getById(sourceAccountId)
                val credit = accountRepository.getById(creditAccountId)
                transferManager.create(
                    fromAccountId = sourceAccountId,
                    toAccountId = creditAccountId,
                    amount = amount,
                    remark = AccountRules.repaymentRemark(source?.name, credit?.name)
                )
            }.getOrElse { "还款失败：${it.message ?: it::class.java.simpleName}" }
        )
    }

    /** 删除还款记录（= 删除该笔转账）：回滚两端余额并删除记录，同一事务内完成。 */
    fun deleteTransfer(record: Record, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            onResult(
                runCatching { transferManager.delete(record) }
                    .getOrElse { "删除失败：${it.message ?: it::class.java.simpleName}" }
            )
        }
    }

    /** 自定义父账户（无子账户）；同名跳过，错误文案经 onResult 回传（弹窗内提示，见 DialogErrorText） */
    fun addCustomParent(name: String, onResult: (String?) -> Unit = {}) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            onResult("名称不能为空")
            return
        }
        viewModelScope.launch {
            val existing = accountRepository.getAll()
            if (existing.any { it.parentId == null && it.name == trimmed }) {
                onResult("已存在同名父账户")
                return@launch
            }
            val color = DefaultAccounts.presetColors[existing.size % DefaultAccounts.presetColors.size]
            val error = runCatching {
                accountRepository.insert(
                    Account(name = trimmed, icon = "custom", colorHex = color, sortOrder = 100)
                )
            }.exceptionOrNull()?.let { "保存失败：${it.message ?: "未知错误"}" }
            onResult(error)
        }
    }

    /**
     * 父级下添加子账户（同父级同名跳过）；kind 资产 / 信用 / 储蓄，
     * initialBalance 仅信用使用（初始待还，null=未激活）。错误文案经 onResult 回传。
     *
     * 2026-09-24 批次 17：不再接受出账日 / 还款日 / 信用类型 / 默认期数（信贷周期与分期已整体下线）。
     */
    fun addSubAccount(
        parentId: Long,
        name: String,
        kind: AccountKind = AccountKind.ASSET,
        initialBalance: Long? = null,
        /** 信用额度（分，仅信用账户；null = 不设置，界面不显示额度行） */
        creditLimit: Long? = null,
        onResult: (String?) -> Unit = {}
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            onResult("名称不能为空")
            return
        }
        viewModelScope.launch {
            val parent = accountRepository.getById(parentId)
            if (parent == null) {
                onResult("父级账户不存在")
                return@launch
            }
            val existing = accountRepository.getAll()
            if (existing.any { it.parentId == parentId && it.name == trimmed }) {
                onResult("该父级下已存在同名子账户")
                return@launch
            }
            accountRepository.insert(
                Account(
                    name = trimmed,
                    parentId = parentId,
                    icon = parent.icon,
                    colorHex = parent.colorHex,
                    sortOrder = 100,
                    kind = kind,
                    balance = initialBalance,
                    // 额度只属于信用账户：非信用一律不落库（避免脏数据进备份与提示文案）
                    creditLimit = creditLimit?.takeIf { kind == AccountKind.CREDIT }
                )
            )
            onResult(null)
        }
    }

    /**
     * 父级账户改名（所有父级均可改，无内置限制）。
     *
     * 2026-09-12 需求 B2-3（见 docs/20260912-需求提出-3.md）：沿用已落地的「一个回调 + 两个可空参数」范式
     * （与 [editSubAccount] 同一套，口径见 util/ChangeSummary.kt）：
     * - error != null → **失败**：弹窗内 DialogErrorText 就地展示，弹窗保持打开；
     * - error == null && message != null → **成功且有改动**：界面弹居中提示「已重命名账户」后关闭；
     * - error == null && message == null → **未做改动**（trim 后与现值相同）：不写库、**不提示**、直接关闭。
     *
     * 此前未改动的分支虽然已经 return@launch 不写库，但调用方按 error == null 统一弹「已重命名账户」，
     * 形成**假成功提示**（用户打开弹窗什么都没改也被告知改名成功）。
     */
    fun renameParent(accountId: Long, newName: String, onResult: (error: String?, message: String?) -> Unit) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            onResult("名称不能为空", null)
            return
        }
        viewModelScope.launch {
            val account = accountRepository.getById(accountId) ?: run {
                onResult("账户不存在", null)
                return@launch
            }
            if (account.parentId != null) {
                onResult("仅父级账户可改名", null)
                return@launch
            }
            if (trimmed == account.name) {
                // 未改动：不写库、不提示（message 为 null），直接关闭弹窗
                onResult(null, null)
                return@launch
            }
            val error = runCatching { accountRepository.update(account.copy(name = trimmed)) }
                .exceptionOrNull()?.let { "重命名失败：${it.message ?: "未知错误"}" }
            if (error != null) {
                onResult(error, null)
                return@launch
            }
            onResult(null, "已重命名账户")
        }
    }

    /**
     * 编辑子账户（名称 / 性质 / 信用额度）。
     *
     * 2026-09-11 需求 D7（见 docs/archive/20260911-需求分析.md 第七节）：提示文案按**实际改动的字段**生成，
     * 完全没有改动时**不写库、不提示、直接关闭弹窗**（与账单保存 RecordViewModel.save 同一口径）。
     *
     * [onResult] 沿用既有的「弹窗内操作结果一律回传」通道，同时承担失败与成功文案，三种终态互斥且穷尽：
     * - error != null → **失败**：弹窗内 DialogErrorText 就地展示，弹窗保持打开（既有约定不变）；
     * - error == null && message != null → **成功且有改动**：应用级居中提示展示后关闭弹窗；
     * - error == null && message == null → **成功且无改动**：不写库、不提示、直接关闭。
     *
     * 之所以用「一个回调 + 两个可空参数」而不是再加一条 onSaved：既有约定是弹窗内发起的操作一律走
     * onResult（AGENTS 第三节），多一条终态回调会出现「两个回调谁先到、谁决定关闭弹窗」的歧义；
     * 一个回调里用 error / message 两个可空参数即可表达清楚，且实现保证两者不会同时非空
     * （失败时 message 恒为 null），调用方不需要额外状态。
     *
     * 2026-09-12（需求 B2，见 docs/20260912-需求提出-3.md）：① accountRepository.update 补
     * runCatching 兜底，写库失败回「更新失败：…」并保持弹窗打开；② 改成非信用性质时把
     * creditLimit 归位（见方法内注释）。
     */
    fun editSubAccount(
        accountId: Long,
        name: String,
        kind: AccountKind = AccountKind.ASSET,
        /** 信用额度（分，仅信用账户；null = 清空额度，界面不再显示额度行） */
        creditLimit: Long? = null,
        onResult: (error: String?, message: String?) -> Unit = { _, _ -> }
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            onResult("名称不能为空", null)
            return
        }
        viewModelScope.launch {
            val account = accountRepository.getById(accountId) ?: run {
                onResult("子账户不存在", null)
                return@launch
            }
            if (account.parentId == null) {
                onResult("仅子账户可编辑", null)
                return@launch
            }
            val existing = accountRepository.getAll()
            if (existing.any { it.parentId == account.parentId && it.name == trimmed && it.id != accountId }) {
                onResult("该父级下已存在同名子账户", null)
                return@launch
            }
            // 2026-09-11 排查修复：账户性质**跨「信用 ↔ 非信用」**切换的守卫。
            // balance 在信用账户里表示「待还（负债）」、在资产 / 储蓄里表示「余额（资产）」，同一个数字
            // 换个性质语义就反转（资产 1000 元 ⇒ 待还 1000 元，总余额还会凭空少 1000）。因此：
            // 余额不为 0 或已有账单关联时拒绝切换；同类型的资产 ↔ 储蓄互改不受影响。
            // 只在真的跨信用边界时才查账单表，普通改名 / 同类型互改不付这次查询成本。
            val crossesCreditBoundary = account.isCredit != (kind == AccountKind.CREDIT)
            val hasLinkedRecords = crossesCreditBoundary && recordRepository.getAll()
                .any { it.accountId == accountId || it.toAccountId == accountId }
            val error = AccountRules.checkKindSwitchAllowed(
                account = account,
                newKind = kind,
                hasLinkedRecords = hasLinkedRecords
            )
            if (error != null) {
                onResult(error, null)
                return@launch
            }
            // 提交后的目标记录：**比较与落库用的是同一个对象**，因此「参与比较的字段 == 实际写入的字段」，
            // 不会出现「确实改了却判成未修改 → 静默关闭」（这是本套逻辑最容易出的问题，与
            // RecordChangeSummary 的注释同一条教训）
            //
            // 2026-09-12 需求 B2-2（见 docs/20260912-需求提出-3.md）：**性质归位**——改成非信用
            // （资产 / 储蓄）时把 creditLimit 置空。否则会留下「资产账户带信用额度」的脏数据，
            // 而这个字段还会进入提示文案与备份导出。信用账户不受影响。
            val updated = account.copy(
                name = trimmed,
                kind = kind,
                // 改成非信用时额度一并清空（与 creditLimit 的归位同一口径）
                creditLimit = if (kind == AccountKind.CREDIT) creditLimit else null
            )
            val message = AccountRules.subAccountUpdateMessage(account, updated)
            if (message == null) {
                // 未做任何修改：不写库（不调 accountRepository.update）、不提示，直接关闭弹窗
                onResult(null, null)
                return@launch
            }
            // 2026-09-12 需求 B2-1（见 docs/20260912-需求提出-3.md）：写库补异常兜底。
            // 此前这里没有 runCatching（同文件其它写方法都有），写库异常会让协程崩，
            // 用户看到的是「点了保存没反应」——弹窗既不关也不提示。
            val updateError = runCatching { accountRepository.update(updated) }
                .exceptionOrNull()?.let { "更新失败：${it.message ?: "未知错误"}" }
            if (updateError != null) {
                // 失败：错误回传弹窗内就地显示（DialogErrorText），弹窗保持打开
                onResult(updateError, null)
                return@launch
            }
            onResult(null, message)
        }
    }

    /**
     * 设置子账户余额 / 剩余待还（信用）；null = 隐藏（未激活）。只允许编辑子账户。
     * 失败文案经 [onResult] 回传，由弹窗就地提示（弹窗外提示会被对话框挡住）。
     *
     * 2026-09-24 批次 17：不再接受 / 写入还款日与出账日（信贷周期已下线）。
     */
    fun setBalance(
        accountId: Long,
        balance: Long?,
        onResult: (error: String?, message: String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val account = accountRepository.getById(accountId)
            if (account == null) {
                onResult("子账户不存在", null)
                return@launch
            }
            if (account.parentId == null) {
                onResult("仅子账户可设置余额", null)
                return@launch
            }
            // 比较与落库用同一个对象：参与比较的字段 == 实际写入的字段
            val updated = account.copy(balance = balance)
            val message = AccountRules.balanceUpdateMessage(account, updated)
            if (message == null) {
                // 未做任何修改：不写库、不提示，直接关闭弹窗（与账单保存 / 编辑子账户同一口径）
                onResult(null, null)
                return@launch
            }
            val error = runCatching { accountRepository.update(updated) }
                .exceptionOrNull()?.let { "保存失败：${it.message ?: "未知错误"}" }
            onResult(error, if (error == null) message else null)
        }
    }

    /**
     * 重置前准备（2026-09-12 需求 B1-a，见 docs/20260912-需求提出-3.md）：
     * 重置只清 balance，账户名下的账单**全部保留**仍指向该账户 id，
     * 因此重置前必须让用户看到「有哪些账目会受影响」，否则会出现「昨天还算待还的金额凭空消失」。
     *
     * 沿用既有 prepareDelete 那种「先查再回调」的写法（ui/category/CategoryViewModel.kt）。
     *
     * @param onReady (该账户名下账单数（含转出转账）、当前待还 balance ?: 0)
     */
    fun prepareReset(
        accountId: Long,
        onReady: (recordCount: Int, outstanding: Long) -> Unit
    ) {
        viewModelScope.launch {
            val account = accountRepository.getById(accountId)
            val records = recordRepository.getAll()
            onReady(
                records.count { it.accountId == accountId || it.toAccountId == accountId },
                account?.balance ?: 0L
            )
        }
    }

    /** 将子账户重置为未激活（balance=null）；内置与自定义子账户通用。失败文案经 [onResult] 回传 */
    fun resetSubAccount(accountId: Long, onResult: (String?) -> Unit = {}) = guarded reset@{
            val account = accountRepository.getById(accountId)
            if (account == null) {
                onResult("子账户不存在")
                return@reset
            }
            if (account.parentId == null) {
                onResult("仅子账户可重置")
                return@reset
            }
            val error = runCatching {
                accountRepository.update(account.copy(balance = null))
            }.exceptionOrNull()?.let { "重置失败：${it.message ?: "未知错误"}" }
            onResult(error)
    }

    /** 串行化「记账页隐藏集合」的读改写：快速连续切换两个账户时，后一次必须看到前一次的落库结果 */
    private val hiddenAccountsMutex = Mutex()

    /**
     * 设置某个账户在**记账页账户选择器**里的显示 / 隐藏（2026-09-24 批次 17 R5）。
     *
     * 只改 DataStore 偏好（[persistHiddenAccountIds]），**不碰数据库、不动备份**；
     * 账户页 / 统计页照旧展示全部账户。失败文案经 [onResult] 回传——
     * 本页是页面（非弹窗），失败由页面走应用级居中提示，但绝不静默。
     *
     * **并发口径（2026-09-24 复核）**：这是「读集合 → 集合 ± id → 落库」的 read-modify-write。
     * 原实现先在调用线程读 [_state] 快照、再在协程里落库：两次快速切换会各自读到同一份旧快照，
     * 后一次把前一次**覆盖掉**（丢一次显隐）。现在与 [reorderChildren] 同款用 [hiddenAccountsMutex]
     * 串行化，并在锁内重读**权威值**（偏好流），而不是界面快照。
     */
    fun setAccountHidden(accountId: Long, hidden: Boolean, onResult: (String?) -> Unit = {}) {
        viewModelScope.launch {
            hiddenAccountsMutex.withLock {
                // 锁内重读偏好流的最新值：DataStore 还没回流到 _state 时，界面快照是旧的
                val current = runCatching { hiddenAccountIds.first() }
                    .getOrElse { _state.value.hiddenAccountIds }
                val updated = if (hidden) current + accountId else current - accountId
                if (updated == current) {
                    onResult(null)
                    return@withLock
                }
                val error = runCatching { persistHiddenAccountIds(updated) }
                    .exceptionOrNull()?.let { "保存失败：${it.message ?: "未知错误"}" }
                onResult(error)
            }
        }
    }

    /**
     * 更换账户 / 子账户的**图标与颜色**（持久化保存，版本更新不重置）。
     *
     * 2026-09-24 批次 18 R3 / D8：图标与颜色一次写入同一条账户记录；颜色只作用于本账户自己的
     * [Account.colorHex]（子账户改色不影响父账户卡，也不改统计页账户占比色点的取色来源——
     * 统计页读的是父账户 colorHex）。**不动 DB、不动备份**。
     */
    fun updateIconAndColor(
        accountId: Long,
        icon: String,
        colorHex: String,
        /**
         * 弹窗内操作的结果通道（与 [addCustomParent] / [editSubAccount] 同一约定）：
         * null = 成功，非 null = 失败文案，由 [com.example.accountbook.ui.components.IconPickerDialog]
         * 就地提示。默认空实现，保证既有调用点（含单测）不改也能编译。
         */
        onResult: (String?) -> Unit = {}
    ) {
        viewModelScope.launch {
            val account = accountRepository.getById(accountId)
            if (account == null) {
                // 弹窗打开后账户被删除：必须告知，不能静默什么都不做（原实现会照样提示「已保存」）
                onResult("账户不存在，图标与颜色未保存")
                return@launch
            }
            val error = runCatching {
                accountRepository.update(account.copy(icon = icon, colorHex = colorHex))
            }.exceptionOrNull()?.let { "保存失败：" + (it.message ?: "未知错误") }
            onResult(error)
        }
    }

    /** 串行化拖拽排序，避免快速连续移动时读写交错导致丢失更新 */
    private val reorderMutex = Mutex()

    /** 按最终顺序持久化子账户排序（拖拽松手后调用，orderedIds 为该父级下子账户的新顺序 id 列表） */
    fun reorderChildren(parentId: Long, orderedIds: List<Long>) {
        if (orderedIds.size <= 1) return
        applyOrder(orderedIds, parentId)
    }

    /** 按最终顺序持久化父账户排序（拖拽松手后调用，orderedIds 为父账户的新顺序 id 列表） */
    fun reorderParents(orderedIds: List<Long>) {
        if (orderedIds.size <= 1) return
        applyOrder(orderedIds, parentId = null)
    }

    /**
     * 排序落库：一次 getAll 计算需要变更的行，再用单次批量更新写入。
     * 原实现逐行 getById + update，N 行会产生 N 次写库与 N 次表失效重查（拖拽松手瞬间掉帧的主因之一）。
     */
    private fun applyOrder(orderedIds: List<Long>, parentId: Long?) {
        viewModelScope.launch {
            reorderMutex.withLock {
                val all = accountRepository.getAll()
                accountRepository.updateAll(AccountRules.orderUpdates(orderedIds, all, parentId))
            }
        }
    }

    /** 删除账户（父级含子账户级联），错误文案经 onResult 回传 */
    fun deleteAccount(account: Account, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val all = accountRepository.getAll()
            val error = accountDeleter.delete(account, all)
            onResult(error)
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                AccountViewModel(
                    accountRepository = app.container.accountRepository,
                    recordRepository = app.container.recordRepository,
                    accountDeleter = app.container.accountDeleter,
                    transferManager = app.container.transferManager,
                    creditLimitVisible = app.container.preferencesRepository.preferences
                        .map { it.creditLimitEnabled },
                    // R5：记账页账户选择器的隐藏集合与落库入口都收口在这一个仓库
                    hiddenAccountIds = app.container.preferencesRepository.preferences
                        .map { it.hiddenAccountIds },
                    persistHiddenAccountIds = { ids ->
                        app.container.preferencesRepository.setHiddenAccountIds(ids)
                    },
                    // R3：还款弹窗「还款来源」的账户选择三态与设置页同源（DataStore 偏好流）
                    iconDisplayMode = app.container.preferencesRepository.preferences
                        .map { it.iconDisplayMode }
                )
            }
        }
    }
}
