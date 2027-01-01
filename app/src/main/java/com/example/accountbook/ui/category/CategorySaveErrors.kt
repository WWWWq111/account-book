package com.example.accountbook.ui.category

/**
 * 分类保存失败的用户可读文案（纯函数，便于单测）。
 *
 * 2026-09-18 起 `categories` 上有唯一索引 `index_categories_type_name`（同 type 下同名唯一）：
 * 保存路径的查重只是 UX 前置检查，**唯一索引才是硬保证**；并发或异常路径落到这里时，
 * 不能把 SQLite 的原始报错丢给用户（硬规则④：不许静默失败，也不许把人话变成天书）。
 */

/** 同名冲突文案（唯一一处措辞，前置检查与异常兜底共用） */
internal fun duplicateCategoryMessage(name: String): String =
    "已存在同名分类「$name」（同一收支类型下不能重名）"

/**
 * 是否是「同 type 同名」唯一约束冲突。
 *
 * 按**类名 + 报错文本**双判：Room 在框架 SQLite 上抛 `android.database.sqlite.SQLiteConstraintException`，
 * 换成 bundled driver 时可能是别的类型，但报错文本一定含 `UNIQUE constraint failed` 或索引名；
 * 这样 JVM 单测可以用同名自定义异常覆盖，不依赖 Android 运行时。
 */
internal fun isUniqueNameConflict(t: Throwable): Boolean {
    val text = t.message ?: return false
    // **不能只按「类名是 ConstraintException」判定**：NOT NULL / FOREIGN KEY / CHECK 也都是约束异常，
    // 一律说成「已存在同名分类」会把真实的库错误伪装成重名（2026-09-18 代码审查指出）。
    return text.contains("UNIQUE constraint failed", ignoreCase = true) ||
        text.contains("index_categories_type_name", ignoreCase = true)
}

/** 保存失败文案：同名冲突说人话，其余保留原因（不静默） */
internal fun categorySaveFailureMessage(t: Throwable, name: String): String =
    if (isUniqueNameConflict(t)) duplicateCategoryMessage(name)
    else "保存失败：${t.message ?: "未知错误"}"
