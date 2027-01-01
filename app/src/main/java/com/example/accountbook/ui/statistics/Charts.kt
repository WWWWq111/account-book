package com.example.accountbook.ui.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.components.parseHexColor
import com.example.accountbook.ui.theme.appExpenseColor
import com.example.accountbook.ui.theme.appIncomeColor
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.sqrt
import com.example.accountbook.domain.usecase.CategorySlice

/** 环形图数据切片（金额 + 颜色），与具体业务解耦 */
data class DonutSlice(
    val amount: Long,
    val colorHex: String
)

/**
 * 图表空底/空数据色（2026-09-11 排查修复）：原先是硬编码 `Color(0xFFEEEEEE)`，
 * 深色模式下是一块刺眼的亮灰。改用主题的 surfaceVariant（浅色近似原来的灰、深色自动变深灰）。
 * 取色放在组合期（Canvas 的 draw lambda 是 DrawScope，不能调 MaterialTheme）。
 */
@Composable
@ReadOnlyComposable
private fun chartEmptyColor(): Color = MaterialTheme.colorScheme.surfaceVariant

/**
 * 图表默认的支出/收入色：直接跟随主题取深浅两份（见 Color.kt 的 [appExpenseColor] / [appIncomeColor]），
 * 好处是调用方不传色时也能拿到深色模式下对比足够的颜色，不依赖调用方自己判断主题。
 * 注意：收支语义色一律用 `appExpenseColor()` / `appIncomeColor()`（按当前深浅模式取值），不要写死颜色。
 */
@Composable
@ReadOnlyComposable
private fun defaultExpenseColor(): Color = appExpenseColor()

@Composable
@ReadOnlyComposable
private fun defaultIncomeColor(): Color = appIncomeColor()

/**
 * 通用占比环形图（Donut）。
 *
 * 2026-09-11 清理：原 `holeColor` 参数（默认 `colorScheme.surface`）从未被使用，
 * 也没有任何调用方传过，属误导性死参数，已删除。
 */
@Composable
fun DonutChart(
    slices: List<DonutSlice>,
    modifier: Modifier = Modifier,
    /** 点扇区下钻（R2）：回调该扇区在 [slices] 里的下标；命中判定按角度 + 环带半径 */
    onSliceClick: ((Int) -> Unit)? = null
) {
    val total = slices.sumOf { it.amount }
    // 颜色在组合期解析一次，避免每帧绘制时重复 parseColor
    val colors = remember(slices) { slices.map { parseHexColor(it.colorHex) } }
    val emptyColor = chartEmptyColor()
    Canvas(
        modifier = modifier.then(
            if (onSliceClick == null || total <= 0L) {
                Modifier
            } else {
                Modifier.pointerInput(slices, total) {
                    detectTapGestures { offset ->
                        // 几何与绘制同源（donutGeometry）；pointerInput 里的 size 是 IntSize，转成 Float 再算
                        val geometry = donutGeometry(size.width.toFloat(), size.height.toFloat())
                        val dx = offset.x - geometry.centerX
                        val dy = offset.y - geometry.centerY
                        val distance = sqrt(dx * dx + dy * dy)
                        // 只认圆环本体：点在中间空洞或环外都不算
                        if (distance < geometry.innerRadius || distance > geometry.outerRadius) {
                            return@detectTapGestures
                        }
                        // 与绘制一致：起点在 12 点方向（默认 -90°），顺时针累加
                        val degrees = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        val angle = (degrees - geometry.startDegrees + 360f) % 360f
                        var cumulative = 0f
                        slices.forEachIndexed { index, slice ->
                            val sweep = slice.amount.toFloat() / total * 360f
                            if (angle >= cumulative && angle < cumulative + sweep) {
                                onSliceClick(index)
                                return@detectTapGestures
                            }
                            cumulative += sweep
                        }
                    }
                }
            }
        )
    ) {
        // 2026-10-17 批次 32：描边比例与起始角收敛到 donutGeometry()，绘制与点击命中读同一份，
        // 否则改一次比例只有画的那边动，点击会整体错位（且现象是「偶尔点不准」，极难定位）。
        val geometry = donutGeometry(size.width, size.height)
        val strokeWidth = geometry.strokeWidth
        var startAngle = geometry.startDegrees
        if (total <= 0L || slices.isEmpty()) {
            drawArc(
                color = emptyColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokeWidth),
                topLeft = Offset(strokeWidth, strokeWidth),
                size = Size(size.width - strokeWidth * 2, size.height - strokeWidth * 2)
            )
            return@Canvas
        }
        slices.forEachIndexed { index, slice ->
            val sweep = slice.amount.toFloat() / total * 360f
            drawArc(
                color = colors[index],
                startAngle = startAngle,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = strokeWidth),
                topLeft = Offset(strokeWidth, strokeWidth),
                size = Size(size.width - strokeWidth * 2, size.height - strokeWidth * 2)
            )
            startAngle += sweep
        }
    }
}

/**
 * 分类占比环形图（Donut），基于 CategorySlice 映射为通用切片。
 */
@Composable
fun CategoryDonutChart(
    slices: List<CategorySlice>,
    modifier: Modifier = Modifier,
    /** 点扇区下钻（R2）：回调该扇区在 [slices] 里的下标 */
    onSliceClick: ((Int) -> Unit)? = null
) {
    DonutChart(
        slices = slices.map { DonutSlice(it.amount, it.category.colorHex) },
        modifier = modifier,
        onSliceClick = onSliceClick
    )
}

