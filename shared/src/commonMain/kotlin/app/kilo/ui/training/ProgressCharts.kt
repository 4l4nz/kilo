package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.training.TrainingStats
import app.kilo.ui.components.ChartHits
import app.kilo.ui.components.areaBrush
import app.kilo.ui.components.areaUnder
import app.kilo.ui.components.chartScrub
import app.kilo.ui.components.drawBar
import app.kilo.ui.components.drawBubble
import app.kilo.ui.components.drawGuide
import app.kilo.ui.components.drawMarker
import app.kilo.ui.components.rememberReveal
import app.kilo.ui.components.smoothPath
import app.kilo.ui.components.staggered
import app.kilo.ui.theme.KiloTheme
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.max
import kotlin.math.min

/**
 * A half year of training days, Monday at the top, one column per week, deeper lime for longer
 * sessions (openGym Heatmap). Tap a day to read it.
 */
@Composable
fun ActivityHeatmap(minutes: Map<LocalDate, Int>, today: LocalDate, weeks: Int, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    val measurer = rememberTextMeasurer()
    val numFont = KiloTheme.numFont
    val label = TextStyle(fontSize = 10.sp, color = c.inkMuted)
    val start = today.minus(today.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY).minus((weeks - 1) * 7, DateTimeUnit.DAY)
    val reveal = rememberReveal(minutes.size, durationMs = 700, linear = true)
    val selected = remember { mutableStateOf<LocalDate?>(null) }
    val haptics = LocalHapticFeedback.current
    val geometry = remember { FloatArray(3) } // top, cell, gap

    Canvas(
        modifier
            .fillMaxWidth()
            .height(110.dp)
            .semantics { contentDescription = tr("训练日历", "Training calendar") }
            .pointerInput(start) {
                detectTapGestures { o ->
                    val (top, cell, gap) = Triple(geometry[0], geometry[1], geometry[2])
                    if (cell <= 0f) return@detectTapGestures
                    val w = (o.x / (cell + gap)).toInt()
                    val d = ((o.y - top) / (cell + gap)).toInt()
                    if (o.y < top || w !in 0 until weeks || d !in 0 until 7) return@detectTapGestures
                    val day = start.plus(w * 7 + d, DateTimeUnit.DAY)
                    if (day > today || day == selected.value) {
                        selected.value = null
                    } else {
                        selected.value = day
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    }
                }
            },
    ) {
        val top = 14.dp.toPx()
        val gap = 2.5.dp.toPx()
        val cell = min((size.width - gap * (weeks - 1)) / weeks, (size.height - top - gap * 6) / 7)
        geometry[0] = top
        geometry[1] = cell
        geometry[2] = gap
        var lastMonth = -1
        val p = reveal.value
        var selectedAt: Offset? = null
        for (w in 0 until weeks) {
            val monday = start.plus(w * 7, DateTimeUnit.DAY)
            val x = w * (cell + gap)
            if (monday.monthNumber != lastMonth && w < weeks - 2) {
                lastMonth = monday.monthNumber
                drawText(measurer, tr("${monday.monthNumber}月", "${app.kilo.domain.DateText.monthShort(monday)}"), Offset(x, 0f), label)
            }
            // Columns come in from the left.
            val colP = staggered(p, w, weeks, spread = 0.7f)
            for (d in 0 until 7) {
                val day = monday.plus(d, DateTimeUnit.DAY)
                if (day > today) continue
                val m = minutes[day] ?: 0
                val color = when {
                    m <= 0 -> c.line
                    m < 30 -> c.lime.copy(alpha = 0.4f)
                    m < 60 -> c.lime.copy(alpha = 0.7f)
                    else -> c.lime
                }
                val y = top + d * (cell + gap)
                val s = cell * (0.5f + 0.5f * colP)
                val inset = (cell - s) / 2
                drawRoundRect(color.copy(alpha = color.alpha * colP), Offset(x + inset, y + inset), Size(s, s), CornerRadius(s * 0.28f))
                if (day == today) {
                    drawRoundRect(c.ink, Offset(x, y), Size(cell, cell), CornerRadius(cell * 0.28f), style = Stroke(1.2.dp.toPx()))
                }
                if (day == selected.value) {
                    drawRoundRect(c.ink, Offset(x - 1.dp.toPx(), y - 1.dp.toPx()), Size(cell + 2.dp.toPx(), cell + 2.dp.toPx()), CornerRadius(cell * 0.3f), style = Stroke(2.dp.toPx()))
                    selectedAt = Offset(x + cell / 2, y)
                }
            }
        }
        val day = selected.value
        val at = selectedAt
        if (day != null && at != null) {
            val m = minutes[day] ?: 0
            drawBubble(
                measurer, c, numFont,
                value = if (m > 0) tr("$m 分钟", "$m min") else tr("休息", "Rest"),
                caption = tr("${day.monthNumber}月${day.dayOfMonth}日", "${app.kilo.domain.DateText.monthDay(day)}"),
                anchor = Offset(at.x, if (at.y - top > 40.dp.toPx()) at.y else at.y + cell),
            )
        }
    }
}

