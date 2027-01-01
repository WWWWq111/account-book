package com.example.accountbook.domain.model

/**
 * 分类类型：支出 / 收入 / 通用 / 转账。
 * 收入随 v4.0.0 移除、v5.1.0 恢复；GENERAL（通用）同时出现在收支两侧；
 * TRANSFER 为 v5.2.0 内置「转账」分类专用，不出现在记一笔的分类候选里。
 */
enum class CategoryType {
    EXPENSE,
    INCOME,
    GENERAL,
    TRANSFER
}

/**
 * 分类领域模型。
 *
 * @param icon 图标标识，如 "restaurant"，由 UI 层映射为具体图标
 * @param colorHex 展示颜色，如 "#FFE53935"
 */
data class Category(
    val id: Long = 0L,
    val name: String,
    val icon: String,
    val colorHex: String,
    val type: CategoryType,
    val sortOrder: Int = 0,
    val enabled: Boolean = true
)

/**
 * 该分类是否可用于指定记账类型：
 * 支出账单用 EXPENSE + GENERAL，收入账单用 INCOME + GENERAL（通用分类收支两侧都出现）；
 * 转账只有内置「转账」分类（TRANSFER），不出现在记一笔的候选里。
 */
fun Category.matchesRecordType(recordType: RecordType): Boolean = when (recordType) {
    RecordType.EXPENSE -> type == CategoryType.EXPENSE || type == CategoryType.GENERAL
    RecordType.INCOME -> type == CategoryType.INCOME || type == CategoryType.GENERAL
    RecordType.TRANSFER -> type == CategoryType.TRANSFER
}
