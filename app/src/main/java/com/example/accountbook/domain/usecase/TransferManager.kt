package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.repository.AccountRepository
import com.example.accountbook.domain.repository.CategoryRepository
import com.example.accountbook.domain.repository.RecordRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.util.DefaultCategories
import java.time.Instant

/**
 * 转账（v5.2.0）：账户之间的资金移动，**不计入收支统计**。
 *
 * - 子账户转账：资产/储蓄 → 资产/储蓄（转出 −amount、转入 +amount，总额守恒）；
 * - 花呗还款：资产/储蓄 → 信用账户（转出 −amount、信用待还 −amount），即转账的特例；
 * - 转账记录是**唯一事实来源**（`repayments` 表自 v5.2.0 起退役），还款历史与信用详情均由它派生；
 * - 所有余额联动 + 记录写入都在**同一事务**内完成（[TransactionRunner]），任一失败整体回滚。
 */
class TransferManager(
    private val accountRepository: AccountRepository,
    private val recordRepository: RecordRepository,
    private val categoryRepository: CategoryRepository,
    private val transactionRunner: TransactionRunner = DirectTransactionRunner
) {

    /**
     * 创建一笔转账。返回错误文案，`null` 表示成功。
     *
     * 校验：金额 > 0、转出≠转入、两端账户存在且已激活、转出为资产/储蓄且余额充足、
     * 转入为信用时不超过其待还（还款语义，沿用既有文案）。
     */
    suspend fun create(
        fromAccountId: Long,
        toAccountId: Long,
        amount: Long,
        recordTime: Instant = Instant.now(),
        remark: String? = null,
        /**
         * 与「记录 + 两端余额」同一事务内执行的收尾动作（2026-12-03 审查 C1）：
         * 暂存账单里的转账转正时，用它删除 suspended_bills 的对应行，避免事务外删除留下重复入账。
         */
        alsoInTransaction: (suspend () -> Unit)? = null
    ): String? {
        if (amount <= 0L) return "金额需大于 0"
        if (fromAccountId == toAccountId) return "转出与转入账户不能相同"

        val from = accountRepository.getById(fromAccountId) ?: return "转出账户不存在"
        val to = accountRepository.getById(toAccountId) ?: return "转入账户不存在"
        if (!from.isActivated) return "转出账户未激活"
        if (!to.isActivated) return "转入账户未激活"
        if (from.kind == AccountKind.CREDIT) return "转出账户需为资产或储蓄"

        // 余额相关的校验与写入**都在事务内重读后判定**（2026-09-11 排查修复）：
        // 旧实现把「读余额 → 校验 → 用快照绝对值写回」拆在事务内外，两次并发提交都能通过校验、
        // 事务串行执行后第二次覆盖第一次 → 出现「两条转账记录、余额只扣一次」的账目不自洽。
        // 放进事务后由 Room 串行化，第二次执行时读到的是第一次提交后的余额。
        return transactionRunner.run {
            val fromNow = accountRepository.getById(fromAccountId) ?: return@run "转出账户不存在"
            val toNow = accountRepository.getById(toAccountId) ?: return@run "转入账户不存在"
            val fromBalance = fromNow.balance ?: return@run "转出账户无余额信息"
            if (amount > fromBalance) return@run "余额不足"
            val toBalance = toNow.balance ?: return@run "转入账户无余额信息"
            if (toNow.kind == AccountKind.CREDIT && amount > toBalance) return@run "还款金额超过待还"

            val categoryId = ensureTransferCategoryId() ?: return@run "转账分类缺失，请重试或重装应用"
            accountRepository.update(fromNow.copy(balance = fromBalance - amount))
            accountRepository.update(
                toNow.copy(balance = if (toNow.kind == AccountKind.CREDIT) toBalance - amount else toBalance + amount)
            )
            recordRepository.insert(
                Record(
                    type = RecordType.TRANSFER,
                    amount = amount,
                    categoryId = categoryId,
                    recordTime = recordTime,
                    remark = remark?.trim()?.ifEmpty { null },
                    accountId = fromAccountId,
                    toAccountId = toAccountId
                )
            )
            alsoInTransaction?.invoke()
            null
        }
    }

    /**
     * 删除一笔转账记录并回滚两端余额（账单页删除与还款历史删除共用同一条路径）。
     *
     * 转入为资产/储蓄时，若其余额已不足以扣回（资金已花掉）则**拒绝删除**，
     * 避免把账户余额扣成负数破坏账实一致。
     */
    suspend fun delete(record: Record): String? {
        if (record.type != RecordType.TRANSFER) return "该记录不是转账"
        val toId = record.toAccountId ?: return "转账记录缺少转入账户"
        val fromId = record.accountId ?: return "转账记录缺少转出账户"

        val from = accountRepository.getById(fromId)
        val to = accountRepository.getById(toId)
        // 未激活（balance=null，例如被「重置为未激活」过）的账户不参与余额回滚：
        // 既不该被一笔旧转账「复活」成有余额的账户，也不该因为把它当成 0 而拒绝删除这笔转账
        if (to != null && to.kind != AccountKind.CREDIT && to.balance != null && to.balance < record.amount) {
            return "转入账户余额不足，无法撤销该笔转账"
        }

        return transactionRunner.run {
            from?.let { account ->
                account.balance?.let { current ->
                    accountRepository.update(account.copy(balance = current + record.amount))
                }
            }
            to?.let { account ->
                account.balance?.let { current ->
                    val delta = if (account.kind == AccountKind.CREDIT) record.amount else -record.amount
                    accountRepository.update(account.copy(balance = (current + delta).coerceAtLeast(0L)))
                }
            }
            recordRepository.delete(record)
            null
        }
    }

    /**
     * 编辑一笔转账（v5.3.0）：同一事务内**先回滚旧转账、再写入新转账**（金额/账户/时间/备注都可改）。
     *
     * 校验口径与新增一致（金额>0、转出≠转入、两端已激活、转出为资产/储蓄），
     * 但按「回滚旧转账之后」的余额判断，因此把转入账户里的钱花掉一部分后仍可把该笔转账改小；
     * 若回滚会让原转入账户余额为负（钱已花出去且改小也补不回来），则拒绝并提示。
     */
    suspend fun update(
        existing: Record,
        fromAccountId: Long,
        toAccountId: Long,
        amount: Long,
        recordTime: Instant = Instant.now(),
        remark: String? = null
    ): String? {
        if (existing.type != RecordType.TRANSFER) return "该记录不是转账"
        val oldFromId = existing.accountId ?: return "转账记录缺少转出账户"
        val oldToId = existing.toAccountId ?: return "转账记录缺少转入账户"
        if (amount <= 0L) return "金额需大于 0"
        if (fromAccountId == toAccountId) return "转出与转入账户不能相同"

        val from = accountRepository.getById(fromAccountId) ?: return "转出账户不存在"
        val to = accountRepository.getById(toAccountId) ?: return "转入账户不存在"
        if (!from.isActivated) return "转出账户未激活"
        if (!to.isActivated) return "转入账户未激活"
        if (from.kind == AccountKind.CREDIT) return "转出账户需为资产或储蓄"

        val categoryId = existing.categoryId.takeIf { it > 0L }
            ?: ensureTransferCategoryId()
            ?: return "转账分类缺失，请重试或重装应用"
        val now = Instant.now()

        // 与 create 同样：回滚基数、校验与写入全部在事务内按最新余额判定（2026-09-11 排查修复）
        return transactionRunner.run {
            val oldFrom = accountRepository.getById(oldFromId)
            val oldTo = accountRepository.getById(oldToId)
            // 某账户在「旧转账回滚后」的余额（与旧转账无关的账户就是当前余额）
            fun revertedBalance(account: Account?): Long = when {
                account == null -> 0L
                account.id == oldFromId -> (account.balance ?: 0L) + existing.amount
                account.id == oldToId -> (account.balance ?: 0L) +
                    if (account.kind == AccountKind.CREDIT) existing.amount else -existing.amount
                else -> account.balance ?: 0L
            }

            val fromBase = when (fromAccountId) {
                oldFromId -> revertedBalance(oldFrom)
                oldToId -> revertedBalance(oldTo)
                else -> accountRepository.getById(fromAccountId)?.balance ?: return@run "转出账户无余额信息"
            }
            val toBase = when (toAccountId) {
                oldFromId -> revertedBalance(oldFrom)
                oldToId -> revertedBalance(oldTo)
                else -> accountRepository.getById(toAccountId)?.balance ?: return@run "转入账户无余额信息"
            }
            if (fromBase < 0L || toBase < 0L) return@run "转入账户余额不足，无法修改该笔转账"
            if (amount > fromBase) return@run "余额不足"
            if (to.kind == AccountKind.CREDIT && amount > toBase) return@run "还款金额超过待还"

            // 回滚旧转账：未激活账户（balance=null，重置过的）不参与，避免被一笔旧转账写成有余额的账户
            oldFrom?.let { account ->
                account.balance?.let { current ->
                    accountRepository.update(account.copy(balance = current + existing.amount))
                }
            }
            oldTo?.let { account ->
                account.balance?.let { current ->
                    val delta = if (account.kind == AccountKind.CREDIT) existing.amount else -existing.amount
                    accountRepository.update(account.copy(balance = (current + delta).coerceAtLeast(0L)))
                }
            }
            accountRepository.update(from.copy(balance = fromBase - amount))
            accountRepository.update(
                to.copy(balance = toBase + if (to.kind == AccountKind.CREDIT) -amount else amount)
            )
            recordRepository.update(
                existing.copy(
                    type = RecordType.TRANSFER,
                    amount = amount,
                    categoryId = categoryId,
                    recordTime = recordTime,
                    remark = remark?.trim()?.ifEmpty { null },
                    accountId = fromAccountId,
                    toAccountId = toAccountId,
                    updatedAt = now
                )
            )
            null
        }
    }

    /** 取内置「转账」分类 id；若缺失则按默认定义补建（幂等），保证转账可用。 */
    private suspend fun ensureTransferCategoryId(): Long? {
        val existing = categoryRepository.getAll().firstOrNull { it.type == CategoryType.TRANSFER }
        if (existing != null) return existing.id
        return categoryRepository.insert(
            Category(
                name = DefaultCategories.TRANSFER_NAME,
                icon = DefaultCategories.transferCategory.icon,
                colorHex = DefaultCategories.transferCategory.colorHex,
                type = CategoryType.TRANSFER,
                sortOrder = DefaultCategories.transferCategory.sortOrder
            )
        )
    }
}
