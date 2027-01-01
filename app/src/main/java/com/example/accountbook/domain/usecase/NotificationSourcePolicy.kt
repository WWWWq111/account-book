package com.example.accountbook.domain.usecase

/**
 * 通知来源准入判定（2026-10-10 批次 28 / R3）：**纯函数**，规则集中在一处。
 *
 * 为什么不再用写死的包名白名单：白名单是编译期常量 ⇒ 名单外的银行 / 钱包**完全不建草稿**；而各应用商店的
 * 渠道包名会变、同一家银行的手机银行与信用卡常是两个包，用户也没法自助添加（要求用户手填包名又违背
 * 「通知栏自动记账」的初衷）。现在的准入由三条**自动**信号决定：
 *
 * 1. **内置候选**（`BillNotificationSources`）：常见来源仍直接可信——命中率最高、零成本；
 * 2. **安装清单归类**（S3）：应用名 / 包名命中金融关键词 ⇒ 可信，覆盖「名单外的银行」；
 * 3. **学习转正**（S2）：同一来源被**解析成账单**累计 [TRUST_THRESHOLD] 次 ⇒ 可信；
 *    若该来源还出现过「金融通道」信号（S4：通道 id / 标题命中金融词），阈值降为 1。
 *
 * 判定顺序即优先级：内置候选 > 安装清单归类 > 学习转正（先命中先可信）。
 */
object NotificationSourcePolicy {

    /** 学习转正阈值：同一来源累计「解析成账单」的次数 */
    const val TRUST_THRESHOLD = 2

    /** 一个来源当前的判定依据 */
    data class SourceStanding(
        val packageName: String,
        /** 应用展示名（声明 QUERY_ALL_PACKAGES 后能解析到真实名字）；取不到为 null */
        val label: String? = null,
        /** 命中内置候选名单 */
        val builtIn: Boolean = false,
        /** 累计被解析成账单的次数 */
        val parsedCount: Int = 0,
        /** 是否出现过「金融通道」信号（S4） */
        val strongSignal: Boolean = false,
        /** 应用名 / 包名命中金融关键词（S3） */
        val financeName: Boolean = false
    ) {
        /** 是否允许为它建草稿 */
        val trusted: Boolean
            get() = when {
                builtIn -> true
                financeName -> true
                parsedCount >= TRUST_THRESHOLD -> true
                parsedCount >= 1 && strongSignal -> true
                else -> false
            }
    }
}
