package app.kilo.ui.components

import app.kilo.i18n.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import app.kilo.ui.theme.numStyle

// ---------- Layout ----------

/**
 * Lets a row reach [horizontal] into its container's padding while reporting its usual width,
 * so its press highlight is wider than its text. Pair it with the same inner padding.
 */
fun Modifier.bleed(horizontal: Dp): Modifier = layout { measurable, constraints ->
    val extra = horizontal.roundToPx()
    val widened = if (constraints.hasBoundedWidth) {
        constraints.copy(minWidth = constraints.minWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra)
    } else {
        constraints
    }
    val placeable = measurable.measure(widened)
    val width = if (constraints.hasBoundedWidth) placeable.width - 2 * extra else placeable.width
    layout(width, placeable.height) { placeable.place(if (constraints.hasBoundedWidth) -extra else 0, 0) }
}

/** The rounded tile behind a row's leading icon. */
@Composable
fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = KiloTheme.colors.ink, container: Color = KiloTheme.colors.surfaceMuted, size: Dp = 32.dp) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = tint)
    }
}

// ---------- Motion ----------

/** A number that rolls to its new value instead of jumping (hero totals). */
@Composable
fun animatedInt(value: Int): Int =
    androidx.compose.animation.core.animateIntAsState(value, androidx.compose.animation.core.tween(600, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "number").value

/** A number that counts up from zero when it first appears, then rolls between values. */
@Composable
fun countUp(value: Int, durationMs: Int = 1000): Int {
    val shown = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(value) {
        shown.animateTo(value.toFloat(), androidx.compose.animation.core.tween(durationMs, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    return kotlin.math.round(shown.value).toInt()
}

/**
 * Floats a block up into place when the screen opens; [index] staggers blocks one after another.
 * For pushed screens that appear once, not for tab roots.
 */
@Composable
fun Modifier.enterUp(index: Int = 0): Modifier {
    val p = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(index * 70L)
        p.animateTo(1f, androidx.compose.animation.core.tween(460, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    return this.graphicsLayer {
        alpha = p.value
        translationY = (1f - p.value) * 28.dp.toPx()
    }
}

/** Rings and bars sweep up from empty when they appear, then glide between values. */
@Composable
fun sweep(value: Float): Float = animatedRatio(value)

@Composable
private fun animatedRatio(value: Float): Float {
    val shown = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(value) {
        shown.animateTo(value, androidx.compose.animation.core.tween(if (shown.value == 0f) 900 else 700, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    return shown.value
}

// ---------- Text ----------

@Composable
fun NumText(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    weight: FontWeight = FontWeight.SemiBold,
) {
    Text(text = text, modifier = modifier, color = color, style = numStyle(size, weight), maxLines = 1)
}

/** "1,800 千卡" with the number in the number font, aligned on the baseline. */
@Composable
fun ValueUnit(
    value: String,
    unit: String,
    valueSize: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    unitColor: Color = KiloTheme.colors.inkMuted,
    unitSize: TextUnit = 12.sp,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        NumText(value, valueSize, Modifier.alignByBaseline(), color = color)
        if (unit.isNotEmpty()) Text(unit, Modifier.alignByBaseline(), color = unitColor, fontSize = unitSize, maxLines = 1)
    }
}

// ---------- Surfaces ----------

@Composable
fun KiloCard(
    modifier: Modifier = Modifier,
    color: Color = KiloTheme.colors.surface,
    radius: Dp = 24.dp,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
    onClick: (() -> Unit)? = null,
    spacing: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(color)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

@Composable
fun HeroCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp),
    spacing: Dp = 18.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = KiloCard(modifier, KiloTheme.colors.hero, 28.dp, padding, onClick, spacing, content)

@Composable
fun Divider(color: Color = KiloTheme.colors.line, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

// ---------- Data viz ----------

@Composable
fun ProgressRing(
    ratio: Float,
    size: Dp,
    stroke: Dp,
    track: Color,
    progress: Color,
    modifier: Modifier = Modifier,
    overColor: Color = KiloTheme.colors.burnStrong,
    /** A soft halo around the arc and a bright knob at its tip, for the hero ring on a dark card. */
    glow: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val shown = animatedRatio(ratio)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val strokePx = stroke.toPx()
            val inset = strokePx / 2
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(inset, inset)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(strokePx))
            // Past 100% the ring keeps going: a full first lap, then the overflow as a second lap on top.
            val clamped = shown.coerceIn(0f, 1f)
            val overflow = (shown - 1f).coerceIn(0f, 1f)
            val arcColor = if (overflow > 0f) overColor else progress
            val lead = if (overflow > 0f) overflow else clamped
            if (glow && lead > 0f) {
                // A cheap blur: wider, fainter arcs under the leading one.
                listOf(2.2f to 0.06f, 1.7f to 0.08f, 1.3f to 0.10f).forEach { (k, a) ->
                    drawArc(arcColor.copy(alpha = a), -90f, 360f * lead, false, topLeft, arcSize, style = Stroke(strokePx * k, cap = StrokeCap.Round))
                }
            }
            if (clamped > 0f) {
                // Once over, the first lap dims so the second reads as going round again.
                val firstLap = if (overflow > 0f) progress.copy(alpha = 0.45f) else progress
                drawArc(firstLap, -90f, 360f * clamped, false, topLeft, arcSize, style = Stroke(strokePx, cap = if (overflow > 0f) StrokeCap.Butt else StrokeCap.Round))
            }
            if (overflow > 0f) {
                // A soft shadow under the overflow's tip makes it sit on top of the first lap.
                val tipAngle = -90f + 360f * overflow
                drawArc(Color.Black.copy(alpha = 0.35f), tipAngle - 4f, 6f, false, topLeft, arcSize, style = Stroke(strokePx * 1.15f, cap = StrokeCap.Round))
                drawArc(overColor, -90f, 360f * overflow, false, topLeft, arcSize, style = Stroke(strokePx, cap = StrokeCap.Round))
            }
            if (glow && lead > 0.02f) {
                val angle = (-90f + 360f * lead) * (kotlin.math.PI.toFloat() / 180f)
                val r = arcSize.width / 2
                val tip = Offset(this.size.width / 2 + r * kotlin.math.cos(angle), this.size.height / 2 + r * kotlin.math.sin(angle))
                drawCircle(Color.White.copy(alpha = 0.9f), strokePx * 0.22f, tip)
            }
        }
        content()
    }
}

@Composable
fun ProgressTrack(
    ratio: Float,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    track: Color = KiloTheme.colors.line,
) {
    val shown = animatedRatio(ratio)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        val w = size.width * shown.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

/** Stacked bar whose segments are drawn against [total]; the rest shows the track. */
@Composable
fun SegmentedBar(
    segments: List<Pair<Float, Color>>,
    total: Float,
    track: Color,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp,
) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (total <= 0f) return@Canvas
        val gap = 2.dp.toPx()
        var x = 0f
        val path = Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, r))
        }
        clipPath(path) {
            segments.filter { it.first > 0f }.forEach { (value, color) ->
                val w = size.width * (value / total).coerceIn(0f, 1f)
                drawRect(color, topLeft = Offset(x, 0f), size = Size(w, size.height))
                x += w + gap
            }
        }
    }
}

/** A small trend line with a soft fill, drawn in from the left; the latest value is marked. */
@Composable
fun Sparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    color: Color = KiloTheme.colors.ink,
    highlight: Color = KiloTheme.colors.lime,
    marker: Boolean = true,
    stroke: Dp = 2.dp,
) {
    val reveal = rememberReveal(values)
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val pad = if (marker) 5.dp.toPx() else 2.dp.toPx()
        val min = values.min()
        val max = values.max()
        val span = (max - min).takeIf { it > 1e-6 } ?: 1.0
        val stepX = (size.width - 2 * pad) / (values.size - 1)
        val points = values.mapIndexed { i, v ->
            Offset(pad + i * stepX, (pad + (max - v) / span * (size.height - 2 * pad)).toFloat())
        }
        val p = reveal.value
        val line = smoothPath(points)
        clipRect(right = pad + (size.width - pad) * p) {
            drawPath(areaUnder(line, points.first().x, points.last().x, size.height), areaBrush(highlight, points.minOf { it.y }, size.height, 0.4f))
            drawPath(line, color, style = Stroke(stroke.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        if (marker && p > 0.9f) {
            val r = 4.5.dp.toPx() * ((p - 0.9f) / 0.1f)
            val last = points.last()
            drawCircle(highlight, r, last)
            drawCircle(color, r, last, style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
fun MacroColumn(label: String, current: Int, target: Int, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = KiloType.label, color = KiloTheme.colors.inkMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            NumText("$current", 20.sp, Modifier.alignByBaseline())
            NumText("/ $target g", 13.sp, Modifier.alignByBaseline(), color = KiloTheme.colors.inkMuted, weight = FontWeight.Medium)
        }
        ProgressTrack(if (target > 0) current.toFloat() / target else 0f, color)
    }
}

/** "● 蛋白质 54 g ● 碳水 59 g ● 脂肪 19 g" — a meal's suggested macros. */
@Composable
fun MacroHint(n: app.kilo.domain.Nutrition, modifier: Modifier = Modifier, includeCarbs: Boolean = true) {
    val c = KiloTheme.colors
    val items = buildList {
        add(Triple(tr("蛋白质", "Protein"), n.proteinG, c.protein))
        if (includeCarbs) add(Triple(tr("碳水", "Carbs"), n.carbsG, c.carbs))
        add(Triple(tr("脂肪", "Fat"), n.fatG, c.fat))
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (label, grams, color) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                Text(label, fontSize = 12.sp, color = KiloTheme.colors.inkMuted, maxLines = 1)
                NumText("${kotlin.math.round(grams).toInt()} g", 12.sp, weight = FontWeight.Medium)
            }
        }
    }
}

// ---------- Buttons ----------

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: ImageVector? = null,
    container: Color = KiloTheme.colors.primaryButton,
    content: Color = KiloTheme.colors.onPrimaryButton,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(shape)
            .background(if (enabled) container else container.copy(alpha = 0.35f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Icon(leading, null, Modifier.size(18.dp), tint = if (container == KiloTheme.colors.lime) content else KiloTheme.colors.lime)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = content, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: Color = KiloTheme.colors.ink,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .height(56.dp)
            .clip(shape)
            .border(1.5.dp, KiloTheme.colors.border, shape)
            .background(KiloTheme.colors.surface)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = textColor.copy(alpha = if (enabled) 1f else 0.4f))
    }
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    numeric: Boolean = false,
) {
    val shape = RoundedCornerShape(18.dp)
    val c = KiloTheme.colors
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .then(if (filled) Modifier.background(c.primaryButton) else Modifier.border(1.5.dp, c.border, shape).background(c.surface))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        val color = if (filled) c.onPrimaryButton else c.ink
        if (numeric) NumText(text, 13.sp, color = color, weight = FontWeight.Medium) else Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    container: Color = KiloTheme.colors.surface,
    tint: Color = KiloTheme.colors.ink,
    outlined: Boolean = false,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(if (outlined) Modifier.border(1.5.dp, KiloTheme.colors.border, CircleShape) else Modifier)
            .background(container)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, Modifier.size(iconSize), tint = tint)
    }
}

