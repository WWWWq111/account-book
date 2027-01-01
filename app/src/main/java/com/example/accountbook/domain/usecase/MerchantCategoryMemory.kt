package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import java.time.Instant

/**
 * 商家 → 分类记忆（2026-11-27 批次 37 / A2）。
 *
 * 目的：常去的商家每次都挑同一个分类很烦。这里从**历史账单的备注**里学「这个备注通常记在哪个分类」，
 * 记账页只把它作为**建议**展示，用户点「采用」才真正选中分类——**绝不静默套用**，
 * 也不写 records、不改任何金额（纯只读派生）。
 *
 * 规则（口径写死在注释里，改口径必须同步改这里与测试的替代验收）：
 * - 只匹配**同一记账类型**（支出的历史不会给收入分类做建议）；
 * - 备注先 trim + 合并连续空白，再**忽略大小写**比较（"STARBUCKS" 与 "starbucks" 算同一商家）；
 * - 备注去空白后少于 [MIN_MERCHANT_LENGTH] 个字不作建议（"a" / "1" 这类没有辨识度）；
 * - 只在**当前类型可选的分类**里选（已删除 / 停用 / 类型不匹配的分类候选直接排除）；
 * - 多分类并存时取出现次数最多的一次；次数相同取**最近**一次；仍相同取分类 id 小的（结果确定，不随列表顺序变）。
 *
 * 转账账单不参与（转账没有「商家」概念，且分类固定为内置转账分类）。
 */
object MerchantCategoryMemory {

    /** 备注去空白后的最小长度：单字无法当作商家名 */
    const val MIN_MERCHANT_LENGTH = 2

    /**
     * 一条分类建议。
     *
     * @param merchant 备注原文（trim + 空白合并后），用于展示「上次「星巴克」记在…」
     * @param categoryId / categoryName 建议的分类
     * @param count 该备注在历史里被记到这个分类的次数
     */
    data class Suggestion(
        val merchant: String,
        val categoryId: Long,
        val categoryName: String,
        val count: Int
    )

    /** 备注归一化：trim + 连续空白合并成单个空格；不足 [MIN_MERCHANT_LENGTH] 返回 null */
    fun normalizeMerchant(remark: String?): String? {
        val collapsed = remark
            ?.trim()
            ?.replace(WHITESPACE, " ")
            ?.trim()
            .orEmpty()
        return if (collapsed.length < MIN_MERCHANT_LENGTH) null else collapsed
    }

    /**
     * 历史账单的**商家索引**（2026-12-06 性能整改）。
     *
     * 之前每次备注输入都把全表逐条 normalize + 比较，记录一多输入就卡；现在进页面时把历史按
     * 「归一化备注（小写）」分组一次，之后每次输入只取同一商家的小列表。
     * 索引只在内存里，不落库、不进备份；历史账单在记账页生命周期内不变，因此构建一次即可。
     */
    class Index internal constructor(
        /** key = 归一化商家名小写；只含非转账、且备注足够长的账单 */
        internal val byMerchant: Map<String, List<Record>>
    )

    /** 构建索引：遍历一次历史账单，不做任何逐条正则匹配（归一化只在建索引时各做一次） */
    fun buildIndex(records: List<Record>): Index {
        val map = HashMap<String, MutableList<Record>>()
        records.forEach { record ->
            if (record.type == RecordType.TRANSFER) return@forEach
            val key = normalizeMerchant(record.remark)?.lowercase() ?: return@forEach
            map.getOrPut(key) { ArrayList() }.add(record)
        }
        return Index(map)
    }

    /**
     * 给出建议；没有可依据的历史返回 null（调用方据此不渲染建议行）。
     *
     * @param remark 当前备注输入
     * @param index 进入记账页时用 [buildIndex] 建好的商家索引
     * @param type 当前记账类型
     * @param allowedCategories 当前类型下**可选**的分类（界面里展示的那一批）
     * @param excludeRecordId 正在编辑的账单 id：不把自己算进历史（否则「建议」只是复述当前值）
     */
    fun suggest(
        remark: String?,
        index: Index,
        type: RecordType,
        allowedCategories: List<Category>,
        excludeRecordId: Long? = null
    ): Suggestion? {
        if (type == RecordType.TRANSFER) return null
        val merchant = normalizeMerchant(remark) ?: return null
        if (allowedCategories.isEmpty()) return null
        val allowedById = allowedCategories.associateBy { it.id }
        val merchantKey = merchant.lowercase()
        // 只取同一商家的历史（通常个位数），再按当前类型 / 可选分类 / 自身排除过滤
        val matched = index.byMerchant[merchantKey].orEmpty().filter { record ->
            record.type == type &&
                record.id != excludeRecordId &&
                record.categoryId in allowedById
        }
        if (matched.isEmpty()) return null
        val chosen = matched
            .groupBy { it.categoryId }
            .map { (categoryId, list) ->
                Triple(categoryId, list.size, list.maxOf { it.recordTime })
            }
            .sortedWith(
                compareByDescending<Triple<Long, Int, Instant>> { it.second }
                    .thenByDescending { it.third }
                    .thenBy { it.first }
            )
            .first()
        val category = allowedById.getValue(chosen.first)
        return Suggestion(
            merchant = merchant,
            categoryId = category.id,
            categoryName = category.name,
            count = chosen.second
        )
    }

    private val WHITESPACE = Regex("\\s+")
}
