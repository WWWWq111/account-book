package com.example.accountbook.domain.model

import java.time.Instant

/**
 * 记账记录领域模型。
 *
 * @param amount 金额，单位为分（1 元 = 100 分），避免浮点误差
 * @param accountId 转出账户（支出/收入为记账账户；转账为转出账户）
 * @param toAccountId 转入账户，仅 `type = TRANSFER` 时非空（子账户转账、花呗还款）
 */
data class Record(
    val id: Long = 0L,
    val type: RecordType,
    val amount: Long,
    val categoryId: Long,
    val recordTime: Instant,
    val remark: String? = null,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now(),
    val accountId: Long? = null,
    val toAccountId: Long? = null
)

/** 账单是否匹配搜索关键词：备注 / 分类名任一包含（不区分大小写） */
fun Record.matchesKeyword(keyword: String, categoryNameById: Map<Long, String>): Boolean =
    keyword.isBlank() ||
        remark?.contains(keyword, ignoreCase = true) == true ||
        categoryNameById[categoryId]?.contains(keyword, ignoreCase = true) == true
