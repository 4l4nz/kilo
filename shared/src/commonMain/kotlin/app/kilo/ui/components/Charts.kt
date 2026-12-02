package app.kilo.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.ui.theme.KiloColors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A monotone cubic through [points] (Fritsch–Carlson): smooth like a hand-drawn curve but never
 * bulging past the data, so a flat week stays flat. Points must be sorted by x.
 */
fun smoothPath(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points[0].x, points[0].y)
    val n = points.size
    if (n == 1) return path
    if (n == 2) {
        path.lineTo(points[1].x, points[1].y)
        return path
    }
    val dx = FloatArray(n - 1) { points[it + 1].x - points[it].x }
    val slope = FloatArray(n - 1) { if (dx[it] == 0f) 0f else (points[it + 1].y - points[it].y) / dx[it] }
    val tangent = FloatArray(n)
    tangent[0] = slope[0]
    tangent[n - 1] = slope[n - 2]
    for (i in 1 until n - 1) {
        tangent[i] = if (slope[i - 1] * slope[i] <= 0f) {
            0f
        } else {
            val w1 = 2 * dx[i] + dx[i - 1]
            val w2 = dx[i] + 2 * dx[i - 1]
            (w1 + w2) / (w1 / slope[i - 1] + w2 / slope[i])
        }
    }
    for (i in 0 until n - 1) {
        val h = dx[i] / 3
        path.cubicTo(
            points[i].x + h, points[i].y + tangent[i] * h,
            points[i + 1].x - h, points[i + 1].y - tangent[i + 1] * h,
            points[i + 1].x, points[i + 1].y,
        )
    }
    return path
}

/** The area between [line] and [bottom], for the soft fill under a curve. */
fun areaUnder(line: Path, firstX: Float, lastX: Float, bottom: Float): Path = Path().apply {
    addPath(line)
    lineTo(lastX, bottom)
    lineTo(firstX, bottom)
    close()
}

/** Fill under a curve: the accent fading out towards the axis. */
fun areaBrush(color: Color, top: Float, bottom: Float, strength: Float = 0.45f): Brush =
    Brush.verticalGradient(listOf(color.copy(alpha = strength), color.copy(alpha = 0f)), startY = top, endY = bottom)

/**
 * 0 → 1 once per [key], read inside the draw block so only the canvas redraws. Charts draw
 * themselves in from the left with it, bars grow with it.
 */
@Composable
fun rememberReveal(key: Any?, durationMs: Int = 900, linear: Boolean = false): Animatable<Float, *> {
    val reveal = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        reveal.animateTo(1f, tween(durationMs, easing = if (linear) LinearEasing else FastOutSlowInEasing))
    }
    return reveal
}

/** Where each data point landed on the last draw; the touch handler looks them up. */
class ChartHits {
    var xs: FloatArray = FloatArray(0)
}

/**
 * Tap a chart to read a point, drag sideways to scrub through them with a light tick per point.
 * Tapping the selected point again clears it. Vertical drags still scroll the page.
 */
fun Modifier.chartScrub(hits: ChartHits, selected: MutableState<Int?>, haptics: HapticFeedback): Modifier {
    fun nearest(x: Float): Int? {
        val xs = hits.xs
        if (xs.isEmpty()) return null
        var best = 0
        for (i in xs.indices) if (abs(xs[i] - x) < abs(xs[best] - x)) best = i
        return best
    }
    fun select(index: Int?) {
        if (index != null && selected.value != index) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        selected.value = index
    }
    return this
        .pointerInput(hits) {
            detectTapGestures { offset ->
                val i = nearest(offset.x)
                if (i != null && i == selected.value) selected.value = null else select(i)
            }
        }
        .pointerInput(hits) {
            detectHorizontalDragGestures(onDragStart = { select(nearest(it.x)) }) { change, _ ->
                change.consume()
                select(nearest(change.position.x))
            }
        }
}

/** Eased progress of item [index] of [count] when they start one after another across [reveal]. */
fun staggered(reveal: Float, index: Int, count: Int, spread: Float = 0.4f): Float {
    val start = if (count <= 1) 0f else spread * index / (count - 1)
    return FastOutSlowInEasing.transform(((reveal - start) / (1f - spread)).coerceIn(0f, 1f))
}

/** A dashed vertical guide at [x] from [top] to [bottom]. */
fun DrawScope.drawGuide(x: Float, top: Float, bottom: Float, color: Color) {
    drawLine(
        color, Offset(x, top), Offset(x, bottom),
        strokeWidth = 1.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
    )
}

/** The point marker: accent fill, ink ring, and a soft halo behind it. */
fun DrawScope.drawMarker(center: Offset, c: KiloColors, radius: Float = 5.5.dp.toPx(), halo: Boolean = true) {
    if (halo) drawCircle(c.lime.copy(alpha = 0.35f), radius * 2f, center)
    drawCircle(c.lime, radius, center)
    drawCircle(c.ink, radius, center, style = androidx.compose.ui.graphics.drawscope.Stroke(2.2.dp.toPx()))
}

/**
 * A dark label above (or, without room, below) [anchor]: the value in the number font and a
 * smaller line under it. Kept inside [minX]..[maxX].
 */
fun DrawScope.drawBubble(
    measurer: TextMeasurer,
    c: KiloColors,
    numFont: FontFamily,
    value: String,
    caption: String?,
    anchor: Offset,
    minX: Float = 0f,
    maxX: Float = size.width,
    minY: Float = 0f,
) {
    val title = measurer.measure(value, TextStyle(fontSize = 13.sp, fontFamily = numFont, fontWeight = FontWeight.Bold, color = c.onHero))
    val sub = caption?.let { measurer.measure(it, TextStyle(fontSize = 10.sp, color = c.onHeroMuted)) }
    val padH = 8.dp.toPx()
    val padV = 5.dp.toPx()
    val w = max(title.size.width, sub?.size?.width ?: 0) + padH * 2
    val h = title.size.height + (sub?.size?.height ?: 0) + padV * 2
    val gap = 12.dp.toPx()
    val x = (anchor.x - w / 2).coerceIn(minX, max(minX, maxX - w))
    val y = if (anchor.y - gap - h >= minY) anchor.y - gap - h else anchor.y + gap
    drawRoundRect(c.hero, Offset(x, y), Size(w, h), CornerRadius(8.dp.toPx()))
    drawText(title, topLeft = Offset(x + (w - title.size.width) / 2, y + padV))
    if (sub != null) drawText(sub, topLeft = Offset(x + (w - sub.size.width) / 2, y + padV + title.size.height))
}

/** Top-rounded bar standing on [bottom]. */
fun DrawScope.drawBar(color: Color, x: Float, width: Float, top: Float, bottom: Float, radius: Float) {
    val h = bottom - top
    if (h <= 0f) return
    val r = min(radius, min(width / 2, h))
    val path = Path().apply {
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                left = x, top = top, right = x + width, bottom = bottom,
                topLeftCornerRadius = CornerRadius(r, r), topRightCornerRadius = CornerRadius(r, r),
                bottomRightCornerRadius = CornerRadius.Zero, bottomLeftCornerRadius = CornerRadius.Zero,
            ),
        )
    }
    drawPath(path, color)
}
