package com.example.accountbook.ui.components

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/**
 * 通用「长按拖动排序」组件（v5.1.0 抽离，账户管理页 / 分类管理页 / 子账户共用）。
 *
 * **实现机制与子账户拖动逐行一致**（子账户那套是经过真机验证的手感）：
 * 1. 拖拽中**直接重排本地预览列表**（[preview]）——其余项因此拿到真实的布局槽位变化，
 *    由调用方给**非拖拽项**加 `Modifier.animateItem()`，位移动画与子账户同一来源（框架布局动画）；
 * 2. 被拖项**不加 `animateItem()`**，它的槽位随交换实时变化，再用
 *    `dragOffset - (index - originalIndex) * rowHeight` 补偿，合成结果始终跟随手指；
 * 3. 换位阈值 `(dragOffset / rowHeight).roundToInt()`——超过半行即换位，干脆；并做首尾限幅；
 * 4. 容器差异由组件内部消化：子账户在「固定高度、不可滚动的嵌套列表」里没有锚点问题，
 *    而本组件用于**整页可滚动列表**（账户管理页 / 分类管理页）时必须处理 LazyColumn 的**按键锚定**
 *    （顺序变化后它会把原首可见项重新钉在顶部，导致换位时页面抽动）：
 *    传入 [LazyListState] 时，交换后**按住原视口索引**（`requestScrollToItem` 会忘掉上次 key，抑制内置锚定），
 *    被拖项越出视口上/下方时让视口跟随一行。详见 [followViewport]。
 *
 * 用法：
 * ```
 * val reorder = rememberReorderableList(items = rows, listState = listState, keyOf = { it.parent.id }) { new -> … }
 * LazyColumn(state = listState) {
 *     items(reorder.preview, key = { it.parent.id }) { row ->
 *         Card(
 *             modifier = (if (reorder.isDragging(row.parent.id)) Modifier else Modifier.animateItem())
 *                 .reorderableItem(reorder, row)
 *         ) { … }
 *     }
 * }
 * ```
 * 注意：**渲染 [preview] 而不是原始 items**，否则拖动中不会重排，观感回落到「冻结顺序」模式。
 */