/** 逐日收支柱状图的一根柱子（同一天的支出与收入） */
data class DailyBar(
    val date: LocalDate,
    val expense: Long,
    val income: Long
)

/**
 * 逐日收支柱状图（**堆叠**，2026-09-10 起取代原「支出/收入各一张图」）：
 * 每天一根柱子，下半段为支出（红）、上半段为收入（绿），两段高度按各自金额比例分配，
 * 整根柱高按当日（支出 + 收入）合计占全月单日合计最大值等比缩放。
 *
 * 两个语义色的默认值按当前主题取深浅两份（2026-09-11 修复深色对比不足）；
 * 调用方仍可显式传入覆盖。
 */
@Composable
fun DailyStackedBarChart(
    data: List<DailyBar>,
    modifier: Modifier = Modifier,
    expenseColor: Color = defaultExpenseColor(),
    incomeColor: Color = defaultIncomeColor(),
    /** 参考虚线（分，2026-10-17 批次 29 / R2）：<=0 或超过量程时不画 */
    referenceLine: Long? = null,
    referenceColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    /** 点柱回调（R2）：点哪根柱回调哪根（粒度由调用方决定：日 / 周） */
    onBarClick: ((DailyBar) -> Unit)? = null
) {
    // 缩放基准：单日（支出 + 收入）合计的最大值
    val max = data.maxOfOrNull { it.expense + it.income } ?: 0L
    val emptyColor = chartEmptyColor()
    Canvas(
        modifier = modifier.then(
            if (onBarClick == null) {
                Modifier
            } else {
                // 2026-10-17 批次 32 修：命中判定补上 y 轴（原来只按 x 命中，点柱子上方的空白
                // 也会打开当天明细；全天为 0 时画布是空矩形，同样点一下就弹）。max 也进 key，
                // 否则数据量程变了而 data 引用没变时会用旧的量程算柱身高度。
                Modifier.pointerInput(data, max) {
                    detectTapGestures { offset ->
                        if (data.isEmpty() || max <= 0L) return@detectTapGestures
                        val slot = size.width.toFloat() / data.size
                        if (slot <= 0f) return@detectTapGestures
                        val index = (offset.x / slot).toInt().coerceIn(0, data.size - 1)
                        val barTotal = data[index].expense + data[index].income
                        if (barTotal <= 0L) return@detectTapGestures
                        // 柱子从底部往上画：只有落在柱身高度内才算命中
                        val barTop = size.height - size.height * barTotal.toFloat() / max
                        if (offset.y < barTop) return@detectTapGestures
                        onBarClick(data[index])
                    }
                }
            }
        )
    ) {
        if (max <= 0L) {
            drawRect(color = emptyColor)
            return@Canvas
        }
        val count = data.size.coerceAtLeast(1)
        val gap = size.width / count * 0.25f
        val barWidth = (size.width / count - gap).coerceAtLeast(1f)
        data.forEachIndexed { index, bar ->
            val left = index * (size.width / count) + gap / 2
            val expenseHeight = size.height * bar.expense.toFloat() / max
            val incomeHeight = size.height * bar.income.toFloat() / max
            // 支出在下、收入在上
            if (expenseHeight > 0f) {
                drawRect(
                    color = expenseColor,
                    topLeft = Offset(left, size.height - expenseHeight),
                    size = Size(barWidth, expenseHeight)
                )
            }
            if (incomeHeight > 0f) {
                drawRect(
                    color = incomeColor,
                    topLeft = Offset(left, size.height - expenseHeight - incomeHeight),
                    size = Size(barWidth, incomeHeight)
                )
            }
        }
        // 参考虚线（R2）：日均 / 周均支出线；画在柱子之上，便于对照
        referenceLine?.let { line ->
            if (line > 0L && line <= max) {
                val y = size.height - size.height * line.toFloat() / max
                drawLine(
                    color = referenceColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                )
            }
        }
    }
}
/**
 * 环形图的几何（2026-10-17 批次 32）：绘制与点击命中**共用同一份**。
 *
 * 绘制把矩形按 strokeWidth 内缩后用同宽度描边，于是环带落在 [innerRadius, outerRadius]：
 * 中心线半径 R = side/2 − stroke，环带 = [R − stroke/2, R + stroke/2]。
 * 以前这段算式在绘制与 pointerInput 里各写一遍，改一个比例就只有一边跟着动。
 */
private data class DonutGeometry(
    val centerX: Float,
    val centerY: Float,
    val strokeWidth: Float,
    val outerRadius: Float,
    val innerRadius: Float,
    val startDegrees: Float
)

private fun donutGeometry(width: Float, height: Float): DonutGeometry {
    val side = minOf(width, height)
    val stroke = side * DONUT_STROKE_FRACTION
    return DonutGeometry(
        centerX = width / 2f,
        centerY = height / 2f,
        strokeWidth = stroke,
        outerRadius = side / 2f - stroke / 2f,
        innerRadius = side / 2f - stroke * 1.5f,
        startDegrees = DONUT_START_DEGREES
    )
}

/** 环带描边占画布短边的比例（原先散落成两处字面量 0.14f） */
private const val DONUT_STROKE_FRACTION = 0.14f

/** 第一片扇区的起始角（12 点方向） */
private const val DONUT_START_DEGREES = -90f
