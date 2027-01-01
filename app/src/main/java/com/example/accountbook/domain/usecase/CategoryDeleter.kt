package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.repository.CategoryRepository
import com.example.accountbook.domain.repository.RecordRepository
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType

/** 批量/单个删除中「被拒绝的一项」及其原因（2026-09-11 排查修复：失败原因不再被丢弃） */
data class CategoryDeleteFailure(
    val category: Category,
    val reason: String
)

/**
 * 分类删除结果（2026-09-11 排查修复）。
 *
 * 旧实现的删除结果只有一句「文案」，UI 靠 `text.startsWith("已删除")` 猜成功，部分失败也被染成绿色；
 * 现在改为结构化结果：成功数 + 失败明细（分类 + 原因）+ 实际迁移目标名，
 * 由 UI 决定提示严重度（[hasFailure] → ERROR），文案拼装见 [summaryMessage]。
 *
 * @param migrationTargetNames 实际用作账单迁移目标的分类名（去重、按首次使用顺序），
 *   供提示「其账单已归入「其他收入」」——旧实现把「其他」写死在文案里，删收入分类时会谎报。
 */
data class CategoryDeleteResult(
    val deletedCount: Int,
    val failures: List<CategoryDeleteFailure> = emptyList(),
    val migrationTargetNames: List<String> = emptyList()
) {
    /** 有任一失败项（含被拒、写入异常） */
    val hasFailure: Boolean get() = failures.isNotEmpty()

    /** 失败明细文案：分类名（原因） */
    val failureText: String get() = failures.joinToString("、") { "${it.category.name}（${it.reason}）" }

    /** 失败项分类名（不含原因；旧文案格式用） */
    val failureNamesText: String get() = failures.joinToString("、") { it.category.name }

    /** 迁移目标文案：如「其他」「其他收入」 */
    val migrationText: String get() = migrationTargetNames.joinToString("、") { "「$it」" }

    /** 居中提示文案（纯函数，便于单测）：全成功按实际迁移目标拼接，有失败则带上原因 */
    fun summaryMessage(): String = when {
        deletedCount == 0 && !hasFailure -> "未删除任何分类"
        !hasFailure -> "已删除 $deletedCount 个分类，其账单已归入$migrationText"
        deletedCount == 0 -> "无法删除：$failureText"
        else -> "已删除 $deletedCount 个分类；无法删除：$failureText"
    }
}

/**
 * 分类删除：其下账单自动迁移到内置兜底分类（支出「其他」/ 收入「其他收入」），
 * 每种类型删除后**至少保留一个启用分类**（记一笔页只列启用分类，口径必须与它一致）。
 *
 * v5.2.0 起账单页（[com.example.accountbook.ui.bills.BillsViewModel]）、分类管理、设置页批量删除都走这里。
 *
 * 2026-09-11 排查修复（三条）：
 * 1. 迁移目标按**稳定语义**选：优先内置兜底分类「其他」/「其他收入」，都没有再取同类型
 *    `sortOrder` 最小的**已启用**分类 —— 旧实现固定找名为「其他」的分类，收入类型没有它，
 *    于是落空后取了排序最靠前的「工资」，用户删一个收入分类，账单被静默并进工资；
 * 2. 「至少保留一个」按**启用分类数**判定（旧口径含停用分类，可以把某类型的启用分类删光，
 *    导致该类型再也无法记账）；
 * 3. 迁移 + 删除在同一次 [TransactionRunner] 事务内完成，中途失败不留「账单挂到已删除分类」的脏数据；
 *    批量删除按单个分类各自独立事务，因此仍保留「部分成功」语义，失败项在结果里带原因回传。
 */
