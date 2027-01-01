package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.NotificationExclusion
import com.example.accountbook.domain.model.NotificationExclusionRule

/** 一次学习的结果：[rules] 是学习后的完整清单；[error] 非空 = 这次学习被拒绝（清单原样返回） */
data class ExclusionLearnResult(
    val rules: List<NotificationExclusionRule>,
    val addedCount: Int = 0,
    val coveredPackages: Int = 0,
    val error: String? = null
)

/**
 * 排除清单的「学习」（2026-12-03 批次 39 / R2，2026-12-04 重做特征模型）：**纯函数**，无 Android 依赖。
 *
 * 口径（docs/20261201-需求分析.md §11.3）：
 * 1. **证据** = 现有规则的 [NotificationExclusionRule.sampleText]（≤40 字）与模板；
 *    **特征** = [ExclusionFeatures] 抽出的关键词组合（不是整段原文，见该类注释）；
 * 2. 同一（包名 + 特征组合）被 **≥ [MIN_EVIDENCE] 条不同规则**支持才产出；
 *    **手动规则也参与学习**（用户手动排除本身就是一条很强的证据，不再只从学习规则里学）；
 * 3. 已有同包名 + 同特征组合的学习规则 → 跳过（幂等；用户取消勾选后也不会被自动学习重新勾上）；
 * 4. **不设条数上限**（2026-12-06 重构）：规则按行存进独立 Room 库，监听服务只查本包名的行，
 *    条数不再影响判定成本；同一（包名 + 特征）由唯一索引保证只有一条，学习天然幂等；
 * 5. **证据压缩**：特征学成后清空参与学习的证据规则里的 [NotificationExclusionRule.sampleText] 正文，
 *    保留来源 + 归一化模板 + 勾选状态（模板本身就是全文，仍可重新抽取同一组关键词，可解释、可重学）。
 *
 * 隐私：只读本机已有的 ≤40 字证据与模板，**不联网**。
 */
object ExclusionLearner {

    /** 产出特征所需的最少证据条数（沿用 D3 = 2：1 条只能算巧合） */
    const val MIN_EVIDENCE = 2

    /** 链接（含短链）——不同活动链接不同，留着会让骨架永远匹配不上 */
    private val URL_REGEX = Regex("""(https?://|www\.)\S+""", RegexOption.IGNORE_CASE)

    /** 日期 / 时间 / 纯分隔符残留（数字已被归一化成 #） */
    private val DATE_LIKE_REGEX = Regex("""[#\-/.：:年月日时分秒]+""")

    /** 纯符号与空白 */
    private val SYMBOL_REGEX = Regex("""[\s\p{Punct}，。、！？：；“”‘’（）【】《》…·~￥¥$]+""")

    /** 营销 / 交互套话：这些词每家每户每天都变，不能进特征 */
    private val MARKETING_WORDS = listOf(
        "限时", "立减", "领券", "优惠券", "点击", "退订", "回复", "抽奖", "红包",
        "活动", "详情", "立即", "查看", "领取", "参与", "专享", "特惠", "折扣",
        "恭喜", "尊敬的用户", "温馨提示", "通知", "提醒"
    )

    /**
     * 骨架化（**纯函数**，2026-12-04 起只用于兼容旧版学习规则）：在 [NotificationExclusion.normalizeTemplate] 的基础上，
     * 再去掉链接、日期时间、符号与营销词，最后压缩空白并限长。
     *
     * 返回空字符串 = 这条证据没有可用内容（不参与学习）。
     */
    fun skeleton(template: String): String {
        if (template.isBlank()) return ""
        var text = URL_REGEX.replace(template, " ")
        text = DATE_LIKE_REGEX.replace(text, " ")
        MARKETING_WORDS.forEach { word -> text = text.replace(word, " ") }
        text = SYMBOL_REGEX.replace(text, " ").replace(Regex("\\s+"), " ").trim()
        return text.take(NotificationExclusion.TEMPLATE_MAX_CHARS)
    }