/**
 * Weekly bars growing in one after another, the average of the finished weeks as a dashed line.
 * The selected week (the current one until you tap another) is dark and carries its value.
 */
@Composable
fun WeekBars(
    values: List<Double>,
    labels: List<String>,
    format: (Double) -> String,
    modifier: Modifier = Modifier,
    height: Dp = 160.dp,
    currentLabel: String? = tr("本周", "This week"),
) {
    val c = KiloTheme.colors
    val measurer = rememberTextMeasurer()
    val numFont = KiloTheme.numFont
    val small = TextStyle(fontSize = 10.sp, color = c.inkMuted)
    val smallStrong = TextStyle(fontSize = 10.sp, color = c.ink, fontWeight = FontWeight.Medium)
    val valueStyle = TextStyle(fontSize = 12.sp, color = c.ink, fontFamily = numFont, fontWeight = FontWeight.Bold)
    val reveal = rememberReveal(values, durationMs = 900, linear = true)
    val hits = remember { ChartHits() }
    val selected = remember(values.size) { mutableStateOf<Int?>(null) }
    val haptics = LocalHapticFeedback.current

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = tr("每周统计", "Weekly stats") }
            .chartScrub(hits, selected, haptics),
    ) {
        if (values.isEmpty()) return@Canvas
        val top = 22.dp.toPx()
        val bottom = size.height - 18.dp.toPx()
        val n = values.size
        val gap = 7.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        val maxV = max(values.max(), 1e-9)
        val sel = selected.value?.takeIf { it in values.indices } ?: (n - 1)
        hits.xs = FloatArray(n) { it * (w + gap) + w / 2 }
        fun barTop(v: Double, k: Float) = bottom - ((bottom - top) * (v / maxV)).toFloat() * k

        drawLine(c.line, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())

        // Average of the finished weeks that had training
        val finished = values.dropLast(1).filter { it > 0 }
        val p = reveal.value
        if (finished.size >= 3) {
            val avg = finished.average()
            val ay = barTop(avg, 1f)
            val a = ((p - 0.6f) / 0.4f).coerceIn(0f, 1f)
            drawLine(
                c.inkMuted.copy(alpha = 0.6f * a), Offset(0f, ay), Offset(size.width, ay),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
            val t = measurer.measure(tr("平均 ${format(avg)}", "Avg ${format(avg)}"), small)
            val padH = 5.dp.toPx()
            val ty = (ay - t.size.height - 3.dp.toPx()).coerceAtLeast(0f)
            drawRoundRect(c.surface.copy(alpha = 0.9f * a), Offset(0f, ty - 1.dp.toPx()), Size(t.size.width + padH * 2, t.size.height + 2.dp.toPx()), CornerRadius(4.dp.toPx()))
            drawText(t, topLeft = Offset(padH, ty), alpha = a)
        }

        values.forEachIndexed { i, v ->
            val x = i * (w + gap)
            val k = staggered(p, i, n)
            val color = if (i == sel) c.ink else c.inkMuted.copy(alpha = 0.22f)
            if (v > 0) drawBar(color, x, w, min(barTop(v, k), bottom - 2.dp.toPx() * k), bottom, 6.dp.toPx())
        }

        // The selected week's value above its bar
        val sv = values[sel]
        val sx = sel * (w + gap)
        val valueText = measurer.measure(format(sv), valueStyle)
        val vy = (barTop(sv, staggered(p, sel, n)) - valueText.size.height - 4.dp.toPx()).coerceAtLeast(0f)
        drawText(valueText, topLeft = Offset((sx + w / 2 - valueText.size.width / 2).coerceIn(0f, size.width - valueText.size.width), vy))

        // X labels every other week, ending on the current one; the selected week always labelled.
        var shown = (0 until n).filter { it % 2 == (n - 1) % 2 }.toSet()
        if (sel !in shown) shown = shown - setOf(sel - 1, sel + 1) + sel
        shown.forEach { i ->
            val text = if (i == n - 1 && currentLabel != null) currentLabel else labels.getOrElse(i) { "" }
            val t = measurer.measure(text, if (i == sel) smallStrong else small)
            val x = i * (w + gap)
            drawText(t, topLeft = Offset((x + w / 2 - t.size.width / 2).coerceIn(0f, size.width - t.size.width), bottom + 3.dp.toPx()))
        }
    }
}

