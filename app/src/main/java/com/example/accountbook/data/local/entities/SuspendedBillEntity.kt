package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * 暂存账单（2026-12-03 批次 39 / R5，DB v25→v26）：**确认添加时因为账户 / 分类 / 余额等原因没入账**的账单。
 *
 * 放在独立表里而不是塞进 records：暂存账单**不计入**余额、信用待还、统计、预算 / 目标、首页统计卡与报表，
 * 只出现在账单页 / 首页最近账单 / 搜索里（带 B 类红点与「暂存」标签）。塞进 records 会让所有既有口径
 * 都要新增过滤条件，漏一处就错账。
 *
 * - 不加外键：[accountId] / [categoryId] 可能已被删除，读取时判空并显示「账户已不存在 / 分类已删除」，
 *   转正时要求重选。
 * - [reason] 是**失败原因原文**，与用户自己填的 [remark] 分开存；重算原因时只覆盖 reason，绝不动 remark。
 * - [dedupKey] 可空且唯一：同一条待确认账单只会暂存一次（幂等），手写兜底行不需要去重键。
 */
@Entity(
    tableName = "suspended_bills",
    indices = [Index(value = ["dedupKey"], unique = true), Index(value = ["recordTime"])]
)
data class SuspendedBillEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    /** 来源：通知包名；手动写入 / 未知来源时为 null */
    @ColumnInfo(name = "sourcePackage")
    val sourcePackage: String? = null,
    /** 来源原文（通知正文），只在本机保存 */
    @ColumnInfo(name = "rawText")
    val rawText: String? = null,
    @ColumnInfo(name = "amountFen")
    val amountFen: Long,
    /** 收支 / 转账方向：RecordType.name */
    @ColumnInfo(name = "type")
    val type: String,
    @ColumnInfo(name = "categoryId")
    val categoryId: Long? = null,
    /** 转账时是转出账户 */
    @ColumnInfo(name = "accountId")
    val accountId: Long? = null,
    @ColumnInfo(name = "toAccountId")
    val toAccountId: Long? = null,
    @ColumnInfo(name = "recordTime")
    val recordTime: Instant,
    /** 用户原始备注（不允许写入失败原因） */
    @ColumnInfo(name = "remark")
    val remark: String? = null,
    /** 最近一次入账失败的原因原文 */
    @ColumnInfo(name = "reason")
    val reason: String,
    @ColumnInfo(name = "dedupKey")
    val dedupKey: String? = null,
    @ColumnInfo(name = "createdAt")
    val createdAt: Instant,
    @ColumnInfo(name = "updatedAt")
    val updatedAt: Instant
)
