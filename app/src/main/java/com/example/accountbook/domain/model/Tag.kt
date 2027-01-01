package com.example.accountbook.domain.model

import java.time.Instant

/**
 * 自定义标签（2026-10-17 批次 29 / R2 二期「标签统计」，DB v24→v25）。
 *
 * 用途：给账单打自定义维度（如「出差」「报销」），统计页按标签看消费占比。
 * 与分类的区别：分类有收支类型约束、是记账必填项；标签**跨类型、可多选、可一个不选**。
 *
 * @param name 展示名（全局唯一，唯一索引兜底；保存路径的查重只是 UX 前置检查）
 * @param colorHex 图例色（`#AARRGGBB`），与分类/账户同一套色板
 */
data class Tag(
    val id: Long = 0L,
    val name: String,
    val colorHex: String,
    val sortOrder: Int = 0,
    val createdAt: Instant = Instant.now()
)

/**
 * 标签名长度上限（字符数）。
 *
 * 2026-10-17 批次 32：这条**领域约束**原先只写在 ui/record/RecordViewModel 里，
 * data/backup 无法从 ui 反向依赖，于是导入路径完全绕过校验——超长名字只进得出、改不回去。
 * 现在放在 domain，前端校验与备份导入共用同一个数字。
 */
const val MAX_TAG_NAME_CHARS = 12