class CategoryDeleter(
    private val categoryRepository: CategoryRepository,
    private val recordRepository: RecordRepository,
    private val transactionRunner: TransactionRunner = DirectTransactionRunner
) {

    /**
     * 删除单个分类。
     * @return 错误信息；null 表示删除成功（账单已迁移）
     */
    suspend fun delete(category: Category, allCategories: List<Category>): String? {
        val result = deleteResult(category, allCategories)
        return if (result.deletedCount == 1) null else result.failures.firstOrNull()?.reason ?: "删除失败"
    }

    /** 单个分类删除的结构化结果（含实际迁移目标名，供 UI 拼提示文案） */
    suspend fun deleteResult(
        category: Category,
        allCategories: List<Category>
    ): CategoryDeleteResult = deleteManyResult(listOf(category), allCategories)

    /**
     * 批量删除（兼容旧调用点：账单页 `BillsViewModel` 仍按 `(成功数, 被拒项及原因)` 使用）。
     * 需要严重度/迁移目标名请用 [deleteManyResult]。
     */
    suspend fun deleteMany(
        targets: List<Category>,
        allCategories: List<Category>
    ): Pair<Int, List<Pair<Category, String>>> {
        val result = deleteManyResult(targets, allCategories)
        return result.deletedCount to result.failures.map { it.category to it.reason }
    }

    /**
     * 批量删除的结构化结果。
     *
     * 拒绝规则：按**启用**分类数判定，删除后该类型至少要剩 1 个启用分类
     * （停用分类可自由删除，因为它不参与记一笔的分类候选，也不占用保留配额）；
     * 迁移目标必须是**同类型、已启用、未被本批删除**的分类，选不出时拒绝删除。
     */
    suspend fun deleteManyResult(
        targets: List<Category>,
        allCategories: List<Category>,
        /** 用户显式选择的目标分类（删除前确认弹窗）：不为空时**所有**受影响账单都迁到它，不再走兜底推断 */
        explicitTarget: Category? = null
    ): CategoryDeleteResult {
        val toDelete = targets.distinctBy { it.id }
        if (toDelete.isEmpty()) return CategoryDeleteResult(deletedCount = 0)

        var deleted = 0
        val failures = mutableListOf<CategoryDeleteFailure>()
        val deletedIds = mutableSetOf<Long>()
        val migrationTargetNames = mutableListOf<String>()

        toDelete.groupBy { it.type }.forEach { (type, candidates) ->
            // 2026-09-11 排查修复：口径由「含停用的分类总数」改为「已启用分类数」——
            // 记一笔页只列启用分类，按旧口径可以把某类型的启用分类删光，该类型就再也记不了账
            var removableEnabled = (allCategories.count { it.type == type && it.enabled } - 1)
                .coerceAtLeast(0)
            for (category in candidates) {
                if (category.enabled) {
                    if (removableEnabled <= 0) {
                        failures += CategoryDeleteFailure(category, KEEP_ONE_ENABLED_MESSAGE)
                        continue
                    }
                    removableEnabled--
                }
                val target = explicitTarget ?: migrationTarget(category, deletedIds, allCategories)
                if (target == null) {
                    // 选不出目标时把刚预支的额度还回去，避免「这一项被拒、下一项误删」
                    if (category.enabled) removableEnabled++
                    failures += CategoryDeleteFailure(category, "无可迁移的目标分类")
                    continue
                }
                // 迁移 + 删除必须原子（2026-09-11 排查修复）：中途失败若只完成一半，
                // 账单会挂在已删除的分类上（分类筛选/统计都查不到它）
                runCatching {
                    transactionRunner.run {
                        recordRepository.migrateCategory(category.id, target.id)
                        categoryRepository.delete(category)
                    }
                }.onSuccess {
                    deletedIds += category.id
                    deleted++
                    if (target.name !in migrationTargetNames) migrationTargetNames += target.name
                }.onFailure { e ->
                    if (category.enabled) removableEnabled++
                    failures += CategoryDeleteFailure(category, "写入失败：${e.message ?: "未知错误"}")
                }
            }
        }
        return CategoryDeleteResult(deleted, failures, migrationTargetNames)
    }

    /**
     * 迁移目标：同类型、**已启用**、排除自身与本批已删除项。
     * 优先内置兜底分类（支出「其他」/ 收入「其他收入」），否则取 `sortOrder` 最小者。
     */
    private fun migrationTarget(
        category: Category,
        deletedIds: Set<Long>,
        allCategories: List<Category>
    ): Category? {
        val candidates = allCategories.filter {
            it.type == category.type && it.enabled && it.id != category.id && it.id !in deletedIds
        }
        val fallbackName = fallbackNameOf(category.type)
        return candidates.firstOrNull { it.name == fallbackName }
            ?: candidates.minWithOrNull(compareBy<Category>({ it.sortOrder }, { it.id }))
    }

    companion object {
        /**
         * 内置兜底分类名（与 `DefaultCategories.expenseDefaults` 的「其他」、
         * `incomeDefaults` 的「其他收入」保持一致；此处定义常量而不散落硬编码）。
         * 名称常量放在本文件是因为 `util/DefaultCategories.kt` 尚未把它们抽成常量。
         */
        const val EXPENSE_FALLBACK_NAME: String = "其他"
        const val INCOME_FALLBACK_NAME: String = "其他收入"

        /** 每种类型删除后至少要保留的启用分类被删光时的拒绝原因 */
        const val KEEP_ONE_ENABLED_MESSAGE: String = "每种类型至少保留一个启用分类"

        /** 类型 → 内置兜底分类名（GENERAL / TRANSFER 无内置兜底分类） */
        fun fallbackNameOf(type: CategoryType): String? = when (type) {
            CategoryType.EXPENSE -> EXPENSE_FALLBACK_NAME
            CategoryType.INCOME -> INCOME_FALLBACK_NAME
            CategoryType.GENERAL, CategoryType.TRANSFER -> null
        }
    }
}
