package com.example.accountbook.data.backup

import android.util.JsonWriter
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.domain.model.Tag
import java.io.Writer
import java.time.Instant

/**
 * JSON 备份的写出（v12 结构：categories / accounts / records / goals / suspendedBills / tags）。
 *
 * 2026-12-06（性能整改）：改为**流式写出**——直接用 [JsonWriter] 边遍历边写，
 * 不再先拼一个整份 [org.json.JSONObject] 再 toString；账单由 [RecordStream] 分页提供，
 * 内存只保留当前一页，导出不会再随记录条数线性占用堆内存。
 *
 * 结构与字段顺序保持不变（读侧按名字取值，顺序不影响兼容）：
 * 11（2026-10-17 批次 29 / R2 二期）：新增 tags 与 records[].tagIds；
 * 10（同批）：goals 增加 categoryIds；
 * 12（2026-12-03 批次 39 / R5）：新增 suspendedBills。
 */
internal suspend fun writeJson(
    writer: Writer,
    records: RecordStream,
    categories: List<Category>,
    accounts: List<Account>,
    goals: List<Goal>,
    tags: List<Tag> = emptyList(),
    /** 账单 id → 标签 id（v11）：写进每条记录的 tagIds */
    recordTags: Map<Long, List<Long>> = emptyMap(),
    /** 暂存账单（v12）：用户数据，必须无损往返 */
    suspendedBills: List<SuspendedBill> = emptyList()
) {
    writeJsonBody(writer, records, categories, accounts, goals, tags, recordTags, suspendedBills)
}

/**
 * 流式写出的数据源：由调用方分页提供账单，避免把整表读进内存。
 * 实现方必须按稳定顺序（recordTime DESC, id DESC）给出每一行。
 */
fun interface RecordStream {
    suspend fun forEach(block: suspend (Record) -> Unit)
}

