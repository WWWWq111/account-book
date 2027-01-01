package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 分类表。
 */
@Entity(
    tableName = "categories",
    // 同一收支类型下名称唯一（2026-09-18 决策）：唯一索引是硬保证，保存路径的查重只是 UX 前置检查。
    // 名称一律以 trim 后落库；停用分类同样占用名字（与「启用/停用不影响身份」一致）。
    indices = [Index(value = ["type", "name"], unique = true)]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "icon")
    val icon: String,
    @ColumnInfo(name = "colorHex")
    val colorHex: String,
    @ColumnInfo(name = "type")
    val type: String,
    @ColumnInfo(name = "sortOrder")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "enabled")
    val enabled: Boolean = true
)