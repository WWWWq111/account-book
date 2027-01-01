package com.example.accountbook.domain.model

import java.time.Instant
import java.time.LocalDate

/**
 * 目标子类型（2026-09-16 需求 2）。
 *
 * [displayName] 用于新增/编辑弹窗的选择项，说清这是什么；
 * [tag] 用于卡片上的小标签——列表里只写「文本目标 / 储蓄目标」这类直白描述太生硬，
 * 用更口语的词（自由 / 攒钱 / 预算）。
 */
enum class GoalKind(val displayName: String, val tag: String) {
    TEXT("自由目标", "自由"),
    SAVINGS("攒钱目标", "攒钱"),
    SPEND_CAP("消费预算", "预算")
}

/** 目标的时间周期（SPEND_CAP 用它定义「一个周期」，其余类型表示目标跨度） */
enum class GoalPeriodType(val displayName: String) {
    NONE("不设周期"),
    DAY("每日"),
    WEEK("每周"),
    MONTH("每月"),
    YEAR("每年"),
    CUSTOM("自定义")
}

/**
 * 首页目标卡的展示方式（2026-09-16 需求 3）。
 *
 * - [VALUE]：显示「已存 / 已花 ¥X / ¥Y」这类**绝对值**（默认，与需求 2 上线时逐字一致）；
 * - [PROGRESS]：显示**进度条**（边框即上限、未填充部分即剩余）+ 一行「还差 / 还可花 ¥X（剩 N%）」。
 *
 * 自由目标（[GoalKind.TEXT]）没有目标金额，进度条无意义 —— 编辑弹窗里禁用 [PROGRESS]，
 * 保存与渲染两处统一走 [com.example.accountbook.domain.usecase.GoalCalculator.displayMode] 回落 [VALUE]。
 */
enum class GoalDisplayMode(val displayName: String) {
    VALUE("数值"),
    PROGRESS("进度条")
}

/**
 * 目标 / 计划领域模型（2026-09-16 需求 2）。
 *
 * 三类目标共用一张表：
 * - [GoalKind.TEXT]：只有标题与任意长备注，靠 [completedAt] 手动完成；
 * - [GoalKind.SAVINGS]：金额目标，进度 = 关联账户余额之和（或减去 [baselineAmount]）；
 * - [GoalKind.SPEND_CAP]：周期消费上限，进度 = 周期内支出合计。
 *
 * @param accountIds 关联账户（多选）。SAVINGS = 储蓄来源账户（资产/储蓄）；SPEND_CAP = 统计范围（空 = 全部账户）
 * @param categoryIds **消费预算的统计分类范围**（多选，2026-10-17 批次 29 / R2 二期）。空 = 不限分类
 *   （与改动前逐字一致）。SAVINGS / TEXT 不用它。这就是「分类预算」的载体：把范围设成「餐饮」，
 *   该预算的已用 / 额度 / 进度只统计餐饮支出。
 * @param includeExistingAmount SAVINGS 是否把关联账户「已有金额」计入进度；false 时只算增量
 * @param baselineAmount 创建目标时所选账户余额之和（分），仅 [includeExistingAmount] = false 时有意义
 * @param periodDays 自定义周期天数（1..366），仅 [GoalPeriodType.CUSTOM] 有意义
 * @param startDate 起算日（自定义周期起点 / 提醒频率起算日）
 * @param remindEveryDays 提醒频率：每 N 天提醒一次；0 = 不提醒
 * @param showOnLaunch 是否进入「启动目标概览」
 * @param displayMode 首页卡展示方式（数值 / 进度条）；自由目标恒按数值渲染
 * @param completedAt null = 进行中；非 null = 已完成（不提醒、不进概览）
 */
data class Goal(
    val id: Long = 0L,
    val title: String,
    val note: String? = null,
    val kind: GoalKind = GoalKind.TEXT,
    val targetAmount: Long? = null,
    val baselineAmount: Long = 0L,
    val includeExistingAmount: Boolean = true,
    val periodType: GoalPeriodType = GoalPeriodType.NONE,
    val periodDays: Int = 0,
    val startDate: LocalDate? = null,
    val deadline: LocalDate? = null,
    val includeCreditExpense: Boolean = true,
    val remindEveryDays: Int = 0,
    val showOnLaunch: Boolean = false,
    /** 首页卡展示方式；自由目标一律按 [GoalDisplayMode.VALUE] 渲染（见 GoalCalculator.displayMode） */
    val displayMode: GoalDisplayMode = GoalDisplayMode.VALUE,
    val completedAt: Instant? = null,
    val sortOrder: Int = 0,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now(),
    val accountIds: List<Long> = emptyList(),
    /** 消费预算的统计分类范围（多选）；空 = 不限分类（见类 KDoc） */
    val categoryIds: List<Long> = emptyList()
) {
    val isCompleted: Boolean get() = completedAt != null
}
