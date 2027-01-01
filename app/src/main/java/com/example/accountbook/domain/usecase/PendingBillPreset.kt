package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.Account

/**
 * 待确认账单的「账户 / 分类」预设（2026-10-17 批次 33 / D9；2026-11-11 批次 37 重做）。
 * **纯函数**，规则集中在本文件。
 *
 * 把草稿里原本「候选集第一个」的随便默认值，换成「有依据的默认值」。三条硬约束：
 * 1. **只读**：不写库、不碰余额；结果只写进草稿的 accountId / categoryId。
 * 2. **不覆盖**：只在新建草稿时调用；用户改过的值不会被这里改回去。
 * 3. **失败即降级**：命中不了返回 null，调用方退回原默认值或置空，绝不猜。
 *
 * 批次 37 的两处修订：
 * - 顺序改为「文案强证据 → 记忆 → 默认」——文案是这一笔自带的信息，比上一笔的历史更可信；
 *   此前实现是记忆优先，且 `pickAccount` 根本没有调用点（预设从未生效）。
 * - 文案匹配从「8 个词做 contains」换成「最长公共连续子串 + 停用词 + 门槛」，门槛取宁缺勿错。
 */
object PendingBillPreset {

    /** 预设来源：界面「依据」文案由它推导，**禁止界面侧另写一套判定**（否则依据会再次说谎） */
    enum class AccountSource { TEXT, MEMORY, DEFAULT }

    /** 预设结果：调用方只用 [account]；[basisText] 用于确认弹窗的「依据」 */
    data class AccountPreset(
        val account: Account?,
        val source: AccountSource,
        val fragment: String? = null
    ) {
        fun basisText(): String? = when {
            account == null -> null
            source == AccountSource.TEXT && !fragment.isNullOrEmpty() -> "账户：文案命中「" + fragment + "」"
            source == AccountSource.MEMORY -> "账户：上次用过"
            else -> "账户：默认"
        }
    }

    /**
     * 停用词：**按长度降序**剔除，避免「储蓄卡」先被「储蓄」切掉留下一个「卡」字。
     * 这些词是所有账户都可能出现的泛词，留着会让每个账户互相抢分；
     * 真正的区分信息（银行名、品牌名）不在表里——所以这不是词库。
     */
    private val STOPWORDS = listOf(
        "储蓄卡", "借记卡", "信用卡", "银行", "账户", "尾号", "余额", "支付", "储蓄", "卡"
    )

    /** 命中片段至少 2 个字：单字命中（「商」）在本项目里等于没有证据 */
    private const val MIN_FRAGMENT_LENGTH = 2

    /** 宁缺勿错：分数下限 */
    private const val MIN_SCORE = 0.4

    /** 宁缺勿错：第一名必须领先第二名这么多，否则视为并列、不预设 */
    private const val MIN_LEAD = 0.15

