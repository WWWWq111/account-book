package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.NotificationExclusion

/**
 * 排除特征的抽取与匹配（2026-12-04，批次 39 补充）：**纯函数**，无 Android 依赖。
 *
 * 与 2026-12-03 的「整段模板去数字」不同，这里只抽**关键特征**，不复制证据原文：
 * - 非账单词（验证码 / 登录 / 安全验证…）：命中就说明这条通知不是账单；
 * - 营销与活动套话（优惠券 / 限时 / 领券 / 点击 / 退订…）：账单通知不会这么写；
 * - 结构特征：正文里带链接（绝大多数活动推广都带，银行动账通知不带）。
 *
 * 特征集 = 按词在原文出现的**先后顺序**取前 [MAX_FEATURES] 个，以 [SEPARATOR] 连接，
 * 模板形如 "feat:验证码"、"feat:优惠券+限时+点击"。顺序信息本身就是「前后文逻辑连接关系」的一部分：
 * 「优惠券 + 限时」与「限时 + 优惠券」不是同一个组合，学习与匹配都按同一顺序比较。
 *
 * 匹配口径：**同来源包名** + 特征集里**每个词都出现**（顺序不要求一致，避免 OCR / 排版换行导致漏排）。
 * 为什么不要求顺序一致：通知正文常有换行与前后缀差异，顺序放宽只会让召回更稳，不会扩大误排面
 * （词集合仍是同一批关键词，且必须同包名）。
 */
object ExclusionFeatures {

    /** 学习特征在规则模板里的前缀，用来和「整段骨架」的旧规则区分 */
    const val TEMPLATE_PREFIX = "feat:"

    /** 一条特征最多包含几个词：太多会把「优惠券 + 限时 + 点击 + 退订」这种偶发长组合当成特征 */
    const val MAX_FEATURES = 3

    /**
     * 学习特征至少要有几个词才参与学习/匹配（2026-12-06 发布前审查）。
     *
     * 单关键词（「优惠券」「登录」）在真实账单里也会出现，用它整包排除的风险就是**丢掉真账单**；
     * 两个以上关键词同时命中才足够区分「推广模板」，因此单关键词既不学习也不匹配（宁可不排除）。
     */
    const val MIN_MATCH_TOKENS = 2

    /** 特征之间的连接符 */
    const val SEPARATOR = "+"

    /** 结构特征：正文含链接 */
    const val LINK_FEATURE = "含链接"

    /** 非账单词：出现任一个，基本可以断定这条通知不是账目 */
    private val NON_BILL_TOKENS = listOf(
        "验证码", "校验码", "动态码", "动态密码", "安全验证", "登录", "密码", "解锁",
        "注册", "绑定", "升级提醒", "版本更新", "系统维护"
    )

    /** 营销 / 活动套话 */
    private val MARKETING_TOKENS = listOf(
        "优惠券", "领券", "满减", "立减", "折扣", "特惠", "限时", "秒杀", "抢购",
        "会员日", "专享", "红包", "抽奖", "邀请", "助力", "签到", "积分兑换",
        "点击查看", "点击领取", "点击参与", "退订", "下载app", "开通会员", "首单"
    )

    private val ALL_TOKENS = NON_BILL_TOKENS + MARKETING_TOKENS

    /**
     * 从一段通知文本里抽特征词（按出现顺序，去重后取前 [MAX_FEATURES] 个）。
     * 返回空列表 = 这段文本没有可用于排除的特征（不参与学习）。
     */
    fun extract(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val normalized = NotificationExclusion.normalizeTemplate(text)
        if (normalized.isBlank()) return emptyList()
        val lower = normalized.lowercase()
        val hits = mutableListOf<Pair<Int, String>>()
        ALL_TOKENS.forEach { token ->
            val index = lower.indexOf(token.lowercase())
            if (index >= 0) hits += index to token
        }
        val linkIndex = when {
            lower.contains("http") -> lower.indexOf("http")
            lower.contains("www.") -> lower.indexOf("www.")
            else -> -1
        }
        if (linkIndex >= 0) hits += linkIndex to LINK_FEATURE
        if (hits.isEmpty()) return emptyList()
        return hits.sortedBy { it.first }.map { it.second }.distinct().take(MAX_FEATURES)
    }

    /** 特征集 → 存储模板（feat:词1+词2） */
    fun templateOf(tokens: List<String>): String =
        TEMPLATE_PREFIX + tokens.filter { it.isNotBlank() }.joinToString(SEPARATOR)

    /** 存储模板 → 特征词；不是学习特征模板（旧版整段骨架 / 手动模板）一律返回空列表 */
    fun tokensOf(template: String): List<String> {
        if (!template.startsWith(TEMPLATE_PREFIX)) return emptyList()
        return template.removePrefix(TEMPLATE_PREFIX)
            .split(SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    /** 是否学习特征模板（旧版规则存的是整段骨架，需要走 legacy 匹配） */
    fun isFeatureTemplate(template: String): Boolean = template.startsWith(TEMPLATE_PREFIX)

    /** 学习特征模板 → 界面文案（词与词之间用 + 连接，不用整段原文） */
    fun labelOf(template: String): String {
        val tokens = tokensOf(template)
        return if (tokens.isEmpty()) "" else tokens.joinToString(" + ")
    }

    /**
     * 是否命中某条学习特征：模板必须是学习特征，且每个词都在（已归一化的）通知文本里出现。
     * 调用方负责先按包名过滤、并保证规则 enabled。
     */
    fun matches(template: String, normalizedText: String): Boolean {
        val tokens = tokensOf(template)
        // W1（2026-12-06 brooks 审查）：「含链接」是结构特征，正文里永远没有这四个字，
        // 不能像关键词那样 contains；它单独按「正文是否带链接」判定，且不计入最少词数。
        val wordTokens = tokens.filterNot { it == LINK_FEATURE }
        if (wordTokens.size < MIN_MATCH_TOKENS) return false
        val lower = normalizedText.lowercase()
        val linkMatches = LINK_FEATURE !in tokens ||
            lower.contains("http") || lower.contains("www.")
        return linkMatches && wordTokens.all { token -> lower.contains(token.lowercase()) }
    }
}
