package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * 账单 ↔ 标签 关联表（2026-10-17 批次 29 / R2 二期，DB v24→v25）。
 *
 * 一个账单可有多个标签；删除账单或标签都级联删除关联（与 goal_accounts 同一套做法）。
 */
@Entity(
    tableName = "record_tags",
    primaryKeys = ["recordId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = RecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tagId")]
)
data class RecordTagEntity(
    @ColumnInfo(name = "recordId")
    val recordId: Long,
    @ColumnInfo(name = "tagId")
    val tagId: Long
)
