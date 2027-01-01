package com.example.accountbook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Category
import com.example.accountbook.util.DefaultCategories

/**
 * 「颜色 + 图标」选择器的公共组件（2026-09-24 批次 20 R3，方案 A）。
 *
 * 由**账户图标弹窗**（`IconPickerDialog`）与**分类编辑弹窗**的图标区共用。只抽「颜色区」与
 * 「图标网格」两段，**外壳（M3 AlertDialog vs 自绘 Dialog）/ 表单 / 确认语义 / 错误提示 /
 * 弹窗分级全部留在各自弹窗**，本文件内的组件**不得**接管 `DialogErrorText`，也**不得**内置
 * `InfoHint` 或假定弹窗深度（见 `docs/20260918-UI地图与组件细节.md` 与批次 20 分析 §2.3）。
 *
 * 两个消费方的差异（图标来源、解析函数、布局、单元格、选中态）**全部走参数**：
 * - 账户侧：`DefaultAccounts.presetColors` + [ACCOUNT_ICON_CHOICES] + `accountImageVector` +
 *   [IconGridLayout.FixedColumns]`(4)` + [IconCellSelectedStyle.PrimaryContainer]；
 * - 分类侧：`DefaultCategories.presetColors` + [categoryIconChoices]`()` + `categoryImageVector` +
 *   [IconGridLayout.FlowWrap] + [IconCellSelectedStyle.AccentOutline]。
 *
 * 布局**刻意不统一**（D6 定论）：账户侧是网格自身滚动，分类侧是 `Column.verticalScroll` 内的
 * **嵌套滚动**（FlowRow 包在定高可滚 Box 里），改成同一种布局必有一处外观/滚动行为变化。
 */

/** 图标选择器条目：[key] 落库持久化，[label] 供无障碍与展示（读屏文案的唯一来源） */
data class IconChoice(val key: String, val label: String)

/** 图标网格布局：账户侧固定 N 列（网格自身滚动），分类侧 FlowRow（外层定高 Box 承担滚动） */
sealed interface IconGridLayout {
    /** 固定列数的 `LazyVerticalGrid`（账户侧现状：4 列） */
    data class FixedColumns(val columns: Int) : IconGridLayout

    /** `FlowRow` 自动换行（分类侧现状：41 个 40dp 方块，嵌在可滚 Box 里） */
    data object FlowWrap : IconGridLayout
}

/** 单元格选中态样式：两种既有样式都保留原样，不做统一 */
enum class IconCellSelectedStyle {
    /** 账户侧：选中 = `primaryContainer` 底 + `primary` tint，无描边 */
    PrimaryContainer,

    /** 分类侧：选中 = 当前所选颜色 18% 底 + 1dp 所选颜色描边 + 图标用所选颜色 */
    AccentOutline
}

/** 账户图标选择项：唯一来源仍是 [ACCOUNT_ICON_OPTIONS]，此处只做结构适配（不复制文案） */
val ACCOUNT_ICON_CHOICES: List<IconChoice> =
    ACCOUNT_ICON_OPTIONS.map { IconChoice(key = it.key, label = it.label) }

/**
 * 分类图标 key -> 中文 label（D4：把分类图标格的 `contentDescription` 从 iconKey 换成可读中文）。
 *
 * **必须与 `DefaultCategories.presetIcons` 一一对应**（41 条），由 `IconPickerTest` 断言
 * 「键集合相等」与「每条都是中文且不等于 key」——漏一条就会让读屏退回念 icon key。
 */
