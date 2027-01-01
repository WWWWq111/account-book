package com.example.accountbook.data.notification

/**
 * 来源识别目录（2026-10-10 批次 28 / R3）。
 *
 * 用途只有一个：**判断一个来源是不是「金融类」**（应用名 / 包名命中金融关键词）——它是「来源自动识别」
 * 三条信号里「安装清单归类」那一条的判定函数。
 *
 * QUERY_ALL_PACKAGES 注：本对象**自己不再枚举安装清单**（早期版本曾用它列候选，2026-10-10 随「识别来源」
 * 页一起撤掉）；该权限现在只服务于 [NotificationSourceLabels.resolve] 解析来源显示名。
 * 判定不依赖权限——包名本身总是可得的，只有「中文应用名」需要权限。
 */
object NotificationSourceCatalog {

    /** 金融关键词：应用名（中文优先）与包名（英文）都参与匹配 */
    private val FINANCE_KEYWORDS = listOf(
        "银行", "信用卡", "储蓄", "钱包", "支付", "金融", "农商", "农村商业", "村镇", "农信", "信用社", "闪付", "银联",
        "bank", "pay", "wallet", "credit", "unionpay"
    )

    /**
     * 「金融通道」信号词（2026-10-10 批次 28 / R3 / S4）：通道名 / 通道 id / 标题 / 正文里出现即算。
     * 用途只有一个——让「第一次解析成功就转正」，加速长尾来源（名单外的小银行）。
     */
    private val FINANCE_SIGNAL_WORDS = listOf(
        "交易", "动账", "账户变动", "记账", "支付", "转账", "消费", "扣款", "还款", "到账", "退款",
        "银行", "银行卡", "信用卡", "账单", "bill", "transaction", "payment", "debit", "credit"
    )

    /** 任一文本命中金融通道信号词 */
    fun isFinanceSignal(vararg texts: String?): Boolean {
        val haystack = texts.filterNotNull().joinToString(" ").lowercase()
        return FINANCE_SIGNAL_WORDS.any { haystack.contains(it.lowercase()) }
    }

    /** 应用名 / 包名是否命中金融关键词（纯字符串判定） */
    fun isFinanceName(label: String?, packageName: String): Boolean {
        val haystack = ((label ?: "") + " " + packageName).lowercase()
        return FINANCE_KEYWORDS.any { haystack.contains(it.lowercase()) }
    }

}
