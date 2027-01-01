package com.example.accountbook.util

import com.example.accountbook.domain.model.Account

/**
 * 账户金额的取词规则（2026-09-13 收敛为一处）：`Account.balance` 对信用账户是「**待还**」、
 * 对资产 / 储蓄是「**余额**」——同一句文案套两种账户会说反（历史实测：资产账户被写成「合计待还 ¥8,500」）。
 *
 * 任何地方要按账户性质说钱，都必须经过这里；不要在界面里再写一遍 `if (isCredit) … else …`。
 */
fun accountAmountWord(account: Account): String = if (account.isCredit) "待还" else "余额"

/** 单个账户的金额文案（如「待还 ¥600」「余额 ¥4,400」） */
fun accountAmountLabel(account: Account, amount: Long): String =
    "${accountAmountWord(account)} ¥${Formatters.formatAmount(amount)}"

/** 多个账户合计的金额文案（如「合计待还 ¥600」），用于重置弹窗的受影响清单 */
fun totalAccountAmountLabel(account: Account, amount: Long): String =
    "合计${accountAmountWord(account)} ¥${Formatters.formatAmount(amount)}"
