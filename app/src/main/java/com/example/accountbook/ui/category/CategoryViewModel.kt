package com.example.accountbook.ui.category

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accountbook.AccountBookApp
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType
import com.example.accountbook.domain.usecase.CategoryDeleteFailure
import com.example.accountbook.domain.usecase.CategoryDeleteResult
import com.example.accountbook.domain.usecase.CategoryDeleter
import com.example.accountbook.util.ChangeSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CategoryUiState(
    val categories: List<Category> = emptyList(),
    val showEditor: Boolean = false,
    val editing: Category? = null,
    /** 新增分类时的目标类型（v5.1.0 起分类管理分支出/收入两区） */
    val editingType: CategoryType = CategoryType.EXPENSE
)

/**
 * 「编辑分类」弹窗的变更字段判定与提示文案（2026-09-11 需求，见 docs/archive/20260911-需求分析.md 第七节 D7）。
 *
 * 背景：此前编辑分类保存成功只会回一句固定模板「已保存分类」，与「改了哪个字段」无关；用户只改了颜色
 * 却看到「已保存分类」时无法确认改动是否真的落到了需要的地方。现在按实际差异生成文案
 * （「已更新分类颜色」「已更新分类名称与图标」…）；**完全没改时返回 null**，调用方据此不写库、
 * 不提示、直接关闭弹窗（用户确认的口径，与账单页 `RecordChangeSummary` 同一套）。
 *
 * 纯函数（无 Android 依赖，便于单测）。参与比较的字段 = 用户在 `CategoryEditorDialog` 里能改的字段：
 * **名称 / 图标 / 颜色 / 启用状态**。
 * - **类型不参与比较**：新增时可选类型、编辑时不允许改类型（既有规则），把类型纳入 diff 只会制造
 *   永远为空的比较维度；
 * - **名称按 trim 后比较**：落库写的是 `name.trim()`，用户多打一个尾部空格并没有改变分类名，
 *   按原文本比较会把「打开又保存」误判成修改；
 * - **颜色按字符串精确比较**：颜色只可能来自预设色板（`DefaultCategories.presetColors`），
 *   不做大小写/等值色归一化。
 *
 * ⚠️ 将来给编辑弹窗加字段（如排序、别名）时必须同步扩展 [categoryChanges] 与
 * `CategoryViewModelTest`：漏掉一个用户可改字段就会出现「确实改了却静默关闭、不落库」。
 */
object CategoryChangeSummary {

    /** 动作前缀（由 [ChangeSummary] 拼装成「已更新分类名称」等） */
    const val PREFIX = "已更新分类"

    // 参与比较的字段标签：声明顺序 = 文案里的排列优先级（名称 → 图标 → 颜色 → 启用状态）
    const val NAME = "名称"
    const val ICON = "图标"
    const val COLOR = "颜色"
    const val ENABLED = "启用状态"

    /** 相对基线 [before] 发生变化的字段标签；完全一致时返回空列表 = 未做任何修改 */
    fun categoryChanges(
        before: Category,
        name: String,
        icon: String,
        colorHex: String,
        enabled: Boolean
    ): List<String> = buildList {
        if (before.name != name.trim()) add(NAME)
        if (before.icon != icon) add(ICON)
        if (before.colorHex != colorHex) add(COLOR)
        if (before.enabled != enabled) add(ENABLED)
    }

    /**
     * 编辑保存的提示文案：
     * - 只改启用状态 → 「已停用分类」/「已启用分类」（直述用户做的事，比「已更新分类启用状态」更可读）；
     * - 1 项 → 「已更新分类名称」；2 项 → 「已更新分类名称与图标」；≥3 项 → 「已更新分类名称等 3 项」
     *   （多字段时启用状态按标签「启用状态」参与拼装，如「已更新分类名称与启用状态」）；
     * - 未做任何修改 → null。
     */
    fun message(
        before: Category,
        name: String,
        icon: String,
        colorHex: String,
        enabled: Boolean
    ): String? {
        val labels = categoryChanges(before, name, icon, colorHex, enabled)
        if (labels.isEmpty()) return null
        if (labels.size == 1 && labels[0] == ENABLED) {
            return if (enabled) "已启用分类" else "已停用分类"
        }
        return ChangeSummary.message(PREFIX, labels)
    }
}