internal suspend fun writeJsonBody(
    writer: Writer,
    records: RecordStream,
    categories: List<Category>,
    accounts: List<Account>,
    goals: List<Goal>,
    tags: List<Tag> = emptyList(),
    recordTags: Map<Long, List<Long>> = emptyMap(),
    suspendedBills: List<SuspendedBill> = emptyList()
) {
    val json = JsonWriter(writer)
    json.setIndent("  ")
    json.beginObject()
    json.name("app").value("AccountBook")
    json.name("version").value(12)
    json.name("exportedAt").value(Instant.now().toString())

    json.name("categories").beginArray()
    categories.forEach { category ->
        json.beginObject()
        json.name("id").value(category.id)
        json.name("name").value(category.name)
        json.name("icon").value(category.icon)
        json.name("colorHex").value(category.colorHex)
        json.name("type").value(category.type.name)
        json.name("sortOrder").value(category.sortOrder)
        json.name("enabled").value(category.enabled)
        json.endObject()
    }
    json.endArray()

    json.name("accounts").beginArray()
    accounts.forEach { account ->
        json.beginObject()
        json.name("id").value(account.id)
        json.name("name").value(account.name)
        json.name("parentId").longOrNull(account.parentId)
        json.name("icon").value(account.icon)
        json.name("colorHex").value(account.colorHex)
        json.name("sortOrder").value(account.sortOrder)
        json.name("balance").value(account.balance)
        json.name("kind").value(account.kind.name)
        json.name("creditLimit").longOrNull(account.creditLimit)
        json.endObject()
    }
    json.endArray()

    json.name("records").beginArray()
    records.forEach { record ->
        json.beginObject()
        json.name("id").value(record.id)
        json.name("type").value(record.type.name)
        json.name("amount").value(record.amount)
        json.name("categoryId").value(record.categoryId)
        json.name("recordTime").value(record.recordTime.toEpochMilli())
        json.name("remark").stringOrEmpty(record.remark)
        json.name("createdAt").value(record.createdAt.toEpochMilli())
        json.name("updatedAt").value(record.updatedAt.toEpochMilli())
        json.name("accountId").longOrNull(record.accountId)
        json.name("toAccountId").longOrNull(record.toAccountId)
        json.name("tagIds").beginArray()
        recordTags[record.id].orEmpty().forEach { json.value(it) }
        json.endArray()
        json.endObject()
    }
    json.endArray()

    json.name("goals").beginArray()
    goals.forEach { goal ->
        json.beginObject()
        json.name("id").value(goal.id)
        json.name("title").value(goal.title)
        json.name("note").stringOrEmpty(goal.note)
        json.name("kind").value(goal.kind.name)
        json.name("targetAmount").longOrNull(goal.targetAmount)
        json.name("baselineAmount").value(goal.baselineAmount)
        json.name("includeExistingAmount").value(goal.includeExistingAmount)
        json.name("periodType").value(goal.periodType.name)
        json.name("periodDays").value(goal.periodDays)
        json.name("startDate").longOrNull(goal.startDate?.toEpochDay())
        json.name("deadline").longOrNull(goal.deadline?.toEpochDay())
        json.name("includeCreditExpense").value(goal.includeCreditExpense)
        json.name("remindEveryDays").value(goal.remindEveryDays)
        json.name("showOnLaunch").value(goal.showOnLaunch)
        json.name("displayMode").value(goal.displayMode.name)
        json.name("completedAt").longOrNull(goal.completedAt?.toEpochMilli())
        json.name("sortOrder").value(goal.sortOrder)
        json.name("createdAt").value(goal.createdAt.toEpochMilli())
        json.name("updatedAt").value(goal.updatedAt.toEpochMilli())
        json.name("accountIds").longArray(goal.accountIds)
        json.name("categoryIds").longArray(goal.categoryIds)
        json.endObject()
    }
    json.endArray()

    json.name("suspendedBills").beginArray()
    suspendedBills.forEach { bill ->
        json.beginObject()
        json.name("id").value(bill.id)
        json.name("sourcePackage").stringOrEmpty(bill.sourcePackage)
        json.name("rawText").stringOrEmpty(bill.rawText)
        json.name("amount").value(bill.amountFen)
        json.name("type").value(bill.type.name)
        json.name("categoryId").longOrNull(bill.categoryId)
        json.name("accountId").longOrNull(bill.accountId)
        json.name("toAccountId").longOrNull(bill.toAccountId)
        json.name("recordTime").value(bill.recordTime.toEpochMilli())
        json.name("remark").stringOrEmpty(bill.remark)
        json.name("reason").value(bill.reason)
        json.name("dedupKey").stringOrEmpty(bill.dedupKey)
        json.name("createdAt").value(bill.createdAt.toEpochMilli())
        json.name("updatedAt").value(bill.updatedAt.toEpochMilli())
        json.endObject()
    }
    json.endArray()

    json.name("tags").beginArray()
    tags.forEach { tag ->
        json.beginObject()
        json.name("id").value(tag.id)
        json.name("name").value(tag.name)
        json.name("colorHex").value(tag.colorHex)
        json.name("sortOrder").value(tag.sortOrder)
        json.name("createdAt").value(tag.createdAt.toEpochMilli())
        json.endObject()
    }
    json.endArray()

    json.endObject()
    json.flush()
}

/**
 * 可空字符串一律写空串，**不要写 JSON null**（2026-12-06 审查 critical）：
 * 导入端用 `optString(...).ifBlank { null }`，而 org.json 的 `optString` 对 JSON null 返回**字面量 "null"**，
 * 于是「本来没备注」的账单导出再导入会变成备注为 "null"，暂存账单的 dedupKey 更会全部塌成同一个值。
 */
private fun JsonWriter.stringOrEmpty(value: String?) {
    if (value == null) value("") else value(value)
}

private fun JsonWriter.longOrNull(value: Long?) {
    if (value == null) nullValue() else value(value)
}

private fun JsonWriter.longArray(values: List<Long>) {
    beginArray()
    values.forEach { value(it) }
    endArray()
}
