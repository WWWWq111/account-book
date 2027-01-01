package com.example.accountbook.ui.account

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.domain.usecase.AccountOrdering
import com.example.accountbook.util.ChangeSummary

/** 账户页纯规则（2026-11-27 P2-2 从 AccountViewModel.companion 拆出）：排序、性质切换守卫、变更文案、分组。 */
internal object AccountRules {
    /**
     * 纯函数：按目标顺序计算需要落库的 sortOrder 变更。
     * - 归一化为 (i + 1) * 10，便于后续插入；
     * - 仅返回 sortOrder 真正变化的行（顺序未变则返回空列表，避免无意义写库）；
     * - 忽略 id 不存在或层级不匹配（parentId 不等）的项。
     *
     * @param parentId 目标层级：null 表示父账户（parentId == null），否则为子账户所属父级 id
     */
    fun orderUpdates(orderedIds: List<Long>, all: List<Account>, parentId: Long?): List<Account> {
        val byId = all.associateBy { it.id }
        return orderedIds.mapIndexedNotNull { index, id ->
            val account = byId[id] ?: return@mapIndexedNotNull null
            if (account.parentId != parentId) return@mapIndexedNotNull null
            val newOrder = (index + 1) * 10
            if (account.sortOrder == newOrder) null else account.copy(sortOrder = newOrder)
        }
    }

    /** 账户性质跨「信用 ↔ 非信用」切换被拒绝时的文案（错误经编辑弹窗的 [DialogErrorText] 就地显示） */
    const val KIND_SWITCH_BLOCKED_MESSAGE = "请先清零余额后再切换账户性质"

    /**
     * 2026-09-11 排查修复：账户性质切换守卫（纯函数，便于单测）。
     *
     * 信用账户的 balance 是「待还」（负债），资产 / 储蓄的 balance 是「余额」（资产），
     * 同一个数字换个性质语义就反转：余额 1000 元的资产改成信用 → 立刻变成欠 1000 元，
     * 且总余额（只累计非信用账户）凭空少 1000，账目与统计口径全部失真。
     *
     * 规则：**跨「信用 ↔ 非信用」**切换时，余额不为 0 或已有账单关联 → 返回错误文案；
     * 同类型内部（资产 ↔ 储蓄，两者余额语义一致）允许自由切换；未激活账户（balance = null）
     * 没有金额语义，只在存在关联账单时拒绝。
     */
    fun checkKindSwitchAllowed(
        account: Account,
        newKind: AccountKind,
        hasLinkedRecords: Boolean
    ): String? {
        if (account.kind == newKind) return null
        if (account.isCredit == (newKind == AccountKind.CREDIT)) return null
        if (hasLinkedRecords) return KIND_SWITCH_BLOCKED_MESSAGE
        if ((account.balance ?: 0L) != 0L) return KIND_SWITCH_BLOCKED_MESSAGE
        return null
    }

    /** 「编辑子账户」的提示文案前缀（与账单页「已更新账单」同构；拼装规则见 [ChangeSummary]） */
    const val SUB_ACCOUNT_MESSAGE_PREFIX = "已更新子账户"

    /**
     * 纯函数：比较「编辑前从库里读到的原始子账户」与「提交后要写入的子账户」，返回发生变化的字段
     * （空列表 = 未做任何修改）。[before] 请传 accountRepository.getById(id) 读到的原始记录，
     * [after] 请传**实际要落库的那个对象**，两者同源才能保证「比较的字段 == 写入的字段」。
     *
     * 只比较 [editSubAccount] 真正会写入的列（见 [SubAccountChangeField]），且不做额外归一化：
     * 报出来的每个字段都是落库值真的不同。
     */
    fun subAccountChanges(before: Account, after: Account): List<SubAccountChangeField> = buildList {
        if (before.name != after.name) add(SubAccountChangeField.NAME)
        if (before.kind != after.kind) add(SubAccountChangeField.KIND)
        if (before.creditLimit != after.creditLimit) add(SubAccountChangeField.CREDIT_LIMIT)
    }