// ---------- Rows ----------

@Composable
fun CheckCircle(done: Boolean, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    if (done) {
        Box(modifier.size(28.dp).clip(CircleShape).background(c.lime), contentAlignment = Alignment.Center) {
            Icon(KiloIcons.Check, null, Modifier.size(16.dp), tint = c.onLime)
        }
    } else {
        Box(modifier.size(28.dp).clip(CircleShape).border(2.dp, c.border, CircleShape))
    }
}

/** A task's own icon; done tasks turn lime with a small check. */
@Composable
fun TaskIcon(icon: ImageVector, done: Boolean, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    // Turning done fills the tile with lime and springs the check badge in.
    val badge by androidx.compose.animation.core.animateFloatAsState(
        if (done) 1f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 520f),
        label = "badge",
    )
    val container by androidx.compose.animation.animateColorAsState(if (done) c.lime else c.surfaceMuted, label = "tile")
    val tint by androidx.compose.animation.animateColorAsState(if (done) c.onLime else c.ink, label = "tint")
    Box(modifier.size(36.dp)) {
        IconTile(icon, Modifier.align(Alignment.Center), tint = tint, container = container, size = 36.dp)
        if (badge > 0.01f) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 3.dp, y = 3.dp)
                    .size(16.dp)
                    .graphicsLayer { scaleX = badge; scaleY = badge }
                    .clip(CircleShape).background(c.surface).padding(2.dp).clip(CircleShape).background(c.ink),
                contentAlignment = Alignment.Center,
            ) { Icon(KiloIcons.Check, null, Modifier.size(9.dp), tint = c.lime) }
        }
    }
}

