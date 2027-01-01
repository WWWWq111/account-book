package com.example.accountbook.domain.model

/**
 * 账户领域模型（两级：父级账户 + 子账户）。
 *
 * @param parentId null = 父级账户；非 null = 该父级下的子账户
 * @param balance 余额（分）；null = 未激活（总览/记账选择不显示，管理页灰显）
 *   - 资产 / 储蓄：账户余额（支出扣减、收入增加）
 *   - 信用：**剩余待还**（2026-09-24 批次 17 起为唯一信用口径：记支出累加、还款扣减、可手动维护）
 * @param kind 账户性质：ASSET 资产（计入总余额）/ CREDIT 信用（待还，不计入总余额）/ SAVINGS 储蓄
 * @param creditLimit 信用额度（分，仅 CREDIT 使用，2026-09-13 B3；null = 未设置）。
 *   **只是展示基准，不参与任何账目计算**：可用额度 = 额度 − 当前待还（负数按 0 显示并标「已超额」），
 *   不影响余额 / 待还 / 统计的任何分子分母，也不做超额拦截。
 */
data class Account(
    val id: Long = 0L,
    val name: String,
    val parentId: Long? = null,
    val icon: String,
    val colorHex: String,
    val sortOrder: Int = 0,
    val balance: Long? = null,
    val kind: AccountKind = AccountKind.ASSET,
    val creditLimit: Long? = null
) {
    val isActivated: Boolean get() = balance != null
    val isCredit: Boolean get() = kind == AccountKind.CREDIT
    val isSavings: Boolean get() = kind == AccountKind.SAVINGS

    /** 余额随记账联动的账户（资产与储蓄）：支出扣减、收入增加；v5.1.0 起储蓄同样双向联动 */
    val isBalanceLinked: Boolean get() = kind == AccountKind.ASSET || kind == AccountKind.SAVINGS

    /** 可用额度（分）：额度 − 当前待还，**下限 0**；额度未设置时返回 null（界面据此不显示额度行） */
    val availableCredit: Long?
        get() = creditLimit?.let { limit -> (limit - (balance ?: 0L)).coerceAtLeast(0L) }

    /** 超额金额（分）：待还超过额度时为正，否则 0；额度未设置时为 0 */
    val overLimitAmount: Long
        get() = creditLimit?.let { limit -> ((balance ?: 0L) - limit).coerceAtLeast(0L) } ?: 0L
}
