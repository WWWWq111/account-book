package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.repository.AccountRepository
import com.example.accountbook.domain.repository.RecordRepository
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType

/**
 * 账单删除：删除记录并回补账户余额/信用待还。
 * v5.2.0 起转账记录（含花呗还款）交给 [TransferManager]：两端余额回滚 + 删除在同一事务内完成。
 *
 * 余额增量统一走 [BalanceDelta]（写入/编辑/删除共用一张表）：2026-09-11 前这里自己写了一套判断，
 * 导致「储蓄账户不回补」「删除收入反而再加一次」「删除分期账单漏掉利息」三个错账缺陷。
 *
 * 2026-09-11 排查修复：普通账单的「改余额 → 删记录」两步包进 [TransactionRunner] 事务
 * （此前无事务：中途失败会留下「余额已回补、账单还在」的错账）；失败时返回错误文案而不是抛异常，
 * 因为调用方只处理错误字符串，异常会直接崩掉 `viewModelScope`。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：分期计划随 `installments` 表一并下线，
 * 历史分期账单（`records.installmentId != null`）自此**按普通信用支出处理**——删除时只按本金
 * 回补待还，不再回补分期利息（利息数据已随表删除，无从知晓）。差异已写进删除确认弹窗文案。
 * `transactionRunner` 带默认值 `DirectTransactionRunner`，调用方可继续不传（DI 注入见 `AppContainer`）。
 */
class RecordDeleter(
    private val recordRepository: RecordRepository,
    private val accountRepository: AccountRepository,
    private val transferManager: TransferManager? = null,
    private val transactionRunner: TransactionRunner = DirectTransactionRunner
) {

    /** 删除账单；返回错误文案（`null` 表示成功）。普通账单仅当回滚会让资产/储蓄为负时被拒。 */
    suspend fun delete(record: Record): String? {
        if (record.type == RecordType.TRANSFER) {
            // 转账的唯一事实来源就是这条记录，删除需两端一起回滚；未注入管理器时退化为仅删记录
            val manager = transferManager
            return if (manager != null) {
                manager.delete(record)
            } else {
                recordRepository.delete(record)
                null
            }
        }

        val account = record.accountId?.let { accountRepository.getById(it) }
        val balance = account?.balance
        if (account != null && balance != null) {
            if (BalanceDelta.wouldGoNegative(account, balance, record.type, record.amount)) {
                return "账户余额不足，无法撤销这笔${if (record.type == RecordType.INCOME) "收入" else "支出"}"
            }
        }

        return runCatching {
            // 改余额 + 删记录必须整体成功或整体回滚（2026-09-11 排查修复）
            transactionRunner.run {
                if (account != null && balance != null) {
                    val delta = BalanceDelta.inverseOf(account, record.type, record.amount)
                    if (delta != 0L) {
                        accountRepository.update(
                            account.copy(balance = BalanceDelta.applied(balance, delta, account))
                        )
                    }
                }
                recordRepository.delete(record)
            }
            null
        }.getOrElse { e -> "删除失败：${e.message ?: "未知错误"}" }
    }
}
