package com.example.accountbook.data.repository

import com.example.accountbook.data.local.entities.SuspendedBillEntity
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.SuspendedBill

/**
 * 暂存账单实体 → 领域（2026-12-03 批次 39 / R5）：type 解析失败回落**支出**，
 * 与待确认账单同一口径，不让一条脏数据把整条暂存记录弄崩。
 */
fun SuspendedBillEntity.toDomain(): SuspendedBill = SuspendedBill(
    id = id,
    sourcePackage = sourcePackage,
    rawText = rawText,
    amountFen = amountFen,
    type = runCatching { RecordType.valueOf(type) }.getOrDefault(RecordType.EXPENSE),
    categoryId = categoryId,
    accountId = accountId,
    toAccountId = toAccountId,
    recordTime = recordTime,
    remark = remark,
    reason = reason,
    dedupKey = dedupKey,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun SuspendedBill.toEntity(): SuspendedBillEntity = SuspendedBillEntity(
    id = id,
    sourcePackage = sourcePackage,
    rawText = rawText,
    amountFen = amountFen,
    type = type.name,
    categoryId = categoryId,
    accountId = accountId,
    toAccountId = toAccountId,
    recordTime = recordTime,
    remark = remark,
    reason = reason,
    dedupKey = dedupKey,
    createdAt = createdAt,
    updatedAt = updatedAt
)
