package com.example.accountbook.ui.category

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.BatchDeleteCategoryDialog
import com.example.accountbook.ui.components.CategoryMigrationDialog
import com.example.accountbook.ui.components.DeleteCategoryConfirmDialog
import com.example.accountbook.ui.components.CategoryIcon
import com.example.accountbook.ui.components.ColorPaletteRow
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.IconCellSelectedStyle
import com.example.accountbook.ui.components.IconChoiceGrid
import com.example.accountbook.ui.components.IconGridLayout
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.ScrollToTopButton
import com.example.accountbook.ui.components.rememberScrollToTopVisible
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.categoryEditorIconDefaults
import com.example.accountbook.ui.components.categoryIconChoices
import com.example.accountbook.ui.components.categoryImageVector
import com.example.accountbook.ui.components.parseHexColor
import com.example.accountbook.ui.components.reorderableItem
import com.example.accountbook.ui.components.rememberReorderableList
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.ui.components.clearInputTrailingIcon
import com.example.accountbook.util.DefaultCategories
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CategoryScreen(
    container: AppContainer,
    onBack: () -> Unit,
    preferredType: CategoryType = CategoryType.EXPENSE
) {
    val viewModel: CategoryViewModel = viewModel(factory = CategoryViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toast = LocalAppToast.current
    var batchDeleteType by remember { mutableStateOf<CategoryType?>(null) }
    /** 分类编辑弹窗内的保存失败提示（弹窗外提示会被对话框挡住，见 [DialogErrorText]） */
    var editorError by remember { mutableStateOf<String?>(null) }
    /**
     * 待确认的删除（2026-09-11 用户提出）：待删分类下还有账单时，先让用户选迁移目标分类。
     * 此前是静默迁移到「其他 / 其他收入」，一旦兜底分类被改名或删除就会落到「排序最前的分类」。
     */
    // 无账单的分类此前是直接删除、没有任何提醒（2026-09-18 用户要求补上确认）
    var pendingDeleteConfirm by remember { mutableStateOf<Category?>(null) }
    var pendingMigration by remember {
        mutableStateOf<Pair<List<Long>, Triple<Int, List<String>, List<Category>>>?>(null)
    }

    // 返回顶部（2026-09-13 需求）：滚动状态在 Box 之上声明，供列表与悬浮按钮共用；
    // 按钮位于「新增分类」FAB 正上方（不改动 FAB 位置）
    val listState = rememberLazyListState()
    // 分类行约 4 行一屏，滚过约一屏即出现
    val showScrollToTop by rememberScrollToTopVisible(listState, thresholdItems = 3)
    val scrollScope = rememberCoroutineScope()
    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("分类管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )

            // 分区顺序：优先展示进入时的收/支类型（记一笔页选收入 → 收入分类在前）
            val sectionTypes = remember(preferredType) {
                if (preferredType == CategoryType.INCOME) {
                    listOf(CategoryType.INCOME, CategoryType.EXPENSE)
                } else {
                    listOf(CategoryType.EXPENSE, CategoryType.INCOME)
                }
            }
            // 两个分区各一份拖动状态（必须在 composable 上下文创建，不能在 LazyColumn 的 scope 里）
            val expenseCategories = remember(state.categories) {
                state.categories.filter { it.type == CategoryType.EXPENSE }
            }
            val incomeCategories = remember(state.categories) {
                state.categories.filter { it.type == CategoryType.INCOME }
            }
            val expenseReorder = rememberReorderableList(
                items = expenseCategories,
                keyOf = { it.id },
                listState = listState
            ) { ordered ->
                viewModel.reorderCategories(CategoryType.EXPENSE, ordered.map { it.id }) { error ->
                    // 2026-09-11 排查修复：排序落库失败不再静默（列表已停在新顺序，库里其实没变）
                    error?.let { message -> toast?.showOrIgnore(message, ToastSeverity.ERROR) }
                }
            }
            val incomeReorder = rememberReorderableList(
                items = incomeCategories,
                keyOf = { it.id },
                listState = listState
            ) { ordered ->
                viewModel.reorderCategories(CategoryType.INCOME, ordered.map { it.id }) { error ->
                    error?.let { message -> toast?.showOrIgnore(message, ToastSeverity.ERROR) }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // 底部留白 ≥ 悬浮按钮带（84–124dp）+ 间距，避免最后一行分类被按钮压住
                contentPadding = PaddingValues(bottom = 140.dp)
            ) {
                // v5.1.0 起分类按收支分两区：各自带批量删除入口，拖动排序统一走通用组件 reorderableItem；
                // 2026-09-10 起分区顺序跟随进入时的收/支选择（从「记一笔」选收入进来时，收入分类排在前）
                sectionTypes.forEach { sectionType ->
                    val reorderState =
                        if (sectionType == CategoryType.EXPENSE) expenseReorder else incomeReorder

                    item(key = "header_$sectionType") {
                        CategorySectionHeader(
                            title = if (sectionType == CategoryType.EXPENSE) "支出分类" else "收入分类"
                        ) { batchDeleteType = sectionType }
                    }

                    items(reorderState.preview, key = { it.id }) { category ->
                        val dragging = reorderState.isDragging(category.id)
                        CategoryRow(
                            category = category,
                            modifier = (if (dragging) Modifier else Modifier.animateItem())
                                .reorderableItem(state = reorderState, item = category),
                            onEdit = { viewModel.editCategory(it) },
                            onDelete = { target ->
                                viewModel.prepareDelete(listOf(target.id)) { affected, names, candidates ->
                                    if (affected > 0) {
                                        // 其下还有账单 → 先让用户选择归入哪个现有分类
                                        pendingMigration = listOf(target.id) to Triple(affected, names, candidates)
                                    } else {
                                        // 无账单：先弹确认，确认后再删（2026-09-18 用户要求）
                                        pendingDeleteConfirm = target
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        ScrollToTopButton(
            visible = showScrollToTop,
            onClick = { scrollScope.launch { listState.animateScrollToItem(0) } },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 84.dp)
        )

        FloatingActionButton(
            onClick = { viewModel.addCategory(preferredType) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = "新增分类")
        }
    }

    if (state.showEditor) {
        CategoryEditorDialog(
            editing = state.editing,
            creatingType = state.editingType,
            errorText = editorError,
            onTypeChange = viewModel::setEditingType,
            onDismiss = { editorError = null; viewModel.dismissEditor() },
            onSave = { name, icon, color, enabled ->
                viewModel.saveCategory(
                    name = name,
                    icon = icon,
                    colorHex = color,
                    enabled = enabled,
                    // 2026-09-11 需求（见 docs/archive/20260911-需求分析.md 第七节 D7）：成功文案由 ViewModel 按
                    // 「实际改动的字段」生成——「已更新分类名称」「已更新分类名称与图标」「已停用分类」
                    // 「已更新分类名称等 3 项」；新增仍是「已新增分类「X」」。
                    // message 为 null = 编辑时没有任何修改 → 不写库、不提示，弹窗已由 ViewModel 直接关闭。
                    onSaved = { message ->
                        message?.let { toast?.showOrIgnore(it, ToastSeverity.SUCCESS) }
                    },
                    // 失败（校验 / 落库）仍走弹窗内就地提示，弹窗保持打开，见 DialogErrorText
                    onResult = { error -> editorError = error }
                )
            }
        )
    }

    batchDeleteType?.let { type ->
        BatchDeleteCategoryDialog(
            categories = state.categories.filter { it.type == type },
            onConfirm = { ids ->
                batchDeleteType = null
                // 2026-09-11 排查修复：严重度由结构化结果判定（旧实现按文案 startsWith("已删除") 猜，
                // 部分失败也会显示绿色），失败原因（如「每种类型至少保留一个启用分类」）随文案一并展示
                // 2026-09-11 用户提出：若这些分类下还有账单，先弹迁移确认让用户选择归入哪个现有分类
                viewModel.prepareDelete(ids) { affected, names, candidates ->
                    if (affected > 0) {
                        pendingMigration = ids to Triple(affected, names, candidates)
                    } else {
                        viewModel.deleteCategoriesDetailed(ids) { result ->
                            toast?.showOrIgnore(
                                result.summaryMessage(),
                                if (result.hasFailure) ToastSeverity.ERROR else ToastSeverity.SUCCESS
                            )
                        }
                    }
                }
            },
            onDismiss = { batchDeleteType = null }
        )
    }

    // 迁移确认弹窗：列出候选目标分类（同类型、已启用、未被删除）
    pendingDeleteConfirm?.let { target ->
        DeleteCategoryConfirmDialog(
            categoryName = target.name,
            onDismiss = { pendingDeleteConfirm = null },
            onConfirm = {
                val ids = listOf(target.id)
                pendingDeleteConfirm = null
                viewModel.deleteCategoriesDetailed(ids) { result ->
                    if (result.deletedCount == 1) {
                        toast?.showOrIgnore("已删除分类「${target.name}」", ToastSeverity.SUCCESS)
                    } else {
                        toast?.showOrIgnore(result.failures.firstOrNull()?.reason ?: "删除失败", ToastSeverity.ERROR)
                    }
                }
            }
        )
    }
    pendingMigration?.let { (ids, plan) ->
        val (affected, names, candidates) = plan
        CategoryMigrationDialog(
            affectedCount = affected,
            categoryNames = names,
            candidates = candidates,
            onDismiss = { pendingMigration = null },
            onConfirm = { target ->
                pendingMigration = null
                viewModel.deleteCategoriesWithTarget(ids, target) { result ->
                    toast?.showOrIgnore(
                        result.summaryMessage(),
                        if (result.hasFailure) ToastSeverity.ERROR else ToastSeverity.SUCCESS
                    )
                }
            }
        )
    }
}

@Composable
private fun CategorySectionHeader(title: String, onBatchDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        // 批量删除改为图标入口（语义单一，省出标题行空间），文案保留在 contentDescription 里
        IconButton(onClick = onBatchDelete) {
            Icon(
                imageVector = Icons.Filled.DeleteSweep,
                contentDescription = "批量删除分类",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CategoryRow(
    category: Category,
    modifier: Modifier = Modifier,
    onEdit: (Category) -> Unit,
    onDelete: (Category) -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryIcon(category = category, boxSize = 36.dp, iconSize = 18.dp)
        Spacer(modifier = Modifier.width(12.dp))
        // 启用/停用已移入「编辑分类」弹窗（2026-09-10 用户确认），列表行只保留编辑/删除/长按拖动；
        // 停用的分类在名称后加标记，避免用户找不到它为何不出现在记一笔页
        Text(
            text = if (category.enabled) category.name else "${category.name}（已停用）",
            style = MaterialTheme.typography.bodyLarge,
            color = if (category.enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = { onEdit(category) }) {
            Icon(Icons.Filled.Edit, contentDescription = "编辑", modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = { onDelete(category) }) {
            Icon(Icons.Filled.Delete, contentDescription = "删除", modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryEditorDialog(
    editing: Category?,
    creatingType: CategoryType,
    onTypeChange: (CategoryType) -> Unit,
    onDismiss: () -> Unit,
    onSave: (name: String, icon: String, colorHex: String, enabled: Boolean) -> Unit,
    /** 保存失败提示（如同名分类、停用最后一个启用分类）：弹窗内就地显示，见 [DialogErrorText] */
    errorText: String? = null
) {
    var name by remember { mutableStateOf(editing?.name.orEmpty()) }
    // 图标 / 颜色初值：编辑取既有值、新增回落默认图标与色板首色（纯函数口径，见 categoryEditorIconDefaults）
    val iconDefaults = categoryEditorIconDefaults(editing, DefaultCategories.presetColors)
    var icon by remember { mutableStateOf(iconDefaults.icon) }
    var colorHex by remember { mutableStateOf(iconDefaults.colorHex) }
    // 41 条分类图标项（key + 中文 label）：label 供读屏，不再念 icon key
    val iconChoices = remember { categoryIconChoices() }
    // 启用状态只在编辑已有分类时可改（新增分类默认启用）
    var enabled by remember { mutableStateOf(editing?.enabled ?: true) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = if (editing == null) "新增分类" else "编辑分类",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(12.dp))

            // 新增时可选择分类类型（编辑已有分类不允许改类型，避免其账单语义被改写）
            if (editing == null) {
                Text("类型", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(CategoryType.EXPENSE, CategoryType.INCOME).forEach { type ->
                        AppCapsuleButton(
                            text = if (type == CategoryType.EXPENSE) "支出" else "收入",
                            onClick = { onTypeChange(type) },
                            style = if (creatingType == type) AppButtonStyle.PRIMARY else AppButtonStyle.OUTLINED
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                trailingIcon = clearInputTrailingIcon(name) { name = "" },
                label = { Text("分类名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // 启用 / 停用（仅编辑已有分类时展示）：从列表行搬到这里，列表不再显得功能冗余
            if (editing != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("启用该分类", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    // 2026-09-12：原来平铺在开关下方的说明收进叹号弹窗（弹窗内触发 → 二级）
                    InfoHint(
                        lines = listOf(
                            "停用后不再出现在记一笔的分类里",
                            "历史账单仍保留该分类，统计口径不变",
                            "随时可以在这里重新启用"
                        ),
                        contentDescription = "停用分类说明",
                        dialogDepth = 1
                    )
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 颜色区 / 图标网格：2026-09-24 批次 20 R3 抽到 ui/components/IconPicker.kt 与账户图标弹窗共用。
            // 分类侧与账户侧的差异全部走参数：FlowRow 嵌套滚动 + 40dp 方块 + 所选颜色描边选中态。
            Text("颜色", style = MaterialTheme.typography.bodySmall)
            Spacer(modifier = Modifier.height(6.dp))
            ColorPaletteRow(
                colors = DefaultCategories.presetColors,
                selectedColor = colorHex,
                onSelect = { colorHex = it }
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text("图标", style = MaterialTheme.typography.bodySmall)
            Spacer(modifier = Modifier.height(6.dp))
            IconChoiceGrid(
                icons = iconChoices,
                imageVector = ::categoryImageVector,
                selectedKey = icon,
                onSelect = { icon = it },
                layout = IconGridLayout.FlowWrap,
                height = 240.dp,
                cellShape = RoundedCornerShape(8.dp),
                cellSize = 40.dp,
                // 改造前分类图标格用的就是 Icon 默认尺寸 24dp，显式写出来保证逐像素一致
                iconSize = 24.dp,
                selectedStyle = IconCellSelectedStyle.AccentOutline,
                accentColor = parseHexColor(colorHex),
                horizontalSpacing = 8.dp,
                verticalSpacing = 8.dp
            )

            Spacer(modifier = Modifier.height(20.dp))

            DialogErrorText(errorText)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                AppCapsuleButton(
                    text = "取消",
                    onClick = onDismiss,
                    style = AppButtonStyle.OUTLINED
                )
                Spacer(modifier = Modifier.width(8.dp))
                AppCapsuleButton(
                    text = "保存",
                    onClick = { onSave(name, icon, colorHex, enabled) }
                )
            }
        }
    }
}
