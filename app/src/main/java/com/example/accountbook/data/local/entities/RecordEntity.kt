package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * 记账记录表。
 * 金额以分为单位保存，类型以枚举名（String）保存。
 */
@Entity(
    tableName = "records",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("categoryId"), Index("recordTime"), Index("accountId")]
)
data class RecordEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "type")
    val type: String,
    @ColumnInfo(name = "amount")
    val amount: Long,
    @ColumnInfo(name = "categoryId")
    val categoryId: Long,
    @ColumnInfo(name = "recordTime")
    val recordTime: Instant,
    @ColumnInfo(name = "remark")
    val remark: String?,
    @ColumnInfo(name = "createdAt")
    val createdAt: Instant,
    @ColumnInfo(name = "updatedAt")
    val updatedAt: Instant,
    @ColumnInfo(name = "accountId")
    val accountId: Long? = null,
    /** 转入账户，仅转账记录（type = TRANSFER）非空；v5.2.0 新增 */
    @ColumnInfo(name = "toAccountId")
    val toAccountId: Long? = null
)
