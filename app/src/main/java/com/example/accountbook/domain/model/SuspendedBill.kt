package com.example.accountbook.domain.model

import java.time.Instant

/**
 * 暂存账单领域模型（2026-12-03 批次 39 / R5）。
 *
 * 语义：确认添加时**没能入账**的一条账单。可以查看、编辑、删除；只有编辑保存成功才会转成正式 [Record]。
 * 不参与余额 / 信用待还 / 统计 / 预算 / 目标 / 报表（见 docs/20261201-需求分析.md §十三）。
 *
 * @param reason 最近一次入账失败的原因原文，必须原样展示（不许静默）
 */
data class SuspendedBill(
    val id: Long = 0L,
    val sourcePackage: String? = null,
    val rawText: String? = null,
    val amountFen: Long,
    val type: RecordType,
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val toAccountId: Long? = null,
    val recordTime: Instant,
    val remark: String? = null,
    val reason: String,
    val dedupKey: String? = null,
    val createdAt: Instant,
    val updatedAt: Instant
)