@Composable
fun TaskRow(
    done: Boolean,
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier) {
        if (showDivider) Divider()
        Row(
            modifier = Modifier
                .bleed(10.dp)
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) TaskIcon(icon, done) else CheckCircle(done)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = KiloType.caption, color = KiloTheme.colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (below != null) {
                    Spacer(Modifier.height(5.dp))
                    below()
                }
            }
            trailing()
        }
    }
}

@Composable
fun SettingRow(
    title: String,
    value: String?,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
    titleColor: Color = KiloTheme.colors.ink,
    chevron: Boolean = true,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier) {
        if (showDivider) Divider(modifier = if (icon != null) Modifier.padding(start = 44.dp) else Modifier)
        Row(
            modifier = Modifier
                .bleed(10.dp)
                .fillMaxWidth()
                .height(if (icon != null) 56.dp else 52.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                IconTile(icon, tint = if (titleColor == KiloTheme.colors.ink) KiloTheme.colors.ink else titleColor)
                Spacer(Modifier.width(2.dp))
            }
            // The title keeps its width; a long value gives way and ends in an ellipsis.
            Text(title, style = KiloType.body, color = titleColor, maxLines = 1, softWrap = false)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (value != null) Text(value, style = KiloType.body.copy(fontSize = 14.sp), color = KiloTheme.colors.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing?.invoke()
            if (chevron && onClick != null) Icon(KiloIcons.ChevronRight, null, Modifier.size(16.dp), tint = KiloTheme.colors.inkMuted)
        }
    }
}

@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 4.dp, top = 10.dp), style = KiloType.label.copy(fontWeight = FontWeight.Medium), color = KiloTheme.colors.inkMuted)
}

@Composable
fun SettingGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(KiloTheme.colors.surface).padding(horizontal = 16.dp),
        content = content,
    )
}
