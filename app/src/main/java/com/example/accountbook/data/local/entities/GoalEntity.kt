package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 目标表（2026-09-16 需求 2，DB v14→v15 纯增量新增，不改动任何既有列与账目数据）。
 *
 * 与其他实体一致：这里只存原始类型（枚举名 / epochDay / epochMilli），
 * 领域转换放在 [com.example.accountbook.data.repository.EntityMappers]。
 */
@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "note")
    val note: String? = null,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "targetAmount")
    val targetAmount: Long? = null,
    @ColumnInfo(name = "baselineAmount")
    val baselineAmount: Long = 0L,
    @ColumnInfo(name = "includeExistingAmount")
    val includeExistingAmount: Boolean = true,
    @ColumnInfo(name = "periodType")
    val periodType: String,
    @ColumnInfo(name = "periodDays")
    val periodDays: Int = 0,
    /** 起算日 / 目标开始日（epochDay，可空） */
    @ColumnInfo(name = "startDate")
    val startDate: Long? = null,
    /** 截止日（epochDay，可空） */
    @ColumnInfo(name = "deadline")
    val deadline: Long? = null,
    @ColumnInfo(name = "includeCreditExpense")
    val includeCreditExpense: Boolean = true,
    @ColumnInfo(name = "remindEveryDays")
    val remindEveryDays: Int = 0,
    @ColumnInfo(name = "showOnLaunch")
    val showOnLaunch: Boolean = false,
    /** 首页卡展示方式（VALUE / PROGRESS，2026-09-16 需求 3）；存枚举名，未知值在映射层回落 VALUE */
    @ColumnInfo(name = "displayMode")
    val displayMode: String = "VALUE",
    /** 完成时刻（epochMilli，null = 进行中） */
    @ColumnInfo(name = "completedAt")
    val completedAt: Long? = null,
    @ColumnInfo(name = "sortOrder")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,
    @ColumnInfo(name = "updatedAt")
    val updatedAt: Long
)
