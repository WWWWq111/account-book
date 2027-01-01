package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.RecordType

/**
 * 账户排序与选择的**唯一实现**（2026-10-06 批次 24 / D12，顺带收敛交接文档 D1 的一部分）。
 *
 * 收敛原因：记账页账户选择器、编辑账户页、账户页、通知栏默认账户此前各自写一份
 * 「父级 sortOrder → 子级 sortOrder, id」的比较器，新增第 7 处只会继续漂移。
 * 现在排序键与「可用账户 / 默认账户」都只在这里定义，由单测钉顺序一致性。
 */
object AccountOrdering {

    /** 账户全局排序键：父级 sortOrder → 子级 sortOrder, id */
    val ACCOUNT_ORDER: Comparator<Account> = compareBy({ it.sortOrder }, { it.id })

    /**
     * 记账页可选的**子账户**，顺序与账户页一致：已激活，按记录类型过滤（收入不接受信用账户——
     * 收入打到信用账户会产生「负待还」，无定义），父级 sortOrder → 子级 sortOrder, id。
     */
    fun selectableAccounts(accounts: List<Account>, recordType: RecordType): List<Account> {
        val parents = accounts.filter { it.parentId == null }.sortedWith(ACCOUNT_ORDER)
        return parents.flatMap { parent ->
            accounts
                .filter { it.parentId == parent.id && it.isActivated }
                .filter { recordType == RecordType.EXPENSE || !it.isCredit }
                .sortedWith(ACCOUNT_ORDER)
        }
    }

    /** 转账转入候选：已激活的资产 / 储蓄 / 信用子账户（转入信用即还款），排除当前转出账户 */
    fun transferTargets(accounts: List<Account>, fromAccountId: Long?): List<Account> {
        val parents = accounts.filter { it.parentId == null }.sortedWith(ACCOUNT_ORDER)
        return parents.flatMap { parent ->
            accounts
                .filter { it.parentId == parent.id && it.isActivated && it.id != fromAccountId }
                .sortedWith(ACCOUNT_ORDER)
        }
    }

    /**
     * 待确认账单的**默认账户**（2026-10-06 批次 24 / R4）：记账页选择器同一套顺序里的第一个可用项，
     * 排除 [hiddenAccountIds]（记账页的隐藏集合）。
     *
     * 取不到时返回 null——调用方**必须仍写入草稿**，并在确认弹窗内标红「请选择账户」（不许静默丢弃）。
     */
    fun defaultAccount(
        accounts: List<Account>,
        recordType: RecordType,
        hiddenAccountIds: Set<Long>
    ): Account? = selectableAccounts(accounts, recordType).firstOrNull { it.id !in hiddenAccountIds }
}
