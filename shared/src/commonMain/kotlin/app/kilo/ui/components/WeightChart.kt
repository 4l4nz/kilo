package app.kilo.ui.components

import app.kilo.i18n.tr
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.ChartAxis
import app.kilo.domain.DayWeight
import app.kilo.domain.NumberText
import app.kilo.ui.theme.KiloTheme
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import kotlin.math.roundToInt
import kotlin.math.max
import kotlin.math.min

/**
 * Daily weights as dots, the 7-day trend as a smooth line over a soft fill, the goal as a dashed
 * line (PRD BD-04). Tap or drag to read a day. [fromDay]..[toDay] is the visible range in epoch days.
 */
@Composable
fun WeightChart(
    points: List<DayWeight>,
    trend: List<DayWeight>,
    goalKg: Double?,
    fromDay: Int,
    toDay: Int,
    modifier: Modifier = Modifier,
) {
    val c = KiloTheme.colors
    val measurer = rememberTextMeasurer()
    val numFont = KiloTheme.numFont
    val labelStyle = TextStyle(fontSize = 11.sp, color = c.inkMuted, fontFamily = numFont)
    val goalStyle = TextStyle(fontSize = 11.sp, color = c.positive)
    val tagStyle = TextStyle(fontSize = 12.sp, color = c.lime, fontFamily = numFont, fontWeight = FontWeight.Bold)
    val u = LocalUnits.current
    val description = points.lastOrNull()?.let { tr("体重趋势，最新 ${u.weightText(it.kg)} ${u.weightLabel}", "Weight trend, latest ${u.weightText(it.kg)} ${u.weightLabel}") } ?: tr("体重趋势", "Weight trend")
    val reveal = rememberReveal(Triple(fromDay, toDay, points.size))
    val hits = remember { ChartHits() }
    val selected = remember(fromDay, toDay, points.size) { mutableStateOf<Int?>(null) }
    val haptics = LocalHapticFeedback.current
    val today = remember { kotlinx.datetime.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date.toEpochDays() }

    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
    // What the two marks are: the dots are each day's weigh-in, the line the 7-day average.
    if (trend.size >= 2) ChartLegend()
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(210.dp)
            .semantics { contentDescription = description }
            .chartScrub(hits, selected, haptics),
    ) {
        if (points.isEmpty()) return@Canvas

        // The axis runs in the display unit and hugs the readings, so a change of half a kilo still
        // shows. A distant goal stays off the axis and is pointed at from the top corner instead.
        val readings = (points.map { it.kg } + trend.map { it.kg }).map(u::weight)
        val goal = goalKg?.let(u::weight)
        val axis = ChartAxis.hugging(readings.min(), readings.max(), goal)
        val lo = axis.lo
        val hi = axis.hi
        val goalOnAxis = goal != null && goal in lo..hi
        val labels = (0..axis.lines).map { i ->
            val v = lo + axis.step * i
            v to (if (axis.step >= 1) v.roundToInt().toString() else NumberText.oneDecimal(v))
        }
        val labelLayouts = labels.map { measurer.measure(it.second, labelStyle) }

        val left = (labelLayouts.maxOf { it.size.width } + 6.dp.toPx()).coerceAtLeast(26.dp.toPx())
        val right = size.width - 8.dp.toPx()
        val top = if (goal != null && !goalOnAxis) 26.dp.toPx() else 14.dp.toPx()
        val bottom = size.height - 22.dp.toPx()
        val span = max(1, toDay - fromDay)
        fun x(day: Int) = left + (right - left) * ((day - fromDay).toFloat() / span)
        fun yv(v: Double) = (bottom - (bottom - top) * ((v - lo) / (hi - lo))).toFloat()
        fun y(kg: Double) = yv(u.weight(kg))
        hits.xs = FloatArray(points.size) { x(points[it].epochDay) }

        // Grid and y labels
        labels.forEachIndexed { i, (v, _) ->
            val yy = yv(v)
            drawLine(c.line, Offset(left, yy), Offset(right, yy), strokeWidth = 1.dp.toPx())
            val layout = labelLayouts[i]
            drawText(layout, topLeft = Offset(0f, yy - layout.size.height / 2f))
        }

        // Goal: a dashed line when it sits on the axis, otherwise a pointer in the top corner.
        if (goalKg != null && goal != null) {
            if (goalOnAxis) {
                val gy = yv(goal)
                drawLine(
                    c.positive, Offset(left, gy), Offset(right, gy),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                )
                val layout = measurer.measure(tr("目标 ${u.weightText(goalKg)}", "Goal ${u.weightText(goalKg)}"), goalStyle)
                val ly = if (gy - layout.size.height - 2.dp.toPx() > top) gy - layout.size.height - 2.dp.toPx() else gy + 2.dp.toPx()
                drawText(layout, topLeft = Offset(right - layout.size.width, ly))
            } else {
                val layout = measurer.measure(tr("目标 ${u.weightText(goalKg)} ${if (goal < lo) "↓" else "↑"}", "Goal ${u.weightText(goalKg)} ${if (goal < lo) "↓" else "↑"}"), goalStyle)
                drawText(layout, topLeft = Offset(right - layout.size.width, 0f))
            }
        }

        val p = reveal.value
        val trendPoints = trend.map { Offset(x(it.epochDay), y(it.kg)) }
        clipRect(left = 0f, top = 0f, right = left + (right - left) * p + 8.dp.toPx(), bottom = size.height) {
            // Trend: fill, then the line over it
            if (trendPoints.size >= 2) {
                val line = smoothPath(trendPoints)
                val highest = trendPoints.minOf { it.y }
                // The fill fades out a short way under the line: the axis often reaches down to the goal.
                drawPath(areaUnder(line, trendPoints.first().x, trendPoints.last().x, bottom), areaBrush(c.lime, highest, min(bottom, highest + 96.dp.toPx()), 0.4f))
                // Raw readings sit between the fill and the line.
                points.forEach { drawCircle(c.border, 2.8.dp.toPx(), Offset(x(it.epochDay), y(it.kg))) }
                drawPath(line, c.ink, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            } else {
                points.forEach { drawCircle(c.border, 2.8.dp.toPx(), Offset(x(it.epochDay), y(it.kg))) }
            }
        }

        val sel = selected.value?.takeIf { it in points.indices }
        if (sel != null) {
            val point = points[sel]
            val at = Offset(x(point.epochDay), y(point.kg))
            drawGuide(at.x, top, bottom, c.inkMuted.copy(alpha = 0.5f))
            drawMarker(at, c, radius = 5.dp.toPx())
            val date = LocalDate.fromEpochDays(point.epochDay)
            val trendKg = trend.firstOrNull { it.epochDay == point.epochDay }?.kg
            drawBubble(
                measurer, c, numFont,
                value = "${u.weightText(point.kg)} ${u.weightLabel}",
                caption = tr("${date.monthNumber}月${date.dayOfMonth}日", "${app.kilo.domain.DateText.monthDay(date)}") + (trendKg?.let { tr(" · 趋势 ${u.weightText(it)}", " · trend ${u.weightText(it)}") } ?: ""),
                anchor = at,
                minX = left,
                maxX = right,
            )
        } else if (p > 0.85f) {
            // Latest reading tag, faded in as the line arrives
            val alpha = ((p - 0.85f) / 0.15f).coerceIn(0f, 1f)
            val last = points.last()
            val lx = x(last.epochDay)
            val lyPoint = y(last.kg)
            // Says which day it is, so it doesn't read as the trend's value at the line's end.
            val day = if (last.epochDay == today) tr("今天", "Today") else LocalDate.fromEpochDays(last.epochDay).let { "${it.monthNumber}/${it.dayOfMonth}" }
            val tag = measurer.measure("$day ${u.weightText(last.kg)}", tagStyle)
            val padH = 6.dp.toPx()
            val padV = 3.dp.toPx()
            val tagW = tag.size.width + padH * 2
            val tagH = tag.size.height + padV * 2
            val tagX = min(max(lx - tagW / 2, left), right - tagW)
            val tagY = if (lyPoint + 12.dp.toPx() + tagH < bottom) lyPoint + 12.dp.toPx() else lyPoint - 12.dp.toPx() - tagH
            drawRoundRect(c.hero.copy(alpha = alpha), Offset(tagX, tagY), Size(tagW, tagH), CornerRadius(6.dp.toPx()))
            drawText(tag, topLeft = Offset(tagX + padH, tagY + padV), alpha = alpha)
            drawMarker(Offset(lx, lyPoint), c, radius = 6.dp.toPx() * alpha)
        }

        // X labels: start, middle, end
        val labelDays = listOf(fromDay, fromDay + span / 2, toDay).distinct()
        labelDays.forEachIndexed { index, day ->
            val date = LocalDate.fromEpochDays(day)
            val layout = measurer.measure("${date.monthNumber}/${date.dayOfMonth}", labelStyle)
            val lxText = when (index) {
                0 -> left
                labelDays.lastIndex -> right - layout.size.width
                else -> x(day) - layout.size.width / 2
            }
            drawText(layout, topLeft = Offset(lxText, bottom + 6.dp.toPx()))
        }
    }
    }
}

@Composable
private fun ChartLegend() {
    val c = KiloTheme.colors
    androidx.compose.foundation.layout.Row(
        Modifier.padding(start = 2.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.foundation.layout.Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.border))
        androidx.compose.material3.Text(tr("每日称重", "Daily weigh-ins"), fontSize = 11.sp, color = c.inkMuted)
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        androidx.compose.foundation.layout.Box(Modifier.width(14.dp).height(2.6.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(c.ink))
        androidx.compose.material3.Text(tr("7 天趋势", "7-day trend"), fontSize = 11.sp, color = c.inkMuted)
    }
}
