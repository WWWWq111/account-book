package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.PendingBill
import java.time.Instant

/**
 * 待确认账单的构造与去重键（2026-10-06 批次 24 / R3、R4）：**纯函数**，便于 JVM 单测。
 *
 * 默认账户 / 默认分类由调用方（监听服务、弹窗）按 [AccountOrdering] 与 CategoryRepository 取好后
 * 传进来——取不到也必须**照常写入草稿**（置 null），由确认弹窗标红待补全，禁止静默丢弃。
 */
object PendingBillFactory {

    /**
     * 去重键 = 包名 + 通知 key + 文本指纹（rawText.hashCode() 稳定、足够短）。
     * 唯一索引 `index_pending_bills_dedupKey` 是幂等的硬保证。
     */
    fun dedupKey(sourcePackage: String, notificationKey: String, rawText: String): String =
        sourcePackage + "|" + notificationKey + "|" + rawText.hashCode()

    fun create(
        sourcePackage: String,
        notificationKey: String,
        parsed: ParsedBill,
        accountId: Long?,
        categoryId: Long?,
        createdAt: Instant
    ): PendingBill = PendingBill(
        sourcePackage = sourcePackage,
        rawText = parsed.rawText,
        amountFen = parsed.amountFen,
        type = parsed.type,
        categoryId = categoryId,
        accountId = accountId,
        recordTime = parsed.occurredAt,
        remark = null,
        dedupKey = dedupKey(sourcePackage, notificationKey, parsed.rawText),
        createdAt = createdAt
    )
}
