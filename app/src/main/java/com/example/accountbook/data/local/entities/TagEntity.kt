package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * 标签实体（2026-10-17 批次 29 / R2 二期，DB v24→v25）。
 *
 * `name` 唯一索引：同名标签在保存路径已有 UX 查重，这里才是硬保证（与分类同名索引同一口径）。
 */
@Entity(
    tableName = "tags",
    indices = [Index(value = ["name"], unique = true)]
)
data class TagEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "colorHex")
    val colorHex: String,
    @ColumnInfo(name = "sortOrder")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "createdAt")
    val createdAt: Instant
)
