package com.example.accountbook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 可循环的卡片轮播（2026-09-23 批次 15 / 阶段 1；批次 17 R3 移除自动播放并支持页面撑满）。
 *
 * 只依赖 Compose BOM 自带的 `androidx.compose.foundation.pager.HorizontalPager`
 * （foundation 1.4 起稳定），**不引入任何新依赖、不用第三方轮播库**。
 *
 * ## 关键选择
 *
 * 1. **循环 = 大 pageCount + 取模**：[carouselPageCount] 把真实页数放大 [LOOP_MULTIPLIER] 倍，
 *    初始页落在正中那一块（[carouselInitialPage]），页面渲染时用 [carouselIndex] 取模映射回业务条目。
 *    于是左右都能一直滑，且不需要在换页时重建页面或做「首尾复制」。
 * 2. **没有自动播放**（批次 17 R3 移除）：整块轮播只在用户**手动左右滑动**时换页，
 *    因此不再有间隔、动画协程、TalkBack / 生命周期的暂停逻辑，也不需要在弹窗打开时暂停。
 * 3. **容器高度 = 锚点页（首页汇总卡）的自然高度，且固定不变**（2026-09-23 批次 15 用户要求）：
 *    首页各页高度不同（汇总卡基本恒定、目标卡随目标条数变化）。这里取 [heightAnchor] 命中的那一页
 *    （首页 = `OverviewCard`）的自然高度当**唯一**高度来源，页数 / 其它页内容变化都不再改它。
 *    比容器高的页放进**页内纵向滚动**里（见第 5 条），内容不高于容器时不挂滚动。
 * 4. **锚定高度回传给页面**（批次 17 R3；批次 18 R1 修订）：每页内容拿到 [content] 的第二个参数 =
 *    锚定容器高度（尚未量到时为 [0.dp]）。目标页据此在目标 ≤
 *    [com.example.accountbook.ui.goal.MAX_FILLED_GOALS] 个**且装得下**时用 `heightIn(min = 容器高)` +
 *    `Arrangement.SpaceBetween` 撑满，而**不能**靠 `fillMaxHeight()`——页面内容是在
 *    `wrapContentHeight(unbounded = true)`（父约束高无穷）下测量的，`fillMaxHeight` 在那里不生效；
 *    也**不能**用 `Modifier.height(容器高)` 施加强制高度——那样本组件通过 `onSizeChanged` 量到的
 *    「自然高」会恒等于容器高，「内容溢出」永远判不出来（陷阱说明见 `GoalHomeCard.shouldFillHeight`）。
 *    容器高度本身只在第一帧由 0 → 锚点页高（默认顺序下首页首屏是汇总卡，看不到任何高度跳动）。
 * 5. **页内纵向滚动**：每页内容在需要时才套 `verticalScroll`。横向手势归 pager、纵向归页内滚动，
 *    两轴互不抢。滚动口径默认 [needsVerticalScroll]（内容严格高于容器），调用方可用 [needsScroll]
 *    覆盖（首页目标页用它把「≤3 个撑满、>3 个才滚」的规则接进来）。
 * 6. **单页 / 空列表**：不显示指示点，也不引入横向手势——退化成普通卡片（高度仍自然撑开），
 *    此时 [content] 拿到的高度**恒为 [0.dp]**：单页模式没有「锚点页」可供测量，容器高就是 0，
 *    因此**使用方必须按自然高布局**，不要指望这个 0 能变成真实高度（日历 / 目标页的撑满逻辑
 *    在单页模式下自然不生效）。空列表则直接不渲染任何内容。
 *
 * @param items 轮播条目（调用方保证业务顺序；**建议 ≤ 5 张**，指示点数量 = 条目数）
 * @param keyOf 稳定 key：用于「同一张卡的高度只记一次」以及判断配置是否换了
 * @param heightAnchor 容器高度的锚点页判定（首页传「是汇总卡」）；命中多个取第一个，一个都不命中 / 不传时退化取第一页
 * @param needsScroll 某页是否需要页内纵向滚动（自然高, 容器高）；不传时用 [needsVerticalScroll]
 * @param content 单页内容，第二个参数 = 当前锚定容器高度（未量到为 0，单页退化为 0）
 *   （**不要**在里面写死高度：高度由本组件统一测量与固定）
 */
