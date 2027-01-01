package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.RecordType
import java.time.Instant

/**
 * 通知解析结果（与 Android 无关的纯数据）。
 *
 * @param amountFen 金额（分）——一律 Long，禁止浮点
 * @param type 收支方向；**首批只产出 EXPENSE / INCOME**（TRANSFER 无法从文案可靠判断转入账户，一律不产生）
 * @param merchant 来源摘要（取通知标题），可能为 null
 * @param occurredAt 发生时间（取通知投递时间）
 * @param rawText 参与解析的原文（标题 + 正文），供确认弹窗展示
 */
data class ParsedBill(
    val amountFen: Long,
    val type: RecordType,
    val merchant: String?,
    val occurredAt: Instant,
    val rawText: String
)

/**
 * 通知栏账单解析器（2026-10-06 批次 24）：**与 Android 无关的纯函数**，规则集中在本文件。
 *
 * 口径（与 docs/20261006-需求分析.md R2 对齐）：
 * - 只有「能解析出金额」且「文案像账单」的文本才返回 [ParsedBill]；其余返回 null 并**静默丢弃**
 *   （通知不是用户操作，提示反而骚扰）。
 * - 金额必须带货币符号（¥ / ￥ / 人民币 / RMB）或单位（元 / 圆）——这样能挡掉「满100减20」这类
 *   营销文案里的裸数字；金额按字符串折算成「分」，**禁止浮点**。
 * - 金额紧跟在「减 / 省 / 返 / 折 / 赠 / 送」之后时视为营销话术，跳过该次匹配继续找下一个金额
 *   （先例：「满100减20元，实付80元」必须解析成 80 元）。
 * - 方向只按文案关键词判定；**到账 / 入账 / 退款 / 退回**算收入（退款是资金流入，D14），
 *   其余命中账单词的一律按**支出**（R4：无法判断时按支出，由弹窗标记「已按支出预设」）。
 * - **转账不产生账单**：转入 / 转出无法可靠判断对手账户，纯「转账」文案一律返回 null。
 * - 每个来源 App 的样本文案与反例由 BillNotificationParserTest 钉住。
 *
 * [packageName] 目前只用于「来源 App」的可追溯性（白名单过滤在监听服务里做）；保留该参数是为了
 * 将来接入来源专属规则时不改签名。
 */
object BillNotificationParser {

    /** 金额上限（分）= 1 亿元；超过按「不像账单」丢弃，避免溢出与明显异常值 */
    private const val MAX_AMOUNT_FEN = 10_000_000_000L

    /** 金额：带货币符号 / 单位；两分支都只取数字串，折算在 [toFen] 里做 */
    private val AMOUNT_REGEX = Regex(
        "(?:[¥￥]|人民币|RMB)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)" +
            "|([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*(?:元|圆)"
    )

    /** 收入方向词（含退款 / 退回：钱确实流入） */
    private val INCOME_KEYWORDS = listOf("收款", "收入", "到账", "入账", "退款", "退回")

    /** 支出方向词 */
    private val EXPENSE_KEYWORDS = listOf("支付", "付款", "已付", "实付", "消费", "支出", "扣款", "扣除", "扣费")

    /** 「像账单」的最低要求：至少命中一个方向词或通用账单词（否则即便是金额也丢掉） */
    private val BILL_KEYWORDS = INCOME_KEYWORDS + EXPENSE_KEYWORDS + listOf("交易", "账单")

    /** 金额紧跟在这些字之后 = 营销话术里的数字（满减 / 立减 / 返现 / 赠送） */
    private const val DISCOUNT_PREFIX_CHARS = "减省返折赠送"

    fun parse(packageName: String, title: String, text: String, postedAt: Instant): ParsedBill? {
        val rawText = listOf(title, text)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (rawText.isEmpty()) return null

        if (BILL_KEYWORDS.none { rawText.contains(it) }) return null

        val amountFen = parseAmountFen(rawText) ?: return null
        if (amountFen <= 0L || amountFen > MAX_AMOUNT_FEN) return null

        val type = if (INCOME_KEYWORDS.any { rawText.contains(it) }) {
            RecordType.INCOME
        } else {
            RecordType.EXPENSE
        }

        return ParsedBill(
            amountFen = amountFen,
            type = type,
            merchant = title.trim().ifEmpty { null },
            occurredAt = postedAt,
            rawText = rawText
        )
    }

    /** 取第一条非营销话术的金额并折算成「分」；没有则 null */
    private fun parseAmountFen(text: String): Long? {
        for (match in AMOUNT_REGEX.findAll(text)) {
            if (isDiscountContext(text, match.range.first)) continue
            val digits = match.groupValues[1].ifEmpty { match.groupValues[2] }
            if (digits.isEmpty()) continue
            toFen(digits)?.let { return it }
        }
        return null
    }

    /** 金额（带可选空格）紧跟在「减 / 省 / 返 / 折 / 赠 / 送」之后 → 营销数字，跳过 */
    private fun isDiscountContext(text: String, startIndex: Int): Boolean {
        var i = startIndex - 1
        while (i >= 0 && text[i] == ' ') i--
        return i >= 0 && text[i] in DISCOUNT_PREFIX_CHARS
    }

    /** 「12,345.67」→ 1234567 分；纯字符串折算，禁止浮点 */
    private fun toFen(digits: String): Long? {
        val cleaned = digits.replace(",", "")
        val dot = cleaned.indexOf('.')
        val intPart = if (dot >= 0) cleaned.substring(0, dot) else cleaned
        val fracPart = if (dot >= 0) cleaned.substring(dot + 1) else ""
        val yuan = intPart.toLongOrNull() ?: return null
        val cents = when (fracPart.length) {
            0 -> 0L
            1 -> (fracPart.toLongOrNull() ?: return null) * 10L
            else -> fracPart.take(2).toLongOrNull() ?: return null
        }
        return yuan * 100L + cents
    }
}