@Stable
class ReorderableListState<T : Any> internal constructor(
    private val listState: LazyListState?
) {
    /**
     * 拖拽预览顺序：**对象恒定的快照列表**（拖拽中实时重排，数据源回流时由 [sync] 整表同步）。
     *
     * 必须保持对象恒定：调用方是在 `LazyColumn` 的 `items(...)` 里读它的，而 `items` 的内容
     * 是在**测量期**（延迟执行）读取的——只有快照列表的**内容**变化能被追踪到，
     * 若每次数据变化都换一个新的 List 对象，延迟读取方不会被失效，列表会一直渲染首次的空内容。
     */
    val preview: SnapshotStateList<T> = mutableStateListOf()

    internal var keyOf: (T) -> Any = { it }
    internal var onCommit: (List<T>) -> Unit = {}

    private var committedKeys: List<Any> = emptyList()
    private var draggingKey by mutableStateOf<Any?>(null)
    private var originalIndex by mutableIntStateOf(-1)
    private var dragOffset by mutableFloatStateOf(0f)
    private var rowHeightPx by mutableFloatStateOf(0f)

    /** 相邻项间距（LazyColumn 的 verticalArrangement），参与槽位/阈值计算 */
    internal var spacingPx: Float = 0f

    /** 每一项占用的槽位高度 = 行高 + 间距 */
    private val slotHeightPx: Float
        get() = rowHeightPx + spacingPx

    fun isDragging(key: Any): Boolean = draggingKey == key

    /** 已测得的行高（px）：不可滚动的内层列表可用它算自身高度（子账户卡片用法） */
    val itemHeightPx: Float
        get() = rowHeightPx

    /**
     * 数据源同步（由 [rememberReorderableList] 在 `SideEffect` 中调用：组合期不写状态，同帧测量前生效）。
     *
     * - **key 顺序变了**（拖动排序后数据回流 / 增删）→ 整表重建，并复位拖拽状态；
     * - **key 顺序没变、但条目内容变了**（改分类名、改余额、开关启用、改图标等）→ 按 key 就地替换对象，
     *   **保留预览顺序**（拖拽中不会被数据回流打断）。
     *
     * 早期版本只比较 key、顺序一致就直接 return，导致「改完名字列表不刷新」——
     * 因为列表渲染的是预览列表里的旧对象，key 没变就永远不更新。
     */
    internal fun sync(keys: List<Any>, items: List<T>) {
        if (keys != committedKeys) {
            reset()
            preview.clear()
            preview.addAll(items)
            committedKeys = keys
            return
        }
        if (preview.size != items.size) return
        if (preview == items) return
        // 顺序一致时按 key 就地刷新内容（列表元素为 data class，equals 可判定内容变化）
        val fresh = items.associateBy { keyOf(it) }
        for (i in preview.indices) {
            val updated = fresh[keyOf(preview[i])] ?: continue
            if (updated != preview[i]) preview[i] = updated
        }
    }

    internal fun indexOfKey(key: Any): Int = preview.indexOfFirst { keyOf(it) == key }

    internal fun measure(height: Float) {
        if (height > 0f) rowHeightPx = height
    }

    /** 仅被拖项需要位移补偿：槽位变化量由布局承担，剩下的差值才是跟手偏移 */
    internal fun translationFor(key: Any): Float {
        val dragged = draggingKey ?: return 0f
        if (dragged != key) return 0f
        val index = indexOfKey(key)
        if (index < 0 || originalIndex < 0) return 0f
        return dragOffset - (index - originalIndex) * slotHeightPx
    }

    internal fun start(key: Any) {
        val index = indexOfKey(key)
        if (index < 0) return
        draggingKey = key
        originalIndex = index
        dragOffset = 0f
    }

    internal fun drag(dy: Float) {
        val key = draggingKey ?: return
        val slot = slotHeightPx
        if (slot <= 0f) return
        val lastIndex = preview.lastIndex
        // 限幅：拖拽不越过首尾项，避免飞出列表与相邻项重叠
        dragOffset = (dragOffset + dy).coerceIn(
            -originalIndex * slot,
            (lastIndex - originalIndex) * slot
        )
        val target = (originalIndex + (dragOffset / slot).roundToInt()).coerceIn(0, lastIndex)
        val from = indexOfKey(key)
        if (from < 0 || target == from) return

        val view = viewport()
        preview.add(target, preview.removeAt(from))
        followViewport(view, key)
    }

    /**
     * 交换前的视口快照：**全局**首可见项索引/偏移、该索引处的 key、全局末可见项索引，
     * 外加「本组 item 的全局索引偏移」（见 [groupIndexOffset]）。
     */
    private class Viewport(
        val index: Int,
        val offset: Int,
        val keyAtIndex: Any?,
        val lastVisibleIndex: Int,
        val groupOffset: Int
    )

    private fun viewport(): Viewport? {
        val state = listState ?: return null
        val visible = state.layoutInfo.visibleItemsInfo
        val index = state.firstVisibleItemIndex
        return Viewport(
            index = index,
            offset = state.firstVisibleItemScrollOffset,
            // 视口索引处的 key 必须问**布局**（全局），不能用 preview.getOrNull(index)：
            // preview 只持有本组 item，分组标题 / 别的组会把整个索引错位。
            keyAtIndex = visible.firstOrNull { it.index == index }?.key,
            lastVisibleIndex = visible.lastOrNull()?.index ?: index,
            groupOffset = groupOffset()
        )
    }

    /**
     * 本组局部索引 → 全局索引的常量偏移（[groupIndexOffset]）。
     * 本组当前没有可见项时返回 0 —— 此时视口校正本来也不该发生（不可滚动列表语义一致）。
     */
    private fun groupOffset(): Int {
        val state = listState ?: return 0
        val visible = state.layoutInfo.visibleItemsInfo.map { VisibleItemKey(it.index, it.key) }
        return groupIndexOffset(visible, localIndexOf = { key -> indexOfKey(key) }) ?: 0
    }

    /**
     * 交换后校正视口。**不能按「锚点 key 的新索引」校正**——LazyColumn 自身就按键锚定
     * （`updateScrollPositionIfTheFirstItemWasMoved`），会把换位后的同一个 key 重新钉在顶部：
     * 结果首可见项索引被推后一位、原首行不参与布局，被拖项又被平移到旧槽位 → 顶部空洞 + 重新测量（闪烁）。
     *
     * 正确语义：
     * 1. 交换动到了首可见项 → **按住原视口索引**（`requestScrollToItem` 会一并忘掉上次 key，抑制内置锚定）；
     * 2. 被拖项越出视口上/下方 → 视口跟随一行，避免被拖项被裁掉。
     *
     * ⚠️ 视口索引是 **LazyColumn 全局索引**，而 `preview` 只持有本组 item ——两者之间必须用
     * [groupIndexOffset] 换算（分组标题 / 多父级场景下偏移随父级变化，**不是常量**）。
     */
    private fun followViewport(view: Viewport?, draggedKey: Any) {
        val state = listState ?: return
        val v = view ?: return
        val localDragged = indexOfKey(draggedKey)
        if (localDragged < 0) return
        // 局部索引 → 全局索引：本组 item 在 LazyColumn 里连续，偏移在整组内恒定
        val draggedIndex = localDragged + v.groupOffset
        val keyAtViewIndexAfterSwap = keyAtGlobalIndexAfterSwap(
            globalIndex = v.index,
            groupOffset = v.groupOffset,
            previewKeys = preview.map { keyOf(it) },
            beforeKey = v.keyAtIndex
        )
        val desired = desiredViewportIndex(
            viewIndex = v.index,
            lastVisibleIndex = v.lastVisibleIndex,
            keyAtViewIndexBeforeSwap = v.keyAtIndex,
            keyAtViewIndexAfterSwap = keyAtViewIndexAfterSwap,
            draggedIndex = draggedIndex
        )
        // desired / totalItemsCount 都是**全局**索引（含分组标题等非本组 item）
        if (desired in 0 until state.layoutInfo.totalItemsCount) {
            state.requestScrollToItem(desired, v.offset)
        }
    }

    internal fun drop() {
        val key = draggingKey
        reset()
        if (key == null) return
        if (preview.map { keyOf(it) } != committedKeys) onCommit(preview.toList())
    }

    internal fun cancel() {
        reset()
        // 取消时恢复外层数据顺序（预览列表可能已被拖乱）
        if (preview.isNotEmpty() && preview.map { keyOf(it) } != committedKeys) {
            val byKey = preview.associateBy { keyOf(it) }
            val restored = committedKeys.mapNotNull { byKey[it] }
            if (restored.size == preview.size) {
                preview.clear()
                preview.addAll(restored)
            }
        }
    }

    private fun reset() {
        draggingKey = null
        originalIndex = -1
        dragOffset = 0f
    }
}

