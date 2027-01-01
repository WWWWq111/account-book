package com.example.accountbook.domain.model

/**
 * 记账类型：v4.0.0 起仅支出（收入移除）；v5.1.0 起恢复收入（收入可选非信用账户，余额增加）；
 * v5.2.0 起新增 [TRANSFER]（账户间资金移动：子账户转账、花呗还款），**不计入收支统计**。
 */
enum class RecordType(val displayName: String) {
    EXPENSE("支出"),
    INCOME("收入"),
    TRANSFER("转账")
}
