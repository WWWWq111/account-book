package com.example.accountbook.ui.record

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.usecase.AccountOrdering

/**
 * 记账页账户选择器的纯逻辑（2026-09-24 批次 17 R5 从 RecordViewModel 抽成顶层函数）。
 *
 * 2026-10-06 批次 24（D12）：**排序与可用集合已收敛到 [AccountOrdering]**（唯一实现）；
 * 本文件只保留「选项标签 / 隐藏过滤 / 编辑时保留当前选中」这类 UI 侧口径，
 * 避免再出现第 7 份排序逻辑。
 */

/** 记账页可选账户：已激活子账户（父级·子级），顺序与账户页一致（见 [AccountOrdering]）。 */
internal fun buildAccountOptions(accounts: List<Account>, recordType: RecordType): List<AccountOption> {
    val parentNames = accounts.filter { it.parentId == null }.associate { it.id to it.name }
    return AccountOrdering.selectableAccounts(accounts, recordType).map { child ->
        AccountOption(account = child, label = optionLabel(child.parentId?.let { parentNames[it] }, child))
    }
}

/**
 * 转账转入候选：已激活的资产 / 储蓄 / 信用子账户（转入信用即还款），排除当前转出账户；
 * 顺序与账户页一致（见 [AccountOrdering]）。
 */
internal fun buildTransferTargetOptions(accounts: List<Account>, fromAccountId: Long?): List<AccountOption> {
    val parentNames = accounts.filter { it.parentId == null }.associate { it.id to it.name }
    return AccountOrdering.transferTargets(accounts, fromAccountId).map { child ->
        AccountOption(account = child, label = optionLabel(child.parentId?.let { parentNames[it] }, child))
    }
}

private fun optionLabel(parentName: String?, child: Account): String =
    if (parentName.isNullOrEmpty()) child.name else parentName + "·" + child.name

/**
 * 隐藏过滤（2026-09-24 批次 17 R5 / D8）：[hiddenIds] 中的账户不出现在账户选择列表。
 *
 * [keepId] 是**编辑中的当前选中账户**：即使它已被隐藏也保留在列表里，
 * 否则编辑一笔旧账单时选中的账户会突然从 chip 行消失（用户会以为数据丢了）。
 * 空隐藏集合 = 原样返回，老安装行为不变。
 */
internal fun filterHiddenAccounts(
    options: List<AccountOption>,
    hiddenIds: Set<Long>,
    keepId: Long? = null
): List<AccountOption> =
    if (hiddenIds.isEmpty()) options
    else options.filter { it.account.id !in hiddenIds || it.account.id == keepId }

/**
 * 「保留当前选中账户」的适用口径（2026-09-24 批次 17 R5，模拟器验收发现后补）。
 *
 * 只有**编辑既有账单**时才保留：那种情况下当前账户是账单里真实存在的选择，隐藏后若当场从
 * chip 行消失，用户会以为数据丢了。
 *
 * **新建账单时一律不保留**（返回 null）：那里的「当前账户」只是自动选中的默认值，
 * 用户到「编辑账户」里把它关掉再返回，若还留在列表里就是「我明明隐藏了它却还在」——
 * 正确行为是被过滤掉并把选择权交给第一个可见账户。
 */
internal fun keepSelectedAccountId(isEditing: Boolean, accountId: Long?): Long? =
    if (isEditing) accountId else null