/**
 * 交换后视口的目标索引（纯逻辑，便于单测）。
 *
 * ⚠️ 全部索引均为 **LazyColumn 全局索引**：调用方先用 [groupIndexOffset] 把
 * `preview` 的组内局部索引换算成全局索引，再调本函数。
 *
 * - 被拖项越出视口**上方**（其槽位在首可见项之前）→ 跟随到它的槽位，否则被拖项会被裁掉、看不到拖到哪；
 * - 否则若交换动到了首可见项（该索引处的 key 变了）→ 返回原视口索引，**按住视口**：
 *   若改为按 key 校正，就会与 LazyColumn 内置的按键锚定重复，把换位后的首行重新钉在顶部，
 *   原首行不参与布局 → 顶部空洞 + 重新测量（用户反馈的「页面聚焦/闪烁」根因）；
 * - 被拖项越出视口**下方** → 视口下移一行跟随；
 * - 其余情况返回 -1（不动视口），与不可滚动列表（子账户）的观感保持一致。
 */
internal fun desiredViewportIndex(
    viewIndex: Int,
    lastVisibleIndex: Int,
    keyAtViewIndexBeforeSwap: Any?,
    keyAtViewIndexAfterSwap: Any?,
    draggedIndex: Int
): Int = when {
    draggedIndex < viewIndex -> draggedIndex
    keyAtViewIndexAfterSwap != keyAtViewIndexBeforeSwap -> viewIndex
    draggedIndex > lastVisibleIndex -> viewIndex + 1
    else -> -1
}

/** 可见 Lazy item 的「全局索引 + key」（[groupIndexOffset] 的输入，便于纯逻辑单测） */
internal data class VisibleItemKey(val index: Int, val key: Any)

/**
 * 计算「本组局部索引 → LazyColumn 全局索引」的常量偏移（**纯逻辑，便于单测**）。
 *
 * [ReorderableListState.preview] 只持有**本组** item（分类管理的一整个收支分区、编辑账户 /
 * 账户页的某一个父级），而 [LazyListState] 的索引是**全局**的；两者相差「本组起始索引」。
 * 组内 item 在 LazyColumn 里连续排布，所以任取一个当前可见的组内项，用
 * 「布局给出的全局 index − 它在 preview 里的局部 index」即可求出该偏移，且偏移在整组内恒定。
 *
 * 偏移**随父级 / 分区变化，不是常量**：分组标题（分类管理两个分区、编辑账户每个父级、
 * 账户页摊平后的每个分组）会把偏移逐组推后，所以不能用写死的 `indexOffset`。
 *
 * @param visible 当前可见项（全局 index + key），顺序不限
 * @param localIndexOf 按 key 反查组内局部索引，不在本组返回 -1
 * @return 偏移；没有任何可见项属于本组时返回 null（此时无法换算）
 */
