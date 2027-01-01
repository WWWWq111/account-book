package com.example.accountbook.domain.model

import java.time.Instant

/**
 * 待确认账单领域模型（2026-10-06 批次 24）。
 *
 * 语义见 docs/20261006-需求分析.md 3.1：它是**尚未入账的草稿**，不是 [Record]，
 * 不参与任何余额、统计与导出。入账后本行即被删除。
 *
 * @param amountFen 金额（分）
 * @param categoryId 默认分类；null = 无可用分类，确认前必须补齐（弹窗内标红）
 * @param accountId 默认账户；null = 无可用账户，确认前必须补齐（弹窗内标红）。
 *   性质为转账时它是**转出账户**
 * @param toAccountId 转账的**转入账户**（2026-10-09 批次 26）：仅当 [type] == TRANSFER 时有意义
 */
data class PendingBill(
    val id: Long = 0L,
    val sourcePackage: String,
    val rawText: String,
    val amountFen: Long,
    val type: RecordType,
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val toAccountId: Long? = null,
    /** 非空 = 本行是**子行**，与它指向的主行同属一笔付款（跨来源合并，R1） */
    val mergedIntoId: Long? = null,
    val recordTime: Instant,
    val remark: String? = null,
    val dedupKey: String,
    val createdAt: Instant
)
