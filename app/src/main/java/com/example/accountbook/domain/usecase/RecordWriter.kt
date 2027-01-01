package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.repository.AccountRepository
import com.example.accountbook.domain.repository.RecordRepository
import com.example.accountbook.domain.repository.TagRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType

/**
 * 账单写入（新增 / 编辑）——**记账页与「待确认账单」确认入账共用同一实现**
 * （2026-10-06 批次 24 / R7）。
 *
 * 从 RecordViewModel 原样上移 [validateBalanceDelta] / [applyBalanceDelta] / [revertBalance] /
 * [applyBalance] / [applyDelta]：余额增量仍只走 [BalanceDelta]（写入 / 编辑回滚 / 删除回补共用一张表），
 * 禁止任何调用方另写一套 when(kind) 判断，也禁止确认路径直接 accountRepository.update(balance = …)。
 *
 * **本批顺带修掉交接文档 D2**：原先「写记录」与「改余额」是两次独立写库、无事务，中途失败会留下
 * 「账单解释不了的余额」；删除路径（[RecordDeleter]）早已包进 [TransactionRunner]，现在写入路径与之一致。
 */
class RecordWriter(
    private val recordRepository: RecordRepository,
    private val accountRepository: AccountRepository,
    private val transactionRunner: TransactionRunner = DirectTransactionRunner,
    /**
     * 标签仓库（2026-10-17 批次 29 / R2 二期）：账单与标签的关联必须与账单写入**同一事务**，
     * 否则会出现「账单进来了、标签没进来」。默认 null ⇒ 既有调用点（含待确认账单入账）行为不变。
     */
    private val tagRepository: TagRepository? = null
) {

    /**
     * 保存一笔普通账单（[existing] = null 为新增）：**校验 + 写记录 + 余额联动**在同一事务内完成。
     *
     * @return 错误文案；null 表示成功。校验失败（余额不足 / 回滚旧记录会扣穿）时不写任何东西，
     *   调用方（记账页 / 确认弹窗）负责把文案就地提示。
     */
    suspend fun save(
        existing: Record?,
        written: Record,
        /**
         * 本次要保存的标签集合（2026-10-17 批次 29 / R2 二期）。
         * **null = 本次不动标签**（待确认账单入账等不关心标签的调用方）；**空列表 = 明确清空**。
         * 用 null 而不是空列表当默认值，是为了避免「调用方没传 ⇒ 静默清掉用户已打的标签」。
         */
        tagIds: List<Long>? = null,
        /**
         * 与「写记录 + 余额联动」**同一事务**内执行的收尾动作（2026-12-03 审查 C1）。
         *
         * 暂存账单转正用它删掉 suspended_bills 那一行：删除若放在事务外，进程在两步之间死掉会留下
         * 「记录已写、余额已扣、暂存行还在」，用户再点一次就重复入账 + 二次扣款。失败即整体回滚。
         */
        alsoInTransaction: (suspend (recordId: Long) -> Unit)? = null
    ): String? {
        validateBalanceDelta(existing, written)?.let { return it }
        return runCatching {
            transactionRunner.run {
                val recordId = if (existing != null) {
                    recordRepository.update(written)
                    applyBalanceDelta(existing, written)
                    written.id
                } else {
                    val newId = recordRepository.insert(written)
                    applyBalanceDelta(null, written)
                    newId
                }
                // 标签关联与账单写入同一事务（见构造参数注释）
                if (tagIds != null) tagRepository?.replaceRecordTags(recordId, tagIds)
                // 调用方的收尾动作（暂存账单转正时删暂存行）也必须在同一事务内（见参数注释）
                alsoInTransaction?.invoke(recordId)
            }
            null
        }.getOrElse { e -> saveFailureMessage(e) }
    }

    /**
     * 保存前校验：**支出**从资产 / 储蓄账户扣减后不得为负（新账户），且**回滚旧记录**后旧账户也不得为负
     * （撤销一笔收入会把余额扣穿），否则返回错误文案并阻止保存。
     * 收入只增加余额，不校验新账户；信用账户（待还）按 [BalanceDelta.applied] 收敛到 0。
     */
    internal suspend fun validateBalanceDelta(oldRecord: Record?, newRecord: Record?): String? {
        if (newRecord == null || newRecord.type != RecordType.EXPENSE) {
            // 新增收入无需校验；编辑 / 删除旧记录时仍要确认回滚不会把旧账户扣穿
            return oldRecord?.let { rollbackError(it) }
        }
        val newId = newRecord.accountId ?: return null
        val account = accountRepository.getById(newId) ?: return null
        if (account.isBalanceLinked && account.balance != null) {
            val restored = if (oldRecord?.accountId == newId && oldRecord.type == RecordType.EXPENSE) {
                account.balance + oldRecord.amount
            } else {
                account.balance
            }
            if (restored - newRecord.amount < 0L) return "余额不足"
        }
        // 换了账户时旧账户要单独校验（回补方向由记录类型决定）
        if (oldRecord != null && oldRecord.accountId != newId) return rollbackError(oldRecord)
        return null
    }

    /** 回滚旧记录是否会让其账户余额为负（资产 / 储蓄的收入回滚最常见） */
    private suspend fun rollbackError(oldRecord: Record): String? {
        val oldId = oldRecord.accountId ?: return null
        val account = accountRepository.getById(oldId) ?: return null
        val balance = account.balance ?: return null
        val type = oldRecord.type
        return if (BalanceDelta.wouldGoNegative(account, balance, type, oldRecord.amount)) {
            "账户余额不足，无法撤销该笔旧记录的" + (if (type == RecordType.INCOME) "收入" else "支出")
        } else {
            null
        }
    }

    /**
     * 账户余额联动（v5.1.0 起收支双向）：增量口径统一走 [BalanceDelta]，与
     * [RecordDeleter]（删除回补）共用同一张表，避免两条路径分叉。
     * - 资产 / 储蓄：支出扣减、收入增加，编辑 / 删除先按旧额反向回补再按新额应用；
     * - 信用：仅支出累加待还（负债），删除 / 编辑反向回减且下限 0；
     * - 收入不可选信用账户（防御性忽略）。
     */
    private suspend fun applyBalanceDelta(oldRecord: Record?, newRecord: Record?) {
        oldRecord?.let { revertBalance(it) }
        newRecord?.let { applyBalance(it) }
    }

    /** 反向回补（删除 / 编辑旧记录时调用） */
    private suspend fun revertBalance(record: Record) {
        applyDelta(record) { account, type, amount -> BalanceDelta.inverseOf(account, type, amount) }
    }

    /** 正向应用（新增 / 编辑新记录时调用） */
    private suspend fun applyBalance(record: Record) {
        applyDelta(record) { account, type, amount -> BalanceDelta.of(account, type, amount) }
    }

    /** 按 deltaOf 计算增量并写回余额（未激活账户、不联动的组合自动跳过） */
    private suspend fun applyDelta(
        record: Record,
        deltaOf: (Account, RecordType, Long) -> Long
    ) {
        val accountId = record.accountId ?: return
        val account = accountRepository.getById(accountId) ?: return
        val current = account.balance ?: return
        val delta = deltaOf(account, record.type, record.amount)
        if (delta == 0L) return
        accountRepository.update(account.copy(balance = BalanceDelta.applied(current, delta, account)))
    }

    companion object {
        /** 写库异常兜底文案（不让协程崩掉，提示出走既有 errorMessage 通道） */
        internal fun saveFailureMessage(error: Throwable): String {
            val detail = error.message ?: error::class.java.simpleName
            return "保存失败：" + detail
        }
    }
}