/**
 * One number per workout over time: a smooth line over a soft fill, the latest point marked.
 * Tap or drag to read a workout.
 */
@Composable
fun SeriesChart(points: List<TrainingStats.Point>, unit: String, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    val measurer = rememberTextMeasurer()
    val numFont = KiloTheme.numFont
    val small = TextStyle(fontSize = 10.sp, color = c.inkMuted, fontFamily = numFont)
    val reveal = rememberReveal(points)
    val hits = remember { ChartHits() }
    val selected = remember(points) { mutableStateOf<Int?>(null) }
    val haptics = LocalHapticFeedback.current

    Canvas(
        modifier
            .fillMaxWidth()
            .height(190.dp)
            .semantics { contentDescription = tr("趋势", "Trend") }
            .chartScrub(hits, selected, haptics),
    ) {
        if (points.isEmpty()) return@Canvas
        val left = 34.dp.toPx()
        val right = size.width - 8.dp.toPx()
        val top = 12.dp.toPx()
        val bottom = size.height - 18.dp.toPx()
        val minV = points.minOf { it.value }
        val maxV = points.maxOf { it.value }
        val pad = max((maxV - minV) * 0.15, 1.0)
        val lo = minV - pad
        val hi = maxV + pad
        val d0 = points.first().day.toEpochDays()
        val d1 = max(points.last().day.toEpochDays(), d0 + 1)
        fun x(day: LocalDate) = left + (right - left) * (day.toEpochDays() - d0).toFloat() / (d1 - d0)
        fun y(v: Double) = (bottom - (bottom - top) * ((v - lo) / (hi - lo))).toFloat()
        hits.xs = FloatArray(points.size) { x(points[it].day) }

        listOf(hi - pad, lo + pad).distinct().forEach { v ->
            drawLine(c.line, Offset(left, y(v)), Offset(right, y(v)), 1.dp.toPx())
            val t = measurer.measure(app.kilo.domain.NumberText.oneDecimalTrim(v), small)
            drawText(t, topLeft = Offset(0f, y(v) - t.size.height / 2))
        }

        val offsets = points.map { Offset(x(it.day), y(it.value)) }
        val p = reveal.value
        clipRect(left = 0f, top = 0f, right = left + (right - left) * p + 8.dp.toPx(), bottom = size.height) {
            val line = smoothPath(offsets)
            if (offsets.size >= 2) {
                drawPath(areaUnder(line, offsets.first().x, offsets.last().x, bottom), areaBrush(c.lime, offsets.minOf { it.y }, bottom))
            }
            drawPath(line, c.ink, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (offsets.size <= 30) offsets.forEach { drawCircle(c.surface, 3.2.dp.toPx(), it); drawCircle(c.ink, 3.2.dp.toPx(), it, style = Stroke(1.8.dp.toPx())) }
        }

        val sel = selected.value?.takeIf { it in points.indices }
        if (sel != null) {
            val at = offsets[sel]
            drawGuide(at.x, top, bottom, c.inkMuted.copy(alpha = 0.5f))
            drawMarker(at, c, radius = 5.dp.toPx())
            val day = points[sel].day
            drawBubble(
                measurer, c, numFont,
                value = app.kilo.domain.NumberText.oneDecimalTrim(points[sel].value) + " " + unit,
                caption = tr("${day.monthNumber}月${day.dayOfMonth}日", "${app.kilo.domain.DateText.monthDay(day)}"),
                anchor = at,
                minX = left,
                maxX = right,
            )
        } else if (p > 0.9f) {
            drawMarker(offsets.last(), c, radius = 5.5.dp.toPx() * ((p - 0.9f) / 0.1f))
        }

        val first = measurer.measure("${points.first().day.monthNumber}/${points.first().day.dayOfMonth}", small)
        drawText(first, topLeft = Offset(left, bottom + 4.dp.toPx()))
        val last = measurer.measure("${points.last().day.monthNumber}/${points.last().day.dayOfMonth}", small)
        drawText(last, topLeft = Offset(right - last.size.width, bottom + 4.dp.toPx()))
        val u = measurer.measure(unit, small)
        drawText(u, topLeft = Offset(0f, bottom + 4.dp.toPx()))
    }
}