internal fun groupIndexOffset(visible: List<VisibleItemKey>, localIndexOf: (Any) -> Int): Int? {
    for (item in visible) {
        val local = localIndexOf(item.key)
        if (local >= 0) return item.index - local
    }
    return null
}

/**
 * 交换后全局索引 [globalIndex] 处的 key（纯逻辑，便于单测）。
 *
 * - 该索引落在本组内（减去 [groupOffset] 后仍在 [previewKeys] 范围内）→ 取交换后的 key；
 * - 否则这一格是分组标题 / 别的组，本次交换没有动它 → 沿用交换前的 key，
 *   视口判定因此得到「不变」，不会为了组外 item 做无谓滚动。
 */
internal fun keyAtGlobalIndexAfterSwap(
    globalIndex: Int,
    groupOffset: Int,
    previewKeys: List<Any>,
    beforeKey: Any?
): Any? {
    val local = globalIndex - groupOffset
    return if (local in previewKeys.indices) previewKeys[local] else beforeKey
}

/**
 * 创建拖动排序状态。
 * @param items 数据源（顺序变化时刷新预览列表；拖拽中数据源不变，因此不会打断拖拽）
 * @param keyOf 稳定 key，用于顺序比较与查找
 * @param listState 列表可滚动时传入，用于交换时的滚动锚点补偿；不可滚动（如子账户卡片内）传 null
 * @param spacing 相邻项间距，须与 LazyColumn 的 verticalArrangement 一致（默认无间距）
 * @param onCommit 松手且顺序变化时回调新的完整列表（按预览顺序）
 */
@Composable
fun <T : Any> rememberReorderableList(
    items: List<T>,
    keyOf: (T) -> Any,
    listState: LazyListState? = null,
    spacing: Dp = 0.dp,
    onCommit: (List<T>) -> Unit
): ReorderableListState<T> {
    val density = LocalDensity.current
    val state = remember(listState) {
        ReorderableListState<T>(listState).also { it.measure(with(density) { 56.dp.toPx() }) }
    }
    state.keyOf = keyOf
    state.onCommit = onCommit
    state.spacingPx = with(density) { spacing.toPx() }
    // 数据源顺序变化后在组合结束、测量之前同步预览列表（拖拽中 items 不变，故不会打断拖拽）
    SideEffect { state.sync(items.map(keyOf), items) }
    return state
}

/**
 * 给列表项接上长按拖动能力（视觉 + 实测尺寸 + 手势），适用于长按整行拖动的场景
 * （账户管理页父账户卡片、分类管理页行）。
 *
 * 调用方需渲染 [ReorderableListState.preview]，并对**非拖拽项**加 `Modifier.animateItem()`
 * （被拖项不要加，否则与位移补偿叠加）。
 *
 * 若结构上需要把手势挂在更内层的节点（如子账户：外层 Box 负责位移与尺寸、内层 Row 负责长按，
 * 中间还有左滑容器），则分开使用 [reorderableItemVisuals] 与 [reorderableDragGesture]。
 */
@Composable
fun <T : Any> Modifier.reorderableItem(
    state: ReorderableListState<T>,
    item: T,
    enabled: Boolean = true
): Modifier = reorderableItemVisuals(state, item)
    .then(if (enabled) Modifier.reorderableDragGesture(state, item) else Modifier)

/**
 * 拖动中的表现：实测行高、按补偿量平移、拖动中放大 3%、置顶层级。挂在**列表项的最外层节点**上
 * （尺寸须取列表项本身的尺寸，否则行高与槽位换算会错）。
 */
@Composable
fun <T : Any> Modifier.reorderableItemVisuals(
    state: ReorderableListState<T>,
    item: T
): Modifier {
    val key = state.keyOf(item)
    val dragging = state.isDragging(key)
    return this
        .onSizeChanged { state.measure(it.height.toFloat()) }
        .graphicsLayer {
            translationY = state.translationFor(key)
            if (dragging) {
                scaleX = 1.03f
                scaleY = 1.03f
            }
        }
        .zIndex(if (dragging) 1f else 0f)
}

/** 长按拖动手势，挂在真正接收长按的节点上。 */
@Composable
fun <T : Any> Modifier.reorderableDragGesture(
    state: ReorderableListState<T>,
    item: T,
    enabled: Boolean = true
): Modifier {
    val key = state.keyOf(item)
    if (!enabled) return this
    return this.pointerInput(key) {
        detectDragGesturesAfterLongPress(
            onDragStart = { state.start(key) },
            onDrag = { change, amount ->
                // 消费事件，避免可滚动容器在同一手势里跟着滚动
                change.consume()
                state.drag(amount.y)
            },
            onDragEnd = { state.drop() },
            onDragCancel = { state.cancel() }
        )
    }
}
