package com.example.accountbook.domain.model

/**
 * 全局筛选条件（2026-10-17 批次 29 建立；**批次 32 从 ui/statistics 下沉到 domain**）。
 *
 * 为什么下沉：统计页的全局筛选与首页原先的「自定义统计项」范围过滤是**同一套决策**（账户 / 分类 /
 * 标签：同一维度内 OR、跨维度 AND，含不含信用账户）。模型原先住在 ui 包里，domain 不能反向依赖它，
 * 于是被抄了第二份 —— 改一次信用口径必须记得改两处，漏一处就出现两页对不上，正撞项目「口径全域一致」
 * 硬规则。现在只有这一个实现。
 *
 * 2026-11-27 批次 37 / B7：首页自定义统计项已退役（只留 5 个预设口径），但筛选仍由统计页使用，
 * 因此本模型继续保留在 domain。
 */
data class StatisticsFilter(
    val accountIds: Set<Long> = emptySet(),
    val categoryIds: Set<Long> = emptySet(),
    /** 标签维度：一笔账单只要**含有其中任一标签**即命中 */
    val tagIds: Set<Long> = emptySet(),
    val minAmountFen: Long? = null,
    val maxAmountFen: Long? = null,
    /** 是否把**信用账户**的支出算进来（统计页筛选固定 true；关闭时只看非信用账户） */
    val includeCredit: Boolean = true
) {
    val isEmpty: Boolean
        get() = accountIds.isEmpty() && categoryIds.isEmpty() && tagIds.isEmpty() &&
            minAmountFen == null && maxAmountFen == null

    /** 生效的维度个数（界面在筛选入口上显示，让「现在有筛选」可见） */
    val activeCount: Int
        get() = (if (accountIds.isNotEmpty()) 1 else 0) +
            (if (categoryIds.isNotEmpty()) 1 else 0) +
            (if (tagIds.isNotEmpty()) 1 else 0) +
            (if (minAmountFen != null || maxAmountFen != null) 1 else 0)
}

/**
 * 单条账单是否命中筛选（纯函数）：维度之间 AND，同一维度内 OR。
 *
 * @param tagLinks 账单 id → 标签 id：**必须由调用方传入**——`Record` 本身不持有标签，
 *   缺省空表表示「所有账单都没有标签」，因此**用了标签维度就必须传对**，否则会把全部账单筛掉。
 * @param creditAccountIds 信用账户 id 集合：只在 `includeCredit = false` 时参与判定（缺省空集 = 不排除）
 */
fun StatisticsFilter.matches(
    record: Record,
    tagLinks: Map<Long, List<Long>> = emptyMap(),
    creditAccountIds: Set<Long> = emptySet()
): Boolean {
    if (accountIds.isNotEmpty() && (record.accountId == null || record.accountId !in accountIds)) return false
    if (categoryIds.isNotEmpty() && record.categoryId !in categoryIds) return false
    if (tagIds.isNotEmpty() && tagLinks[record.id].orEmpty().none { it in tagIds }) return false
    if (!includeCredit && record.accountId != null && record.accountId in creditAccountIds) return false
    minAmountFen?.let { if (record.amount < it) return false }
    maxAmountFen?.let { if (record.amount > it) return false }
    return true
}