@Composable
fun <T : Any> AppCarousel(
    items: List<T>,
    keyOf: (T) -> Any,
    modifier: Modifier = Modifier,
    heightAnchor: ((T) -> Boolean)? = null,
    needsScroll: ((T, Int, Int) -> Boolean)? = null,
    content: @Composable (T, Dp) -> Unit
) {
    if (items.isEmpty()) return

    // 单页退化：与普通卡片完全一致（无指示点、无横向手势、无锚定高度可撑满）
    if (items.size == 1) {
        content(items.first(), 0.dp)
        return
    }

    val density = LocalDensity.current

    // 每页内容的**自然高度**（px）：在「纵向不限高」下测得（页面里的 wrapContentHeight(unbounded = true)）。
    // 只用于两件事：① 取锚点页（汇总卡）高度当固定容器高；② 判断某页是否需要页内纵向滚动。
    val measuredHeights = remember(items.map(keyOf)) { mutableStateMapOf<Any, Int>() }
    // 高度锚点：优先 [heightAnchor] 命中的卡（首页 = 汇总卡 OverviewCard），一个都不命中时退化取第一页。
    val anchorKey = keyOf(items.firstOrNull { heightAnchor?.invoke(it) == true } ?: items.first())
    // 容器高度 = 锚点页的自然高度并**固定**：用 remember(anchorKey)（而非 items）保证
    // 「增加 / 移除其它页、其它页内容变化」都不会重算它。
    var anchorHeightPx by remember(anchorKey) { mutableIntStateOf(0) }
    val fixedHeight = if (anchorHeightPx > 0) with(density) { anchorHeightPx.toDp() } else null
    val heightModifier = fixedHeight?.let { Modifier.height(it) } ?: Modifier

    val pagerState = rememberPagerState(initialPage = carouselInitialPage(items.size)) {
        carouselPageCount(items.size)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().then(heightModifier)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                // 预组合所有页：改动后它**不再**决定容器高度（高度只取锚点页），但仍要它——
                // 「某页是否需要纵向滚动」必须在用户第一次翻过去之前就算出来，否则第一次翻到更高的页
                // 会先被裁一帧、再由测量结果补上滚动容器。卡片 ≤ 5 张且都很轻，全部预组合的代价可忽略。
                beyondViewportPageCount = items.size - 1,
                // 每页都顶对齐放进动画容器，页间对齐一致（页面自身再顶对齐放置卡片）
                verticalAlignment = Alignment.Top
            ) { page ->
                val item = items[carouselIndex(page, items.size)]
                val key = keyOf(item)
                val naturalHeightPx = measuredHeights[key] ?: 0
                val scrollable = needsScroll?.invoke(item, naturalHeightPx, anchorHeightPx)
                    ?: needsVerticalScroll(naturalHeightPx, anchorHeightPx)
                val pageScrollState = rememberScrollState()
                Box(modifier = Modifier.fillMaxWidth().then(heightModifier)) {
                    // 只有内容确实高于容器时才挂 verticalScroll：内容不高于容器时既没有滚动条，
                    // 也不会产生任何回弹 / 拉伸位移。横向手势归 pager、纵向归这里，两轴互不抢。
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopStart)
                            .then(if (scrollable) Modifier.verticalScroll(pageScrollState) else Modifier)
                    ) {
                        // unbounded：按卡片自己的**自然**高度测量（不受容器当前高度限制），
                        // 否则比容器高的那一页永远量不出真实高度
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight(unbounded = true)
                                .onSizeChanged { size ->
                                    if (measuredHeights[key] != size.height) {
                                        measuredHeights[key] = size.height
                                    }
                                    if (key == anchorKey && anchorHeightPx != size.height) {
                                        anchorHeightPx = size.height
                                    }
                                }
                        ) {
                            content(item, fixedHeight ?: 0.dp)
                        }
                    }
                }
            }
        }
        // 指示点：卡片下方居中；条目数 ≤ 5（由 HomeCarouselConfig.MAX_CARDS 保证）
        CarouselIndicator(
            count = items.size,
            current = carouselIndex(pagerState.currentPage, items.size)
        )
    }
}

/**
 * 某页是否需要**页内纵向滚动**（**纯函数**）：内容自然高度**严格高于**容器高度才滚。
 *
 * 用「严格大于」而不是 `>=`：锚点页自身的内容高度等于容器高度，不能因此多出一个 1px 的可滚动范围
 * （那会让「内容不高于容器时不显示滚动、也没有回弹位移」这条要求退化）。
 * 容器高度还没量到（0）时不滚，避免第一帧挂上不必要的滚动容器。
 */
internal fun needsVerticalScroll(contentHeightPx: Int, containerHeightPx: Int): Boolean =
    containerHeightPx > 0 && contentHeightPx > containerHeightPx

/** 循环轮播的放大倍数：pageCount = 真实页数 × 本值，初始页落在正中那一块，左右各有约一半可滑 */
private const val LOOP_MULTIPLIER = 1000

/**
 * 循环用的 `pageCount`（**纯函数**，便于单测）：单页 / 空列表退化成 1，
 * 其余放大 [multiplier] 倍——大 pageCount + [carouselIndex] 取模就是「无限循环」。
 */
internal fun carouselPageCount(itemCount: Int, multiplier: Int = LOOP_MULTIPLIER): Int =
    if (itemCount <= 1) 1 else itemCount * multiplier

/** 把 pager 的物理页号映射回业务下标（**纯函数**）：取模，负数也能正确回落 */
internal fun carouselIndex(page: Int, itemCount: Int): Int {
    if (itemCount <= 0) return 0
    val mod = page % itemCount
    return if (mod < 0) mod + itemCount else mod
}

/** 初始页：落在正中那一块的第一页（**纯函数**），左右都能滑很久 */
internal fun carouselInitialPage(itemCount: Int, multiplier: Int = LOOP_MULTIPLIER): Int =
    if (itemCount <= 1) 0 else itemCount * (multiplier / 2)

/** 指示点：卡片下方居中，当前页高亮 */
@Composable
private fun CarouselIndicator(count: Int, current: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .semantics { contentDescription = "第 " + (current + 1) + " 张卡片，共 " + count + " 张" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(count) { index ->
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(if (index == current) 8.dp else 6.dp)
                    .clip(CircleShape)
                    .background(
                        if (index == current) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
            )
        }
    }
}
