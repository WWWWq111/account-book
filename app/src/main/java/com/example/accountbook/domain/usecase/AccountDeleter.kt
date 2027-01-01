package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.repository.AccountRepository
import com.example.accountbook.domain.repository.RecordRepository
import com.example.accountbook.domain.model.Account

/**
 * 账户删除：账单账户置空（accountId 可空，删光后账单仍成立）。
 * v5.0.0 起无内置账户，所有账户均可删除。
 * 删子账户：detach 账单 → delete 子账户；
 * 删父账户：detach 父自身 + 全部子账户账单（防御）→ 逐个删子账户 → 删父账户（FK RESTRICT 保证顺序）。
 *
 * 2026-09-11 排查修复：整段多步写入包进 [TransactionRunner] 事务（此前无事务），
 * 中途失败会留下「账单已置空但账户还在」或「子账户已删、父账户还在」的半删状态；
 * 失败时返回错误文案而不是把异常抛给 `viewModelScope`（调用方只处理错误字符串，异常会直接崩应用）。
 */
class AccountDeleter(
    private val accountRepository: AccountRepository,
    private val recordRepository: RecordRepository,
    private val transactionRunner: TransactionRunner = DirectTransactionRunner
) {

    /**
     * @return null=成功；非 null=错误文案
     */
    suspend fun delete(account: Account, allAccounts: List<Account>): String? {
        return runCatching {
            transactionRunner.run {
                if (account.parentId == null) {
                    val children = allAccounts.filter { it.parentId == account.id }
                    recordRepository.detachAccount(account.id)
                    children.forEach { recordRepository.detachAccount(it.id) }
                    children.forEach { accountRepository.delete(it) }
                    accountRepository.delete(account)
                } else {
                    recordRepository.detachAccount(account.id)
                    accountRepository.delete(account)
                }
            }
            null
        }.getOrElse { e -> "删除失败：${e.message ?: "未知错误"}" }
    }
}