    /** 商户归一化：去掉金额 / 数字 / 标点并压缩空白，限长 40；没有字母汉字则视为无意义（返回 null） */
    fun normalizeMerchant(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(Regex("[0-9０-９，,.:：¥￥%]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(40)
        if (cleaned.isEmpty()) return null
        if (cleaned.none { it.isLetter() }) return null
        return cleaned
    }

    /**
     * 核心串：剔除停用词、空白、标点、数字，只留汉字 / 字母并转小写。
     * 长度 < [MIN_FRAGMENT_LENGTH] 的账户（名字本身就是「信用卡」这类泛词）不参与文本匹配。
     */
    fun accountCore(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var text: String = raw ?: return ""
        for (word in STOPWORDS) {
            if (text.contains(word)) text = text.replace(word, " ")
        }
        val builder = StringBuilder(text.length)
        for (ch in text) {
            if (ch.isLetter()) builder.append(ch.lowercaseChar())
        }
        return builder.toString()
    }

    /**
     * 账户预设：**文案强证据 → 同来源记忆 → 候选集第一个（默认）**。
     * 候选集由调用方先按 [AccountOrdering.selectableAccounts] 与隐藏集合过滤，本函数不再判可用性。
     */
    fun pickAccount(
        rawText: String,
        candidates: List<Account>,
        rememberedAccountId: Long?
    ): AccountPreset {
        matchAccountByText(rawText, candidates)?.let { match ->
            return AccountPreset(match.account, AccountSource.TEXT, match.fragment)
        }
        if (rememberedAccountId != null) {
            candidates.firstOrNull { it.id == rememberedAccountId }?.let {
                return AccountPreset(it, AccountSource.MEMORY)
            }
        }
        return AccountPreset(candidates.firstOrNull(), AccountSource.DEFAULT)
    }

    /** 分类预设：只认「同来源 + 同归一化商户」学到的那一个；null = 调用方退回原默认分类 */
    fun pickCategoryId(
        sourcePackage: String,
        normalizedMerchant: String?,
        memory: Map<String, Long>,
        availableCategoryIds: Set<Long>
    ): Long? {
        if (normalizedMerchant == null) return null
        val id = memory[com.example.accountbook.domain.model.BillPresetMemory.categoryKey(sourcePackage, normalizedMerchant)] ?: return null
        return id.takeIf { it in availableCategoryIds }
    }

    private data class TextMatch(
        val account: Account,
        val fragment: String,
        val score: Double,
        val textStart: Int,
        val order: Int
    )

    /**
     * 文案匹配：对每个候选算「文本核心 vs 账户核心」的最长公共连续子串，
     * 分数 = 子串长度 / 账户核心长度；再按 分数 → 片段长度 → 文本位置 → 候选顺序 排序，
     * 第一名必须达到 [MIN_SCORE] 且领先第二名 [MIN_LEAD]，否则返回 null（宁缺勿错）。
     */
    private fun matchAccountByText(rawText: String, candidates: List<Account>): TextMatch? {
        val textCore = accountCore(rawText)
        if (textCore.length < MIN_FRAGMENT_LENGTH || candidates.isEmpty()) return null
        val matches = ArrayList<TextMatch>(candidates.size)
        candidates.forEachIndexed { index, account ->
            val nameCore = accountCore(account.name)
            if (nameCore.length < MIN_FRAGMENT_LENGTH) return@forEachIndexed
            val run = longestCommonRun(textCore, nameCore) ?: return@forEachIndexed
            val score = run.length.toDouble() / nameCore.length
            if (score < MIN_SCORE) return@forEachIndexed
            matches += TextMatch(
                account = account,
                fragment = nameCore.substring(run.nameStart, run.nameStart + run.length),
                score = score,
                textStart = run.textStart,
                order = index
            )
        }
        if (matches.isEmpty()) return null
        matches.sortWith(
            compareByDescending<TextMatch> { it.score }
                .thenByDescending { it.fragment.length }
                .thenBy { it.textStart }
                .thenBy { it.order }
        )
        val best = matches[0]
        val second = matches.getOrNull(1)
        if (second != null && best.score - second.score < MIN_LEAD) return null
        return best
    }

    private data class CommonRun(val length: Int, val textStart: Int, val nameStart: Int)

    /**
     * 最长公共**连续**子串（不是子序列）：滚动数组 DP，O(n·m)。
     * 返回长度 ≥ [MIN_FRAGMENT_LENGTH] 的最佳片段及其在两侧的起点，找不到返回 null。
     */
    private fun longestCommonRun(text: String, name: String): CommonRun? {
        var previous = IntArray(name.length + 1)
        var current = IntArray(name.length + 1)
        var bestLength = 0
        var bestTextStart = 0
        var bestNameStart = 0
        for (i in 1..text.length) {
            val textChar = text[i - 1]
            for (j in 1..name.length) {
                current[j] = if (textChar == name[j - 1]) previous[j - 1] + 1 else 0
                if (current[j] > bestLength) {
                    bestLength = current[j]
                    bestTextStart = i - bestLength
                    bestNameStart = j - bestLength
                }
            }
            val swap = previous
            previous = current
            current = swap
            current.fill(0)
        }
        if (bestLength < MIN_FRAGMENT_LENGTH) return null
        return CommonRun(bestLength, bestTextStart, bestNameStart)
    }
}
