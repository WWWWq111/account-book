package com.example.accountbook.util

/**
 * 还款金额快捷比例（v5.3.0）：把「当前待还」按 1/4、1/2、全部 折算成分。
 *
 * 规则：四舍五入到分（half-up），且结果不超过待还金额（避免快捷填充后反而触发「还款金额超过待还」）。
 * 待还 ≤ 0 时一律返回 0（无款可还，UI 侧禁用按钮）。
 */
object RepayAmounts {

    /** 全部待还 */
    fun full(due: Long): Long = due.coerceAtLeast(0L)

    /** 四分之一待还 */
    fun quarter(due: Long): Long = fraction(due, 1, 4)

    /** 二分之一待还 */
    fun half(due: Long): Long = fraction(due, 1, 2)

    /** 按比例折算（四舍五入到分，上限为 [due]） */
    fun fraction(due: Long, numerator: Long, denominator: Long): Long {
        if (due <= 0L || numerator <= 0L || denominator <= 0L) return 0L
        val rounded = (due * numerator + denominator / 2) / denominator
        return rounded.coerceIn(0L, due)
    }
}
