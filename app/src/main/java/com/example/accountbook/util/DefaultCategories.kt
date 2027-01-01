package com.example.accountbook.util

import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType

/**
 * 首次启动时写入的默认分类。
 */
object DefaultCategories {

    /** 新增分类时可选的预设颜色 */
    val presetColors: List<String> = listOf(
        "#FFE53935", "#FF1E88E5", "#FF43A047", "#FFFF7043", "#FF8E24AA",
        "#FF00897B", "#FF3949AB", "#FFD81B60", "#FFF06292", "#FF78909C"
    )

    /** 新增分类时可选的图标标识 */
    val presetIcons: List<String> = listOf(
        "restaurant", "directions_car", "shopping_cart", "sports_esports", "home",
        "phone_android", "medical_services", "school", "redeem", "more_horiz",
        "payments", "stars", "trending_up", "work", "category",
        "local_cafe", "fastfood", "cake", "local_grocery_store", "checkroom",
        "dry_cleaning", "flight", "train", "directions_bus", "local_taxi",
        "movie", "music_note", "sports_basketball", "fitness_center", "pets",
        "brush", "book", "computer", "videogame_asset", "water_drop",
        "bolt", "wifi", "local_phone", "luggage", "celebration", "favorite"
    )

    /** 默认支出分类（首次启动写入；v5.1.0 起收入分类见 [incomeDefaults]） */
    val expenseDefaults: List<Category> = listOf(
        Category(name = "餐饮", icon = "restaurant", colorHex = "#FFE53935", type = CategoryType.EXPENSE, sortOrder = 10),
        Category(name = "交通", icon = "directions_car", colorHex = "#FF1E88E5", type = CategoryType.EXPENSE, sortOrder = 20),
        Category(name = "购物", icon = "shopping_cart", colorHex = "#FFD81B60", type = CategoryType.EXPENSE, sortOrder = 30),
        Category(name = "娱乐", icon = "sports_esports", colorHex = "#FFFF7043", type = CategoryType.EXPENSE, sortOrder = 40),
        Category(name = "住房", icon = "home", colorHex = "#FF5E35B1", type = CategoryType.EXPENSE, sortOrder = 50),
        Category(name = "通讯", icon = "phone_android", colorHex = "#FF00897B", type = CategoryType.EXPENSE, sortOrder = 60),
        Category(name = "医疗", icon = "medical_services", colorHex = "#FF43A047", type = CategoryType.EXPENSE, sortOrder = 70),
        Category(name = "学习", icon = "school", colorHex = "#FF3949AB", type = CategoryType.EXPENSE, sortOrder = 80),
        Category(name = "人情", icon = "redeem", colorHex = "#FFF06292", type = CategoryType.EXPENSE, sortOrder = 90),
        Category(name = "其他", icon = "more_horiz", colorHex = "#FF78909C", type = CategoryType.EXPENSE, sortOrder = 100)
    )

    /**
     * 默认收入分类（v5.1.0 恢复收入时新增）。
     * 首次启动随 [all] 写入；存量库由 `AppDatabase` 的 9→10 迁移按「名称 + 类型」幂等补齐。
     */
    val incomeDefaults: List<Category> = listOf(
        Category(name = "工资", icon = "payments", colorHex = "#FF43A047", type = CategoryType.INCOME, sortOrder = 10),
        Category(name = "奖金", icon = "stars", colorHex = "#FFFF7043", type = CategoryType.INCOME, sortOrder = 20),
        Category(name = "投资收益", icon = "trending_up", colorHex = "#FF1E88E5", type = CategoryType.INCOME, sortOrder = 30),
        Category(name = "兼职外快", icon = "work", colorHex = "#FF3949AB", type = CategoryType.INCOME, sortOrder = 40),
        Category(name = "红包", icon = "redeem", colorHex = "#FFD81B60", type = CategoryType.INCOME, sortOrder = 50),
        Category(name = "其他收入", icon = "more_horiz", colorHex = "#FF78909C", type = CategoryType.INCOME, sortOrder = 60)
    )

    /** 内置「转账」分类名（转账/还款账单统一使用它，见 `docs/archive/20260910-方案设计.md`） */
    const val TRANSFER_NAME: String = "转账"

    /**
     * 内置「转账」分类（v5.2.0）：子账户转账与花呗还款都记到它上面，**不计入收支统计**。
     * 首次启动随 [all] 写入；存量库由 `AppDatabase` 的 10→11 迁移按「名称 + 类型」幂等补齐。
     */
    val transferCategory: Category = Category(
        name = TRANSFER_NAME,
        icon = "swap_horiz",
        colorHex = "#FF78909C",
        type = CategoryType.TRANSFER,
        sortOrder = 0
    )

    val all: List<Category> = expenseDefaults + incomeDefaults + listOf(transferCategory)
}