val CATEGORY_ICON_LABELS: Map<String, String> = mapOf(
    "restaurant" to "餐饮",
    "directions_car" to "汽车",
    "shopping_cart" to "购物车",
    "sports_esports" to "游戏手柄",
    "home" to "住房",
    "phone_android" to "手机",
    "medical_services" to "医疗",
    "school" to "学校",
    "redeem" to "礼物",
    "more_horiz" to "更多",
    "payments" to "钞票",
    "stars" to "星星",
    "trending_up" to "上涨趋势",
    "work" to "工作",
    "category" to "分类",
    "local_cafe" to "咖啡",
    "fastfood" to "快餐",
    "cake" to "蛋糕",
    "local_grocery_store" to "超市",
    "checkroom" to "衣物",
    "dry_cleaning" to "干洗",
    "flight" to "飞机",
    "train" to "火车",
    "directions_bus" to "公交",
    "local_taxi" to "出租车",
    "movie" to "电影",
    "music_note" to "音乐",
    "sports_basketball" to "篮球",
    "fitness_center" to "健身",
    "pets" to "宠物",
    "brush" to "画笔",
    "book" to "书籍",
    "computer" to "电脑",
    "videogame_asset" to "游戏机",
    "water_drop" to "水滴",
    "bolt" to "闪电",
    "wifi" to "无线网络",
    "local_phone" to "电话",
    "luggage" to "行李",
    "celebration" to "庆典",
    "favorite" to "爱心"
)

/**
 * 分类图标选择项。缺 label 的 key **回落 key 本身**（保证 desc 非空，绝不静默变空串）。
 */
fun categoryIconChoices(keys: List<String> = DefaultCategories.presetIcons): List<IconChoice> =
    keys.map { key -> IconChoice(key = key, label = CATEGORY_ICON_LABELS[key] ?: key) }

/** 分类编辑器「图标 / 颜色」的初值（新增与编辑两种口径） */
data class CategoryEditorIconDefaults(val icon: String, val colorHex: String)

/** 新增分类时的默认图标（与改造前 `editing?.icon ?: "restaurant"` 完全一致） */
const val DEFAULT_CATEGORY_ICON: String = "restaurant"

/**
 * 分类编辑器图标 / 颜色初值：编辑取既有值，新增回落默认图标与色板首色。
 *
 * 原实现在 `CategoryEditorDialog` 内联（`editing?.icon ?: "restaurant"`、
 * `editing?.colorHex ?: DefaultCategories.presetColors.first()`），此处抽成纯函数以便 JVM 单测
 * 钉住「编辑不许被默认值覆盖」。色板为空时回落空串（`parseHexColor` 自身有安全回落的兜底；
 * 生产中色板是静态非空常量，该分支只为不抛异常）。
 */
fun categoryEditorIconDefaults(
    editing: Category?,
    presetColors: List<String>
): CategoryEditorIconDefaults = CategoryEditorIconDefaults(
    icon = editing?.icon ?: DEFAULT_CATEGORY_ICON,
    colorHex = editing?.colorHex ?: presetColors.firstOrNull().orEmpty()
)

