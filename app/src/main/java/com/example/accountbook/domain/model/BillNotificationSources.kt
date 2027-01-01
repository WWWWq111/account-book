package com.example.accountbook.domain.model

/**
 * 通知栏账单白名单（2026-10-06 批次 24 / D5）。
 *
 * 只收「通知文案含金额」的来源 App；范围集中在这一个常量对象里，新增来源时只改这里。
 * 不申请 QUERY_ALL_PACKAGES：这里只做字符串比较，不依赖包可见性。
 */
/**
 * 来源类别（2026-10-10 批次 28 / R1）：**只用于「跨来源同笔」判定**——两个「支付类」来源可能各自
 * 并发同额付款，把它们并成一笔会丢账；「支付 App ↔ 银行」才是要合并的典型形态。
 */
enum class SourceKind { PAYMENT, BANK, OTHER }

object BillNotificationSources {

    data class Source(val packageName: String, val label: String, val kind: SourceKind = SourceKind.BANK)

    val ALL: List<Source> = listOf(
        // 支付 / 钱包
        Source("com.tencent.mm", "微信", SourceKind.PAYMENT),
        Source("com.eg.android.AlipayGphone", "支付宝", SourceKind.PAYMENT),
        Source("com.unionpay", "云闪付", SourceKind.PAYMENT),
        // 手机银行 / 信用卡（2026-10-06 追加）：**候选清单**，不保证与每台机器上的实际包名一致。
        // 权威来源是设置页「通知诊断」里列出的真实包名——同一家银行的手机银行与信用卡常是两个包，
        // 各应用商店渠道包名也会变；诊断页会把没匹配上的真实包名逐个列出来。
        Source("com.icbc", "工商银行"),
        Source("com.chinamworld.main", "建设银行"),
        Source("com.chinamworld.bocmbci", "中国银行"),
        Source("com.android.bankabc", "农业银行"),
        Source("com.bankcomm.Bankcomm", "交通银行"),
        Source("cmb.pb", "招商银行"),
        Source("com.yitong.mbank.psbc", "邮储银行"),
        Source("com.ecitic.bank.mobile", "中信银行"),
        Source("cn.com.spdb.mobilebank.per", "浦发银行"),
        Source("cn.com.cmbc.newmbank", "民生银行"),
        Source("com.cebbank.mobile.cemb", "光大银行"),
        Source("com.cgbchina.xpt", "广发银行"),
        Source("com.hxb.mobile.client", "华夏银行"),
        Source("com.pingan.pabank.activity", "平安银行"),
        Source("com.cib.bankxyk", "兴业银行")
    )

    private val labelByPackage: Map<String, String> = ALL.associate { it.packageName to it.label }

    fun isWhitelisted(packageName: String): Boolean = labelByPackage.containsKey(packageName)

    private val kindByPackage: Map<String, SourceKind> = ALL.associate { it.packageName to it.kind }

    /** 来源类别；不在内置名单里的来源按 [SourceKind.OTHER] 处理 */
    fun kindOf(packageName: String): SourceKind = kindByPackage[packageName] ?: SourceKind.OTHER

    /** 来源 App 展示名；不在白名单时回落包名（只用于展示，不用于过滤） */
    fun labelOf(packageName: String): String = labelByPackage[packageName] ?: packageName
}
