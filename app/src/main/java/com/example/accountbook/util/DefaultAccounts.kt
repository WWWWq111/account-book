package com.example.accountbook.util

/**
 * 账户创建辅助常量：预设颜色。
 * v5.0.0 起移除内置账户模板（不再播种默认父级/子账户），新用户空账户起步。
 */
object DefaultAccounts {

    /** 新增账户时可选的预设颜色 */
    val presetColors: List<String> = listOf(
        "#FF1E88E5", "#FFE53935", "#FF43A047", "#FFFF7043", "#FF8E24AA",
        "#FF00897B", "#FF3949AB", "#FFD81B60", "#FFF06292", "#FF78909C"
    )
}