/**
 * 颜色色板：32dp 圆形 + 选中时 [borderWidth] `onSurface` 描边（两个消费方逐像素同款，故完全统一）。
 *
 * 调用方传空列表即不渲染任何色块；需要「没选任何颜色」的语义时由调用方决定是否渲染整段。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPaletteRow(
    colors: List<String>,
    selectedColor: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    swatchSize: Dp = 32.dp,
    borderWidth: Dp = 3.dp,
    spacing: Dp = 8.dp
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing)
    ) {
        colors.forEach { hex ->
            val color = parseHexColor(hex)
            Box(
                modifier = Modifier
                    .size(swatchSize)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = borderWidth,
                        color = if (selectedColor == hex) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable { onSelect(hex) }
            )
        }
    }
}

/**
 * 图标选择网格。布局 / 单元格 / 选中态 / 图标解析全部走参数，**两套既有样式都能原样表达**。
 *
 * - [layout] = [IconGridLayout.FixedColumns] 时挂 [height] 定高的 [LazyVerticalGrid]（网格自身滚动）；
 * - [layout] = [IconGridLayout.FlowWrap] 时是 `Box(height).verticalScroll` 内的 [FlowRow]
 *   （**嵌套滚动**：宿主本身还可能是 `Column.verticalScroll`）。
 *
 * [contentPadding] 只作用于网格分支（FlowRow 分支原先没有内边距，加上会让分类侧外观变化）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IconChoiceGrid(
    icons: List<IconChoice>,
    imageVector: (String) -> ImageVector,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    layout: IconGridLayout = IconGridLayout.FixedColumns(4),
    height: Dp = 300.dp,
    cellShape: Shape = RoundedCornerShape(12.dp),
    cellSize: Dp? = null,
    cellPadding: Dp = 14.dp,
    iconSize: Dp = 28.dp,
    selectedStyle: IconCellSelectedStyle = IconCellSelectedStyle.PrimaryContainer,
    /** 分类侧的选中底色 / 描边 / 图标 tint 取当前所选颜色；账户侧不用（传 null） */
    accentColor: Color? = null,
    horizontalSpacing: Dp = 10.dp,
    verticalSpacing: Dp = 10.dp,
    contentPadding: PaddingValues = PaddingValues(4.dp)
) {
    when (layout) {
        is IconGridLayout.FixedColumns -> LazyVerticalGrid(
            columns = GridCells.Fixed(layout.columns),
            modifier = modifier
                .fillMaxWidth()
                .height(height),
            horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            contentPadding = contentPadding
        ) {
            items(icons, key = { it.key }) { choice ->
                IconGridCell(
                    choice = choice,
                    selected = choice.key == selectedKey,
                    imageVector = imageVector,
                    onSelect = onSelect,
                    cellShape = cellShape,
                    cellSize = cellSize,
                    cellPadding = cellPadding,
                    iconSize = iconSize,
                    selectedStyle = selectedStyle,
                    accentColor = accentColor
                )
            }
        }

        IconGridLayout.FlowWrap -> Box(
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .verticalScroll(rememberScrollState())
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
                verticalArrangement = Arrangement.spacedBy(verticalSpacing)
            ) {
                icons.forEach { choice ->
                    IconGridCell(
                        choice = choice,
                        selected = choice.key == selectedKey,
                        imageVector = imageVector,
                        onSelect = onSelect,
                        cellShape = cellShape,
                        cellSize = cellSize,
                        cellPadding = cellPadding,
                        iconSize = iconSize,
                        selectedStyle = selectedStyle,
                        accentColor = accentColor
                    )
                }
            }
        }
    }
}

/** 单个图标格：desc 恒取 [IconChoice.label]（不再念 icon key） */
@Composable
private fun IconGridCell(
    choice: IconChoice,
    selected: Boolean,
    imageVector: (String) -> ImageVector,
    onSelect: (String) -> Unit,
    cellShape: Shape,
    cellSize: Dp?,
    cellPadding: Dp,
    iconSize: Dp,
    selectedStyle: IconCellSelectedStyle,
    accentColor: Color?
) {
    val accent = accentColor ?: MaterialTheme.colorScheme.primary
    val background = when (selectedStyle) {
        IconCellSelectedStyle.PrimaryContainer ->
            if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)

        IconCellSelectedStyle.AccentOutline ->
            if (selected) accent.copy(alpha = 0.18f)
            else MaterialTheme.colorScheme.surfaceVariant
    }
    val tint = when (selectedStyle) {
        IconCellSelectedStyle.PrimaryContainer ->
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

        IconCellSelectedStyle.AccentOutline -> accent
    }
    var cellModifier = Modifier
        .then(if (cellSize != null) Modifier.size(cellSize) else Modifier)
        .clip(cellShape)
        .background(background)
    // 描边只有分类侧样式有；账户侧连 1dp 透明描边都不加，保证与改造前逐像素一致
    if (selectedStyle == IconCellSelectedStyle.AccentOutline) {
        cellModifier = cellModifier.border(
            width = 1.dp,
            color = if (selected) accent else Color.Transparent,
            shape = cellShape
        )
    }
    cellModifier = cellModifier
        .clickable { onSelect(choice.key) }
        .then(if (cellSize == null) Modifier.padding(vertical = cellPadding) else Modifier)
    Box(modifier = cellModifier, contentAlignment = Alignment.Center) {
        Icon(
            imageVector = imageVector(choice.key),
            contentDescription = choice.label,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}