    /** 特征的界面文案：学习特征渲染成「词 + 词」，旧版整段骨架保留原样（供旧规则展示） */
    fun featureLabel(template: String): String {
        val feature = ExclusionFeatures.labelOf(template)
        if (feature.isNotEmpty()) return feature
        val readable = template.replace("#", "…").replace(Regex("\\s+"), " ").trim()
        return readable.ifEmpty { "（无文字特征）" }
    }

    /**
     * 学习：从现有规则（手动 + 学习）里跑一遍，返回学习后的清单。
     *
     * @param existing 当前清单（草稿或已保存的都行；本函数不改它）
     * @param nowMillis 学习时间，写入 learnedAtMillis
     */
    fun learn(existing: List<NotificationExclusionRule>, nowMillis: Long): ExclusionLearnResult {
        if (existing.isEmpty()) return ExclusionLearnResult(existing)

        // 已有学习规则覆盖的特征组合（无论启用与否）都不再产出：
        // 用户取消勾选表示「不要这条」，自动学习不许把它悄悄勾回来。
        val learnedTemplates = existing
            .filter { it.origin == NotificationExclusion.ORIGIN_LEARNED }
            .mapTo(mutableSetOf()) { it.template }

        // 证据按（包名 + 特征组合）分组：同一组合至少 MIN_EVIDENCE 条不同规则才算学到。
        // 手动规则也进分组——它们是最可信的证据来源。
        val groups = LinkedHashMap<Pair<String, String>, MutableList<NotificationExclusionRule>>()
        existing.forEach { rule ->
            val tokens = ExclusionFeatures.extract(rule.sampleText + " " + rule.template)
            // 单关键词太宽（「优惠券」「登录」在真账单里也会出现），不学习也不匹配
            if (tokens.size < ExclusionFeatures.MIN_MATCH_TOKENS) return@forEach
            val template = ExclusionFeatures.templateOf(tokens)
            if (template in learnedTemplates) return@forEach
            groups.getOrPut(rule.sourcePackage to template) { mutableListOf() }.add(rule)
        }

        val merged = existing.toMutableList()
        var nextId = (existing.maxOfOrNull { it.id } ?: 0L) + 1L
        var added = 0
        val covered = mutableSetOf<String>()
        groups.forEach { (key, evidence) ->
            if (evidence.size < MIN_EVIDENCE) return@forEach
            val (sourcePackage, template) = key
            if (merged.any { it.sourcePackage == sourcePackage && it.template == template }) return@forEach
            val sample = evidence.first()
            merged += NotificationExclusionRule(
                id = nextId++,
                sourcePackage = sourcePackage,
                template = template,
                sampleText = sample.sampleText.ifBlank { sample.template },
                enabled = true,
                createdAtMillis = nowMillis,
                origin = NotificationExclusion.ORIGIN_LEARNED,
                learnedAtMillis = nowMillis
            )
            added++
            covered += sourcePackage
            // 2026-12-06 证据压缩：清掉参与本次学习的手动规则里的 sampleText 正文。
            // 规则本身、归一化模板、勾选状态全部保留——「由 N 条排除规则合并」与重新学习都还成立，
            // 但不再留 40 字通知正文（更符合「通知原文只存本机、尽量少留」的口径）。
            val evidenceIds = evidence.mapTo(mutableSetOf()) { it.id }
            for (index in merged.indices) {
                val rule = merged[index]
                if (rule.id in evidenceIds && rule.origin == NotificationExclusion.ORIGIN_MANUAL && rule.sampleText.isNotEmpty()) {
                    merged[index] = rule.copy(sampleText = "")
                }
            }
        }

        if (added == 0) return ExclusionLearnResult(existing)
        return ExclusionLearnResult(
            rules = merged.sortedBy { it.id },
            addedCount = added,
            coveredPackages = covered.size
        )
    }
}
