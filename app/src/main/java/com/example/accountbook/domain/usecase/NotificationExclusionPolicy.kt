package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.NotificationExclusion
import com.example.accountbook.domain.model.NotificationExclusionRule

/** 应用排除清单的结果：新的完整清单 + 本次新增条数 + 被重新启用的条数（2026-12-06 起不设上限、无跳过） */
data class ExclusionApplyResult(
    val rules: List<NotificationExclusionRule>,
    val added: Int,
    val reenabled: Int = 0
)

/**
 * 排除清单的判定与合并（2026-10-17 批次 29 / R1）：**纯函数**，规则集中在本文件。
 *
 * 判定口径（必须同时成立，宁可不排除也不能误排）：
 * 1. **来源包名相同**；
 * 2. 三种模板按优先级命中其一：
 *    ① **精确模板**（[NotificationExclusion.normalizeTemplate] 后完全一致，手动规则与旧规则走这条）；
 *    ② **学习特征**（[ExclusionFeatures] 抽出的关键词组合，每个词都出现即命中，2026-12-04 新增）；
 *    ③ **旧版学习规则的整段骨架**（2026-12-03 及更早学出来的规则，模板是骨架，保留兼容）；
 * 3. 该规则处于启用状态。
 *
 * 为什么不按「包名」单独排除：那会把该来源的**全部真实账单**一起屏蔽。
 * 为什么不按「相似度」过滤：银行动账模板彼此也很像，相似度放宽会误伤真实账单。
 * （2026-10-17 批次 32：原先还有一套「按模板相似度分组、供管理弹窗合并显示」的实现——
 *  groupRules / similarity / SIMILARITY_THRESHOLD；批次 31 把弹窗改成按**应用**合并后已无调用方，
 *  整段删除，不要再复活。）
 */
object NotificationExclusionPolicy {

    /** 动账信号词：出现任一即认为这条通知「可能是账单」，不再用营销特征做排除（W7） */
    private val BILL_SIGNAL_WORDS = listOf(
        "消费", "支出", "入账", "转入", "还款", "退款", "扣款", "付款", "收款",
        "交易金额", "余额"
    )

    /** 命中排除清单的规则；没有命中返回 null */
    fun match(
        rules: List<NotificationExclusionRule>,
        sourcePackage: String,
        rawText: String
    ): NotificationExclusionRule? {
        val template = NotificationExclusion.normalizeTemplate(rawText)
        if (template.isEmpty()) return null
        // ① 精确模板优先（手动规则与旧规则都走这条）
        rules.firstOrNull { rule ->
            rule.enabled && rule.sourcePackage == sourcePackage && rule.template == template
        }?.let { return it }
        // ② 学习特征：同包名 + 每个特征词都出现
        // W7（2026-12-06 brooks 审查）：银行动账短信常带「点击查看详情，退订回T」这类营销尾巴，
        // 若只按营销词共现就排除，会把同来源的真实消费一起排掉。正文出现动账信号时**不走特征匹配**，
        // 只保留精确模板匹配（①）；宁可多一条待确认，也不静默丢真账单。
        if (BILL_SIGNAL_WORDS.none { template.contains(it) }) {
            rules.firstOrNull { rule ->
                rule.enabled &&
                    rule.sourcePackage == sourcePackage &&
                    rule.origin == NotificationExclusion.ORIGIN_LEARNED &&
                    ExclusionFeatures.matches(rule.template, template)
            }?.let { return it }
        }
        // ③ 兼容 2026-12-03 及更早的学习规则：模板是整段骨架，必须用同一骨架化口径再比一次
        val skeleton = ExclusionLearner.skeleton(template)
        if (skeleton.isEmpty()) return null
        return rules.firstOrNull { rule ->
            rule.enabled &&
                rule.sourcePackage == sourcePackage &&
                rule.origin == NotificationExclusion.ORIGIN_LEARNED &&
                !ExclusionFeatures.isFeatureTemplate(rule.template) &&
                rule.template == skeleton
        }
    }

    /**
     * 把待确认弹窗里被「排除」的草稿落成规则（**纯函数**）：
     * - 同（来源 + 精确模板）已存在：**若被停用则重新启用**（2026-12-04 修：原来直接跳过，
     *   用户感知是「加不进去」，同一通知会继续出现在待确认里）；
     * - 已被某条启用的学习特征覆盖：跳过（再建一条手动规则没有额外收益）。
     */
    fun applyExcluded(
        existing: List<NotificationExclusionRule>,
        excluded: List<Pair<String, String>>,
        nowMillis: Long
    ): ExclusionApplyResult {
        val current = existing.toMutableList()
        var nextId = (current.maxOfOrNull { it.id } ?: 0L) + 1L
        var added = 0
        var reenabled = 0
        excluded.forEach { (sourcePackage, rawText) ->
            val template = NotificationExclusion.normalizeTemplate(rawText)
            if (template.isEmpty()) return@forEach
            val duplicateIndex = current.indexOfFirst {
                it.sourcePackage == sourcePackage && it.template == template
            }
            if (duplicateIndex >= 0) {
                val duplicate = current[duplicateIndex]
                if (!duplicate.enabled) {
                    current[duplicateIndex] = duplicate.copy(enabled = true)
                    reenabled++
                }
                return@forEach
            }
            val coveredByFeature = current.any { rule ->
                rule.enabled &&
                    rule.sourcePackage == sourcePackage &&
                    rule.origin == NotificationExclusion.ORIGIN_LEARNED &&
                    ExclusionFeatures.matches(rule.template, template)
            }
            if (coveredByFeature) return@forEach
            val rule = NotificationExclusion.makeRule(nextId, sourcePackage, rawText, nowMillis)
                ?: return@forEach
            current += rule
            nextId++
            added++
        }
        return ExclusionApplyResult(
            rules = current,
            added = added,
            reenabled = reenabled
        )
    }
}
