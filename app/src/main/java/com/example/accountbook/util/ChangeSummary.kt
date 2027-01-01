package com.example.accountbook.util

/**
 * 「按实际修改内容提示」的通用文案拼装（2026-09-11 第二轮需求，见 docs/archive/20260911-需求分析.md 第七节 D7）。
 *
 * 第一轮只在账单保存上落地（`RecordChangeSummary`）；这一轮把同一口径推广到其它**多字段编辑**弹窗
 * （子账户编辑、分类编辑）。单字段操作（余额、图标、重命名、删除…）本身的文案已经准确，不需要改。
 *
 * 文案规则（与账单一致）：
 * - 1 项 → 「已更新子账户还款日」
 * - 2 项 → 「已更新子账户还款日与出账日」
 * - ≥3 项 → 「已更新子账户还款日等 3 项」
 * - **没有任何变更 → null**：调用方据此不写库、不提示、直接关闭弹窗（用户已确认的口径）
 * - 时间后缀只在「时间类字段」真的改了时才追加（如账单的日期时间）
 *
 * @param prefix 动作前缀，如「已更新子账户」「已更新分类」「已更新账单」
 * @param labels 发生变化的字段名，**顺序即文案里的排列优先级**
 */
object ChangeSummary {

    /** @return null = 没有任何修改 */
    fun message(prefix: String, labels: List<String>): String? = when {
        labels.isEmpty() -> null
        labels.size == 1 -> "$prefix${labels[0]}"
        labels.size == 2 -> "$prefix${labels[0]}与${labels[1]}"
        else -> "$prefix${labels[0]}等 ${labels.size} 项"
    }

    /**
     * 时间后缀：只在时间真的被改过时附上。
     *
     * 未改时间却带一串时间反而成了噪音（「已更新账单分类 · 9月11日 12:30」会让人以为时间也改了）。
     */
    fun timeSuffix(timeChanged: Boolean, formattedTime: String): String =
        if (timeChanged) " · $formattedTime" else ""
}
