package com.example.accountbook.data.local.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * 目标 ↔ 分类 关联表（2026-10-17 批次 29 / R2 二期「分类预算」；DB v23→v24）。
 *
 * 与 [GoalAccountEntity] 对称：删除目标或分类都级联删除关联，不会留下悬空 id。
 * 语义：**消费预算（SPEND_CAP）的统计分类范围**——空 = 不限分类（与改动前逐字一致）。
 *
 * 为什么用关联表而不是给 goals 加一列：一个预算可以同时覆盖多个分类（如「餐饮 + 娱乐」），
 * 用 JSON 字符串列会破坏「与账户范围同一套表达」的一致性，也让外键级联失效。
 */
@Entity(
    tableName = "goal_categories",
    primaryKeys = ["goalId", "categoryId"],
    foreignKeys = [
        ForeignKey(
            entity = GoalEntity::class,
            parentColumns = ["id"],
            childColumns = ["goalId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("categoryId")]
)
data class GoalCategoryEntity(
    @androidx.room.ColumnInfo(name = "goalId")
    val goalId: Long,
    @androidx.room.ColumnInfo(name = "categoryId")
    val categoryId: Long
)
