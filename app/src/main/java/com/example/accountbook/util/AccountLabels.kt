package com.example.accountbook.util

import com.example.accountbook.domain.model.Account

/** 账户 id -> 展示标签：子账户「父级·子级」，父级写自身名 */
fun accountLabelById(accounts: List<Account>): Map<Long, String> {
    val parentNameById = accounts.filter { it.parentId == null }.associateBy({ it.id }, { it.name })
    return accounts.associate { account ->
        val label = if (account.parentId != null) {
            parentNameById[account.parentId]?.let { "$it·${account.name}" } ?: account.name
        } else {
            account.name
        }
        account.id to label
    }
}