    /**
     * 纯函数：编辑子账户的保存提示文案。
     * 1 项 →「已更新子账户名称」；2 项 →「已更新子账户名称与性质」；3 项 →「已更新子账户名称等 3 项」。
     * 子账户没有时间类字段，因此不涉及 ChangeSummary.timeSuffix。
     *
     * @return null = 没有任何修改 → 调用方据此**不写库、不提示、直接关闭弹窗**
     */
    fun subAccountUpdateMessage(before: Account, after: Account): String? =
        ChangeSummary.message(
            SUB_ACCOUNT_MESSAGE_PREFIX,
            subAccountChanges(before, after).map { it.label }
        )

    /** 「设置余额 / 待还金额」弹窗里可改的字段标签（顺序 = 文案优先级） */
    private fun balanceFieldLabel(account: Account): String = when {
        account.isCredit -> "待还金额"
        account.isSavings -> "储蓄余额"
        else -> "余额"
    }

    /**
     * 纯函数：「设置余额 / 待还金额」弹窗的保存提示文案（2026-09-13 搭车项 1）。
     *
     * 该弹窗只改一个字段：金额（2026-09-24 批次 17 起还款日 / 出账日随信贷周期下线），
     * 文案按账户性质取词（信用 = 待还金额）。
     *
     * **金额按 Long? 直接比较**：null 表示未激活，与非 null 的 0 是**不同状态**
     * （清空输入并确定 = 取消激活，必须算改动），因此不能把两者都归一成 0。
     *
     * @return null = 没有任何修改 → 调用方据此**不写库、不提示、直接关闭弹窗**
     */
    fun balanceUpdateMessage(before: Account, after: Account): String? =
        ChangeSummary.message(
            prefix = "已更新「${before.name}」",
            labels = buildList {
                if (before.balance != after.balance) add(balanceFieldLabel(before))
            }
        )

    /**
     * 纯函数：还款生成的转账记录备注（2026-09-23 批次 15）。
     *
     * 要求（用户真机反馈）：用户能看懂「这笔转账是还款」。措辞固定为「还款：从「A」还「B」」；
     * 账户名缺失时退化为「还款：还「B」」/「还款：从「A」」/「还款」，**绝不返回空串**，
     * 保证备注里始终带还款语义。
     *
     * 只用于**还款新记录**：普通转账 remark 仍为 null（除非用户自己填）。
     */
    fun repaymentRemark(sourceName: String?, creditName: String?): String {
        val source = sourceName?.trim().orEmpty()
        val credit = creditName?.trim().orEmpty()
        return when {
            source.isNotEmpty() && credit.isNotEmpty() -> "还款：从「$source」还「$credit」"
            credit.isNotEmpty() -> "还款：还「$credit」"
            source.isNotEmpty() -> "还款：从「$source」"
            else -> "还款"
        }
    }

    /** 纯函数：父级按 sortOrder 排序，子账户归组并计算已激活余额和 */
    fun groupParents(accounts: List<Account>): List<ParentAccountRow> {
        val parents = accounts
            .filter { it.parentId == null }
            .sortedWith(AccountOrdering.ACCOUNT_ORDER)
        return parents.map { parent ->
            val children = accounts
                .filter { it.parentId == parent.id }
                .sortedWith(AccountOrdering.ACCOUNT_ORDER)
            // 总余额累计已激活的资产 + 储蓄子账户（储蓄手动维护、计入总余额但不可记账）；信用（应还待扣）不计入
            val activatedBalanceChildren = children.filter { it.isActivated && !it.isCredit }
            ParentAccountRow(
                parent = parent,
                children = children,
                totalBalance = if (activatedBalanceChildren.isEmpty()) null
                else activatedBalanceChildren.sumOf { it.balance ?: 0L }
            )
        }
    }
}
