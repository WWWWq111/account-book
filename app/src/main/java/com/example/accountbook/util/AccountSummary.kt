package com.example.accountbook.util

import com.example.accountbook.domain.model.Account

/**
 * 账户总余额：全部父级下 已激活 资产+储蓄 子账户余额之和（信用「应还待扣」不计入）。
 * 无任何已激活子账户时为 0。首页「账户总余额」与账户页父级总余额口径一致。
 */
fun sumAccountTotalBalances(accounts: List<Account>): Long {
    val parents = accounts.filter { it.parentId == null }
    return parents.sumOf { parent ->
        accounts
            .filter { it.parentId == parent.id && it.isActivated && !it.isCredit }
            .sumOf { it.balance ?: 0L }
    }
}