class CategoryViewModel(
    private val categoryRepository: CategoryRepository,
    private val recordRepository: RecordRepository,
    private val categoryDeleter: CategoryDeleter
) : ViewModel() {

    private val _state = MutableStateFlow(CategoryUiState())
    val state: StateFlow<CategoryUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            categoryRepository.observeAll().collect { categories ->
                _state.update { it.copy(categories = categories) }
            }
        }
    }

    /** 新增分类：目标类型默认支出（v5.1.0 起支持收入分类） */
    fun addCategory(type: CategoryType = CategoryType.EXPENSE) {
        _state.update { it.copy(showEditor = true, editing = null, editingType = type) }
    }

    /** 新增分类时切换目标类型（编辑已有分类不允许改类型，避免其账单语义被改写） */
    fun setEditingType(type: CategoryType) {
        _state.update { if (it.editing == null) it.copy(editingType = type) else it }
    }

    fun editCategory(category: Category) {
        _state.update { it.copy(showEditor = true, editing = category) }
    }

    fun dismissEditor() {
        _state.update { it.copy(showEditor = false, editing = null) }
    }

    /**
     * 新增 / 编辑分类并保存（2026-09-10 起「启用 / 停用」也走这里落库，列表行不再放开关）。
     *
     * @param enabled 仅编辑已有分类时有效（新增默认启用）
     * @param onSaved 新加入的成功文案回调（2026-09-11 需求，见 docs/archive/20260911-需求分析.md 第七节 D7）：
     *   有改动保存成功 → 「已更新分类名称」等按实际改动生成的文案；新增分类 → 「已新增分类「X」」；
     *   **编辑时没有任何改动 → null**（此时不写库、不提示，弹窗已直接关闭）
     * @param onResult 回传错误文案，null 表示保存流程成功结束（有改动成功与无改动直接关闭都为 null）；
     *   校验失败时**不关闭**编辑弹窗，便于用户改回
     *
     * 三种结果的区分（两个回调各管一种通道，既有语义不变）：
     *
     * | 结果 | onResult（错误文案） | onSaved（成功文案） |
     * | --- | --- | --- |
     * | 校验 / 落库失败 / 分类已被删除 | 「名称不能为空」/「保存失败：…」/「该分类已被删除，请返回列表」等 | 不回调 |
     * | 有改动，保存成功 | null | 「已更新分类名称」等 |
     * | 无改动（未写库，直接关闭） | null | null |
     * | 新增分类成功 | null | 「已新增分类「X」」 |
     *
     * 2026-09-12 需求 B2-4（见 docs/20260912-需求提出-3.md）：编辑分支在写库前先 `getById` 复核存在性，
     * 分类已被删除时提示「该分类已被删除，请返回列表」、**不写库**、保持弹窗打开
     * （与 `RecordViewModel.save` 的 `recordStillExists` 一致）。
     *
     * `onSaved` 声明在 `onResult` **之前**：既有调用点用的是尾随 lambda（绑定最后一个参数 = 错误回调），
     * 追加到参数表末尾会让既有调用点静默改绑到成功回调上。
     *
     * 2026-09-11 排查修复：落库失败（`runCatching`）不再把异常抛进 `viewModelScope`（会直接崩应用），
     * 而是按「保存失败：原因」回传给弹窗就地展示。
     */
    fun saveCategory(
        name: String,
        icon: String,
        colorHex: String,
        enabled: Boolean? = null,
        onSaved: (String?) -> Unit = {},
        onResult: (String?) -> Unit = {}
    ) {
        if (name.isBlank()) {
            onResult("分类名称不能为空")
            return
        }
        viewModelScope.launch {
            val editing = _state.value.editing
            // 编辑时以「实际要写入的值」为比较对象；新增没有基线（enabled 参数被忽略，落库默认启用）
            val targetEnabled = enabled ?: editing?.enabled ?: true
            val successMessage = editing?.let {
                CategoryChangeSummary.message(it, name, icon, colorHex, targetEnabled)
            }
            if (editing != null) {
                // 2026-09-12 需求 B2-4（见 docs/20260912-需求提出-3.md）：写库前的**存在性复核**。
                // 分类可能在弹窗打开期间被别处删掉（分类页删除 / 批量删除），此时 update 命中 0 行且不报错，
                // 旧实现会弹出「已更新分类名称」但库里什么都没变——正属「禁止静默失败」硬规则的反例。
                // 与 `RecordViewModel.save` 的 `recordStillExists` 同一做法（查询本身失败按「仍存在」处理，交由写库路径兜底）。
                //
                // **复核必须排在「未修改早退」之前**（2026-09-12 裁决）：分类已被删除且名称没改时，
                // 早退分支会走 `onSaved(null)` 把弹窗关掉，与「失败只走 onResult、onSaved 不回调」的既定语义冲突，
                // 用户也拿不到任何提示（点了保存、弹窗关了、分类其实早已不在）。
                val stillExists = runCatching { categoryRepository.getById(editing.id) != null }
                    .getOrDefault(true)
                if (!stillExists) {
                    onResult("该分类已被删除，请返回列表")
                    return@launch
                }
            }
            // 未修改判定（2026-09-11 需求）：编辑时没有任何字段变化 → 不写库、不提示、直接关闭弹窗
            if (editing != null && successMessage == null) {
                dismissEditor()
                onResult(null)
                onSaved(null)
                return@launch
            }
            if (editing != null) {
                // 停用校验：每种类型至少保留一个启用分类（仅在「由启用改为停用」时可能触发）
                if (!targetEnabled && editing.enabled) {
                    val enabledCount = _state.value.categories.count { it.type == editing.type && it.enabled }
                    if (enabledCount <= 1) {
                        onResult("每种类型至少保留一个分类")
                        return@launch
                    }
                }
            }
            // 同名分类前置检查（2026-09-18 用户决策：唯一索引 + 迁移为硬保证，这里只是 UX 层）：
            // 口径与 `index_categories_type_name` 完全一致——同 type + 同 name（名称 trim 后落库）、
            // 停用分类同样占用名字、编辑时排除自身；命中就就地提示，不做「先写库再看报错」。
            val targetTypeForCheck = editing?.type ?: _state.value.editingType
            val duplicateCount = runCatching {
                categoryRepository.countByName(targetTypeForCheck.name, name.trim(), editing?.id ?: 0L)
            }.getOrDefault(0L)
            if (duplicateCount > 0L) {
                onResult(duplicateCategoryMessage(name.trim()))
                return@launch
            }
            val failure = runCatching {
                if (editing != null) {
                    categoryRepository.update(
                        editing.copy(
                            name = name.trim(),
                            icon = icon,
                            colorHex = colorHex,
                            enabled = targetEnabled
                        )
                    )
                } else {
                    val targetType = _state.value.editingType
                    val maxOrder = _state.value.categories
                        .filter { it.type == targetType }
                        .maxOfOrNull { it.sortOrder } ?: 0
                    categoryRepository.insert(
                        Category(
                            name = name.trim(),
                            icon = icon,
                            colorHex = colorHex,
                            type = targetType,
                            sortOrder = maxOrder + 10
                        )
                    )
                }
            }.exceptionOrNull()
            if (failure != null) {
                // 落库失败保持弹窗打开，错误就地显示
                onResult(categorySaveFailureMessage(failure, name.trim()))
                return@launch
            }
            dismissEditor()
            onResult(null)
            // 新增没有基线（必然有变化），沿用既有文案「已新增分类「X」」，名称取实际落库的 trim 值
            onSaved(successMessage ?: "已新增分类「${name.trim()}」")
        }
    }

    /**
     * 删除分类：其下账单自动迁移到内置兜底分类（支出「其他」/ 收入「其他收入」），
     * 每种类型删除后至少保留一个**启用**分类。
     *
     * 2026-09-11 排查修复：回传结构化结果（成功数 + 失败原因 + 实际迁移目标名），
     * 旧签名只回 `(Boolean, String?)`，UI 只能把迁移目标写死在文案里（删收入分类时谎报「其他」）。
     * 失败（含落库异常）统一进 failures，不再抛给 `viewModelScope`。
     */
    fun deleteCategory(category: Category, onResult: (CategoryDeleteResult) -> Unit) {
        viewModelScope.launch {
            onResult(deleteResultOf(listOf(category)) { categoryDeleter.deleteResult(category, it) })
        }
    }

    /**
     * 批量删除分类：返回结构化结果，由 UI 决定提示严重度（有失败 → ERROR）与文案（[CategoryDeleteResult.summaryMessage]）。
     *
     * 2026-09-11 排查修复：旧实现只回一句文案，`CategoryScreen` 靠 `startsWith("已删除")` 判成功，
     * 于是「部分失败」也被染成绿色，且失败只列分类名、丢掉原因。
     */
    /**
     * 删除前准备（2026-09-11 用户提出）：统计待删分类下还有多少条账单、并给出可选的迁移目标分类。
     * UI 据此决定「直接删除」还是「先弹确认让用户选迁移目标」。
     *
     * @param onReady (受影响账单条数, 待删分类名, 候选目标分类)
     */
    fun prepareDelete(ids: List<Long>, onReady: (Int, List<String>, List<Category>) -> Unit) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val all = _state.value.categories
            val targets = all.filter { it.id in ids }
            val affected = targets.sumOf { recordRepository.countByCategory(it.id) }.toInt()
            // 候选：同类型、已启用、且不在本次删除名单里（迁移目标必须能继续用）
            val candidates = candidatesFor(targets, all)
            onReady(affected, targets.map { it.name }, candidates)
        }
    }

    /** 候选迁移目标：同类型 + 已启用 + 未被本次删除（多处复用，单独抽函数便于单测） */
    fun candidatesFor(targets: List<Category>, all: List<Category>): List<Category> {
        val type = targets.firstOrNull()?.type ?: return emptyList()
        val deleting = targets.map { it.id }.toSet()
        return all.filter { it.type == type && it.enabled && it.id !in deleting }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
    }

    /** 按用户选定的目标分类删除（受影响账单全部迁到它） */
    fun deleteCategoriesWithTarget(ids: List<Long>, target: Category, onResult: (CategoryDeleteResult) -> Unit) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val targets = _state.value.categories.filter { it.id in ids }
            onResult(deleteResultOf(targets) { categoryDeleter.deleteManyResult(targets, it, target) })
        }
    }

    fun deleteCategoriesDetailed(ids: List<Long>, onResult: (CategoryDeleteResult) -> Unit) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val targets = _state.value.categories.filter { it.id in ids }
            onResult(deleteResultOf(targets) { categoryDeleter.deleteManyResult(targets, it) })
        }
    }


    /**
     * 拖动排序（v5.1.0 起取代上下箭头）：按最终顺序把同类型分类的 sortOrder 归一化为 (i+1)*10，
     * 单次批量写库；顺序未变化的行不落库。
     *
     * 2026-09-11 排查修复：落库失败不再静默（旧实现无 try-catch，列表已停在新顺序但库里没变），
     * 失败经 [onResult] 回传错误文案，成功回传 null。
     */
    fun reorderCategories(
        type: CategoryType,
        orderedIds: List<Long>,
        onResult: (String?) -> Unit = {}
    ) {
        if (orderedIds.size <= 1) return
        viewModelScope.launch {
            val byId = _state.value.categories.associateBy { it.id }
            val updates = orderedIds.mapIndexedNotNull { index, id ->
                val category = byId[id] ?: return@mapIndexedNotNull null
                if (category.type != type) return@mapIndexedNotNull null
                val newOrder = (index + 1) * 10
                if (category.sortOrder == newOrder) null else category.copy(sortOrder = newOrder)
            }
            val failure = runCatching { categoryRepository.updateAll(updates) }.exceptionOrNull()
            onResult(failure?.let { "排序保存失败：${it.message ?: "未知错误"}" })
        }
    }

    /**
     * 统一兜底：把 usecase 的落库异常转成结构化失败项（不抛给 `viewModelScope`），
     * 并允许 usecase 拿到「当前全量分类」做迁移目标与配额判定。
     */
    private suspend fun deleteResultOf(
        targets: List<Category>,
        block: suspend (List<Category>) -> CategoryDeleteResult
    ): CategoryDeleteResult {
        val all = _state.value.categories
        return runCatching { block(all) }.getOrElse { e ->
            CategoryDeleteResult(
                deletedCount = 0,
                failures = targets.map {
                    CategoryDeleteFailure(it, "删除失败：${e.message ?: "未知错误"}")
                }
            )
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AccountBookApp
                CategoryViewModel(
                    categoryRepository = app.container.categoryRepository,
                    recordRepository = app.container.recordRepository,
                    categoryDeleter = app.container.categoryDeleter
                )
            }
        }
    }
}
