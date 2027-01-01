package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * 目标 ↔ 账户 关联表（多选联动，2026-09-16 需求 2）。
 *
 * 删除目标或账户都级联删除关联，不会留下悬空 id（与项目既有「外键 + 级联」做法一致）。
 */
@Entity(
    tableName = "goal_accounts",
    primaryKeys = ["goalId", "accountId"],
    foreignKeys = [
        ForeignKey(
            entity = GoalEntity::class,
            parentColumns = ["id"],
            childColumns = ["goalId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("accountId")]
)
data class GoalAccountEntity(
    @ColumnInfo(name = "goalId")
    val goalId: Long,
    @ColumnInfo(name = "accountId")
    val accountId: Long
)
