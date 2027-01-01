package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.domain.model.RecordType

/**
 * 记账对账户余额的增量（**写入、编辑回滚、删除回补三条路径共用同一张表**）。
 *
 * 为什么必须共用（2026-09-11 修复）：此前 `RecordViewModel.applyBalance/revertBalance` 与
 * `RecordDeleter.restoreBalance` 各写一套判断，两套不一致导致：
 * - **储蓄账户删除账单不回补**（`RecordDeleter` 里 `SAVINGS -> Unit`，而写入侧 `isBalanceLinked` 覆盖资产+储蓄）；
 * - **删除收入反向回补**（`RecordDeleter` 不区分 `record.type`，收入删除后余额再加一次）；
 * - **删除分期账单漏掉分期利息**（写入侧额外把 `feeAmount` 累加进待还，删除侧只减本金）。
 *
 * 口径：
 * - 资产 / 储蓄：支出 −amount、收入 +amount（双向联动）；
 * - 信用：支出 +amount（待还累加）、收入不联动（收入不可选信用账户，防御性忽略）；
 * - 未激活（`balance == null`）的账户不联动（调用方自行跳过）。
 */
object BalanceDelta {

    /** 该记录对账户余额的增量；`0L` 表示不联动 */
    fun of(account: Account, type: RecordType, amount: Long): Long = when {
        account.isBalanceLinked && type == RecordType.EXPENSE -> -amount
        account.isBalanceLinked && type == RecordType.INCOME -> amount
        account.isCredit && type == RecordType.EXPENSE -> amount
        else -> 0L
    }

    /** 反向增量（删除记录、编辑时回滚旧记录）：正值变负、负值变正 */
    fun inverseOf(account: Account, type: RecordType, amount: Long): Long = -of(account, type, amount)

    /**
     * 应用增量后的新余额。
     *
     * 信用账户（待还）**下限 0**：待还为负没有业务含义（用户重置后又手工设置了更小的待还时，
     * 删除/回滚旧消费会把它扣成负数，界面会显示「待还 -¥2」这类自相矛盾的数字）。
     */
    fun applied(balance: Long, delta: Long, account: Account): Long {
        val next = balance + delta
        return if (account.kind == AccountKind.CREDIT) next.coerceAtLeast(0L) else next
    }

    /**
     * 回滚（删除/编辑旧记录）后是否会让账户余额为负——资产 / 储蓄的收入回滚最常见
     * （收入的钱已经花掉，再撤销这笔收入会把余额扣穿）。信用按 [applied] 收敛到 0，不受此限。
     */
    fun wouldGoNegative(account: Account, balance: Long, type: RecordType, amount: Long): Boolean =
        account.kind != AccountKind.CREDIT && balance + inverseOf(account, type, amount) < 0L
}
