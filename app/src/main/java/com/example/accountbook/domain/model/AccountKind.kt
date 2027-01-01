package com.example.accountbook.domain.model

/**
 * 账户性质：
 * - ASSET（资产）：余额计入总余额，支出扣减 / 收入增加，可记账
 * - CREDIT（信用/应还待扣）：不计入总余额，仅支持支出账单，按月展示应还
 * - SAVINGS（储蓄）：余额计入总余额、手动维护、不进入账单计算（暂不可记账）
 */
enum class AccountKind(val displayName: String) {
    ASSET("资产"),
    CREDIT("信用"),
    SAVINGS("储蓄")
}
