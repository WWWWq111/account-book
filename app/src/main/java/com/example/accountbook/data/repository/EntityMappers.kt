package com.example.accountbook.data.repository

import com.example.accountbook.data.local.entities.AccountEntity
import com.example.accountbook.data.local.entities.CategoryEntity
import com.example.accountbook.data.local.entities.GoalEntity
import com.example.accountbook.data.local.entities.PendingBillEntity
import com.example.accountbook.data.local.entities.RecordEntity
import com.example.accountbook.data.local.entities.TagEntity
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.GoalDisplayMode
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.GoalPeriodType
import com.example.accountbook.domain.model.PendingBill
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.Tag
import java.time.Instant
import java.time.LocalDate

fun RecordEntity.toDomain(): Record = Record(
    id = id,
    type = RecordType.valueOf(type),
    amount = amount,
    categoryId = categoryId,
    recordTime = recordTime,
    remark = remark,
    createdAt = createdAt,
    updatedAt = updatedAt,
    accountId = accountId,
    toAccountId = toAccountId
)

fun Record.toEntity(): RecordEntity = RecordEntity(
    id = id,
    type = type.name,
    amount = amount,
    categoryId = categoryId,
    recordTime = recordTime,
    remark = remark,
    createdAt = createdAt,
    updatedAt = updatedAt,
    accountId = accountId,
    toAccountId = toAccountId
)

fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    name = name,
    icon = icon,
    colorHex = colorHex,
    type = CategoryType.valueOf(type),
    sortOrder = sortOrder,
    enabled = enabled
)

fun Category.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    name = name,
    icon = icon,
    colorHex = colorHex,
    type = type.name,
    sortOrder = sortOrder,
    enabled = enabled
)

fun AccountEntity.toDomain(): Account = Account(
    id = id,
    name = name,
    parentId = parentId,
    icon = icon,
    colorHex = colorHex,
    sortOrder = sortOrder,
    balance = balance,
    kind = runCatching { AccountKind.valueOf(kind) }.getOrDefault(AccountKind.ASSET),
    creditLimit = creditLimit
)

fun Account.toEntity(): AccountEntity = AccountEntity(
    id = id,
    name = name,
    parentId = parentId,
    icon = icon,
    colorHex = colorHex,
    sortOrder = sortOrder,
    balance = balance,
    kind = kind.name,
    creditLimit = creditLimit
)

/**
 * 目标实体 → 领域模型（2026-09-16 需求 2）。
 *
 * [accountIds] 来自 goal_accounts 关联表、[categoryIds] 来自 goal_categories 关联表，
 * 由仓库拼好后传入——实体本身不持有它们。
 * 枚举/日期解析失败时回退到安全默认值，避免一条脏数据让整个目标列表崩掉。
 */
/** 标签实体 → 领域模型（2026-10-17 批次 29 / R2 二期） */
fun TagEntity.toDomain(): Tag = Tag(
    id = id,
    name = name,
    colorHex = colorHex,
    sortOrder = sortOrder,
    // 实体里的 createdAt 已经是 Instant（Converters 负责落库转换），不要再包一层 ofEpochMilli
    createdAt = createdAt
)

/** 标签领域模型 → 实体 */
fun Tag.toEntity(): TagEntity = TagEntity(
    id = id,
    name = name,
    colorHex = colorHex,
    sortOrder = sortOrder,
    createdAt = createdAt
)

fun GoalEntity.toDomain(accountIds: List<Long>, categoryIds: List<Long> = emptyList()): Goal = Goal(
    id = id,
    title = title,
    note = note,
    kind = runCatching { GoalKind.valueOf(kind) }.getOrDefault(GoalKind.TEXT),
    targetAmount = targetAmount,
    baselineAmount = baselineAmount,
    includeExistingAmount = includeExistingAmount,
    periodType = runCatching { GoalPeriodType.valueOf(periodType) }.getOrDefault(GoalPeriodType.NONE),
    periodDays = periodDays,
    startDate = startDate?.let(LocalDate::ofEpochDay),
    deadline = deadline?.let(LocalDate::ofEpochDay),
    includeCreditExpense = includeCreditExpense,
    remindEveryDays = remindEveryDays,
    showOnLaunch = showOnLaunch,
    // 未知枚举值回落「数值」（脏数据不让整条目标崩掉，也不静默丢弃目标）
    displayMode = runCatching { GoalDisplayMode.valueOf(displayMode) }.getOrDefault(GoalDisplayMode.VALUE),
    completedAt = completedAt?.let(Instant::ofEpochMilli),
    sortOrder = sortOrder,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    accountIds = accountIds,
    categoryIds = categoryIds
)

fun Goal.toEntity(): GoalEntity = GoalEntity(
    id = id,
    title = title,
    note = note,
    kind = kind.name,
    targetAmount = targetAmount,
    baselineAmount = baselineAmount,
    includeExistingAmount = includeExistingAmount,
    periodType = periodType.name,
    periodDays = periodDays,
    startDate = startDate?.toEpochDay(),
    deadline = deadline?.toEpochDay(),
    includeCreditExpense = includeCreditExpense,
    remindEveryDays = remindEveryDays,
    showOnLaunch = showOnLaunch,
    displayMode = displayMode.name,
    completedAt = completedAt?.toEpochMilli(),
    sortOrder = sortOrder,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli()
)


/**
 * 待确认账单实体 → 领域模型（2026-10-06 批次 24）。
 *
 * [PendingBillEntity.type] 解析失败回落**支出**：方向本来就有「无法判断按支出」的口径（R4），
 * 不让一条脏数据把整条草稿弄崩。
 */
fun PendingBillEntity.toDomain(): PendingBill = PendingBill(
    id = id,
    sourcePackage = sourcePackage,
    rawText = rawText,
    amountFen = amountFen,
    type = runCatching { RecordType.valueOf(type) }.getOrDefault(RecordType.EXPENSE),
    categoryId = categoryId,
    accountId = accountId,
    toAccountId = toAccountId,
    mergedIntoId = mergedIntoId,
    recordTime = recordTime,
    remark = remark,
    dedupKey = dedupKey,
    createdAt = createdAt
)

fun PendingBill.toEntity(): PendingBillEntity = PendingBillEntity(
    id = id,
    sourcePackage = sourcePackage,
    rawText = rawText,
    amountFen = amountFen,
    type = type.name,
    categoryId = categoryId,
    accountId = accountId,
    toAccountId = toAccountId,
    mergedIntoId = mergedIntoId,
    recordTime = recordTime,
    remark = remark,
    dedupKey = dedupKey,
    createdAt = createdAt
)
