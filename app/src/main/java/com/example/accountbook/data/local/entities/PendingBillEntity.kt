package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * 待确认账单（2026-10-06 批次 24）：通知栏解析出来的**草稿**，不是 records、不参与任何余额 / 统计 / 导出。
 *
 * - **不加外键**（D13）：草稿引用的账户 / 分类可能在确认前被删除；加了 FK 会把删除挡住。
 *   确认入账时按 id 复核存在性，缺失就地提示。
 * - [dedupKey] 唯一索引是**幂等的硬保证**（重启 / 同通知多次回调不得重复入草稿）；
 *   内存判重不算数。
 */
@Entity(
    tableName = "pending_bills",
    indices = [Index(value = ["dedupKey"], unique = true)]
)
data class PendingBillEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "sourcePackage")
    val sourcePackage: String,
    /** 参与解析的通知原文（标题 + 正文），只在本机暂存，展示于确认弹窗 */
    @ColumnInfo(name = "rawText")
    val rawText: String,
    /** 金额（分） */
    @ColumnInfo(name = "amountFen")
    val amountFen: Long,
    /** 收支方向：RecordType.name（首批只会有 EXPENSE / INCOME） */
    @ColumnInfo(name = "type")
    val type: String,
    /** 默认分类（同 type 下排序最前的已启用分类）；取不到时为 null，弹窗内标红待补全 */
    @ColumnInfo(name = "categoryId")
    val categoryId: Long? = null,
    /** 默认账户（记账页选择器同一顺序的第一个可用项）；取不到时为 null，弹窗内标红待补全 */
    @ColumnInfo(name = "accountId")
    val accountId: Long? = null,
    /**
     * 转账的**转入账户**（2026-10-09 批次 26，DB v19→v20）：只有 [type] == TRANSFER 时才有值，
     * 转出账户复用 [accountId]；与账户 / 分类一样**不加外键**（D13）。
     */
    @ColumnInfo(name = "toAccountId")
    val toAccountId: Long? = null,
    /**
     * 跨来源合并（2026-10-10 批次 28 / R1，DB v21→v22）：非空 = 本行是**子行**，与 [mergedIntoId] 指向的
     * 主行同属一笔付款。列表与确认只处理主行（`mergedIntoId IS NULL`），子行仅作「另一来源的原文证据」；
     * 删主行时连带删子行。
     */
    @ColumnInfo(name = "mergedIntoId")
    val mergedIntoId: Long? = null,
    @ColumnInfo(name = "recordTime")
    val recordTime: Instant,
    @ColumnInfo(name = "remark")
    val remark: String? = null,
    /** 去重键：包名 + 通知 key + 文本指纹 */
    @ColumnInfo(name = "dedupKey")
    val dedupKey: String,
    @ColumnInfo(name = "createdAt")
    val createdAt: Instant
)
