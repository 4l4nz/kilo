package app.kilo.ui.body

import app.kilo.i18n.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.BmiClass
import app.kilo.domain.BodyMetrics
import app.kilo.domain.NumberText
import app.kilo.ui.components.LocalUnits
import app.kilo.ui.components.SwipeToDelete
import app.kilo.ui.components.CenteredNote
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Divider
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.NumText
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.components.TabScreen
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.components.WeightChart
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import app.kilo.ui.today.WeightEntryDialog
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.abs

private const val COLLAPSED_RECORDS = 5

@Composable
fun BodyScreen(onOpenSources: () -> Unit) {
    val u = LocalUnits.current
    val vm: BodyViewModel = koinViewModel()
    val s by vm.state.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    val undo by vm.undo.collectAsState()
    val c = KiloTheme.colors
    androidx.compose.runtime.LaunchedEffect(undo) {
        val shown = undo ?: return@LaunchedEffect
        kotlinx.coroutines.delay(5_000)
        vm.dismissUndo(shown)
    }

    Box(Modifier.fillMaxSize()) {
    TabScreen(
        title = tr("身体", "Body"),
        actions = {
            CircleIconButton(KiloIcons.Scale, tr("体重秤与数据源", "Scales & data sources"), onOpenSources)
            CircleIconButton(KiloIcons.Plus, tr("记录体重", "Log weight"), { adding = true }, container = c.hero, tint = c.lime)
        },
    ) {
        val latest = s.latest
        if (latest == null) {
            app.kilo.ui.components.EmptyState(KiloIcons.Scale, tr("还没有体重记录", "No weight logged yet"))
            return@TabScreen
        }
        HeroCard(s, latest)
        KiloCard(spacing = 10.dp, padding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp)) {
            SegmentedControl(ChartRange.entries.map { it.label }, s.range.ordinal, { vm.setRange(ChartRange.entries[it]) })
            WeightChart(s.chartPoints, s.chartTrend, s.goal?.targetKg, s.chartFrom, s.chartTo)
        }
        s.goal?.let { GoalCard(it) }
        s.bmi?.let { bmi -> BmiCard(bmi, s.bmiClass ?: BodyMetrics.bmiClass(bmi)) }
        MetricsCard(s, onRecordFat = { adding = true })
        s.composition?.let { CompositionCard(it) }
        RecordsCard(
            records = if (showAll) s.records else s.records.take(COLLAPSED_RECORDS),
            canExpand = s.records.size > COLLAPSED_RECORDS,
            expanded = showAll,
            onToggle = { showAll = !showAll },
            onDelete = { vm.delete(it) },
        )
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = undo != null,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp),
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 },
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it / 2 },
    ) {
        var last by remember { mutableStateOf("") }
        undo?.let { last = it.text }
        app.kilo.ui.components.UndoBar(last, vm::undoDelete)
    }
    }

    if (adding) {
        WeightEntryDialog(s.latest?.kg, onDismiss = { adding = false }, withBodyFat = true) { kg, fat, at ->
            vm.add(kg, fat, at)
            adding = false
        }
    }
}

@Composable
private fun HeroCard(s: BodyUiState, latest: BodyRecord) {
    val u = LocalUnits.current
    val c = KiloTheme.colors
    KiloCard(padding = PaddingValues(horizontal = 20.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ValueUnit(u.weightText(latest.kg), u.weightLabel, 56.sp, unitSize = 16.sp)
                Text("${latest.dateLabel} ${latest.timeLabel} · ${latest.source}", style = KiloType.caption, color = c.inkMuted)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                s.trendKg?.let { SideStat(tr("趋势", "Trend"), u.weightText(it), c.ink) }
                s.weeklyChangeKg?.let { SideStat(tr("本周", "This week"), u.weightChange(it), if (it <= 0) c.positive else c.ink) }
            }
        }
    }
}

@Composable
private fun SideStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.End) {
        Text(label, style = KiloType.caption, color = KiloTheme.colors.inkMuted)
        ValueUnit(value, LocalUnits.current.weightLabel, 18.sp, color = color)
    }
}

@Composable
private fun GoalCard(g: GoalProgress) {
    val u = LocalUnits.current
    val c = KiloTheme.colors
    KiloCard(spacing = 14.dp) {
        Text(tr("${g.typeLabel}目标", "${g.typeLabel} goal"), style = KiloType.cardTitle)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val track = c.line
            val fill = c.ink
            val marker = c.lime
            val fraction = app.kilo.ui.components.sweep(g.fraction)
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                val h = 6.dp.toPx()
                val top = (size.height - h) / 2
                drawRoundRect(track, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
                val x = size.width * fraction
                if (x > 0f) drawRoundRect(fill, Offset(0f, top), Size(x.coerceAtLeast(h), h), CornerRadius(h / 2))
                val cx = x.coerceIn(7.dp.toPx(), size.width - 7.dp.toPx())
                drawCircle(marker, 6.dp.toPx(), Offset(cx, size.height / 2))
                drawCircle(fill, 6.dp.toPx(), Offset(cx, size.height / 2), style = Stroke(2.5.dp.toPx()))
            }
            Row {
                Text(tr("起始 ${u.weightText(g.startKg)} ${u.weightLabel}", "Start ${u.weightText(g.startKg)} ${u.weightLabel}"), Modifier.weight(1f), fontSize = 12.sp, color = c.inkMuted)
                Text(tr("目标 ${u.weightText(g.targetKg)} ${u.weightLabel}", "Goal ${u.weightText(g.targetKg)} ${u.weightLabel}"), fontSize = 12.sp, color = c.inkMuted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val lost = g.changeKg <= 0
            GoalStat(if (lost) tr("已减", "Lost") else tr("已增", "Gained"), u.weightText(abs(g.changeKg)), u.weightLabel, Modifier.weight(1f))
            GoalStat(tr("距目标", "To go"), u.weightText(g.toGoKg), u.weightLabel, Modifier.weight(1f))
        }
        if (g.etaLabel != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceMuted).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("预计达成", "Expected"), style = KiloType.caption, color = c.inkMuted)
                    Text(g.etaLabel, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                g.basisLabel?.let { Text(it, fontSize = 12.sp, color = c.inkMuted, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun GoalStat(label: String, value: String, unit: String, modifier: Modifier) {
    val c = KiloTheme.colors
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(c.surfaceMuted).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = KiloType.caption, color = c.inkMuted)
        ValueUnit(value, unit, 18.sp)
    }
}

private fun BmiClass.color(c: app.kilo.ui.theme.KiloColors): Color = when (this) {
    BmiClass.UNDER -> c.protein
    BmiClass.NORMAL -> c.positive
    BmiClass.OVER -> c.carbs
    BmiClass.OBESE -> c.fat
}

@Composable
private fun BmiCard(bmi: Double, cls: BmiClass) {
    val c = KiloTheme.colors
    val scaleMin = 15.0
    val scaleMax = 32.0
    KiloCard(spacing = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("BMI", style = KiloType.cardTitle)
            Box(Modifier.weight(1f))
            NumText(NumberText.oneDecimal(bmi), 24.sp)
            Box(
                Modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(cls.color(c).copy(alpha = 0.16f)).padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(cls.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (cls == BmiClass.NORMAL) c.positive else c.ink)
            }
        }
        val bands = listOf(
            scaleMin to BodyMetrics.BMI_NORMAL_MIN to BmiClass.UNDER,
            BodyMetrics.BMI_NORMAL_MIN to BodyMetrics.BMI_OVER_MIN to BmiClass.NORMAL,
            BodyMetrics.BMI_OVER_MIN to BodyMetrics.BMI_OBESE_MIN to BmiClass.OVER,
            BodyMetrics.BMI_OBESE_MIN to scaleMax to BmiClass.OBESE,
        )
        val ink = c.ink
        val surface = c.surface
        val bandColors = bands.map { it.second.color(c) }
        // The marker slides along the scale to today's BMI.
        val at = app.kilo.ui.components.sweep(((bmi.coerceIn(scaleMin, scaleMax) - scaleMin) / (scaleMax - scaleMin)).toFloat())
        Canvas(Modifier.fillMaxWidth().height(20.dp)) {
            val h = 8.dp.toPx()
            val top = size.height - h - 1.dp.toPx()
            val gap = 3.dp.toPx()
            bands.forEachIndexed { i, (range, _) ->
                val (from, to) = range
                val x0 = (size.width * ((from - scaleMin) / (scaleMax - scaleMin))).toFloat()
                val x1 = (size.width * ((to - scaleMin) / (scaleMax - scaleMin))).toFloat()
                drawRoundRect(bandColors[i].copy(alpha = 0.55f), Offset(x0 + if (i > 0) gap / 2 else 0f, top), Size(x1 - x0 - gap, h), CornerRadius(h / 2))
            }
            val mx = size.width * at
            drawCircle(surface, 7.dp.toPx(), Offset(mx, top + h / 2))
            drawCircle(ink, 7.dp.toPx(), Offset(mx, top + h / 2), style = Stroke(3.dp.toPx()))
        }
        Row {
            listOf(BmiClass.UNDER to "< 18.5", BmiClass.NORMAL to "18.5–23.9", BmiClass.OVER to "24–27.9", BmiClass.OBESE to "≥ 28").forEach { (cl, range) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(cl.label, fontSize = 11.sp, color = if (cl == cls) c.ink else c.inkMuted, fontWeight = if (cl == cls) FontWeight.Bold else FontWeight.Normal)
                    NumText(range, 10.sp, color = c.inkMuted, weight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun MetricsCard(s: BodyUiState, onRecordFat: () -> Unit) {
    val u = LocalUnits.current
    val c = KiloTheme.colors
    KiloCard(spacing = 10.dp, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 2.dp)) {
            Text(tr("身体指标", "Body metrics"), Modifier.weight(1f), style = KiloType.cardTitle)
            val who = listOfNotNull(s.sexLabel, s.age?.let { tr("$it 岁", "$it yrs") }).joinToString(" · ")
            if (who.isNotEmpty()) Text(who, style = KiloType.caption, color = c.inkMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile(tr("身高", "Height"), s.heightCm?.let { NumberText.oneDecimal(it).removeSuffix(".0") } ?: "—", "cm", null, Modifier.weight(1f))
            MetricTile(
                label = tr("体脂率", "Body fat"),
                value = s.bodyFatPct?.let(NumberText::oneDecimal) ?: "—",
                unit = if (s.bodyFatPct != null) "%" else "",
                note = s.bodyFatDate,
                modifier = Modifier.weight(1f),
                onClick = if (s.bodyFatPct == null) onRecordFat else null,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile(tr("基础代谢", "BMR"), s.bmr?.let(u::energyText) ?: "—", u.energyLabel, null, Modifier.weight(1f))
            MetricTile(tr("日常消耗", "Daily burn"), s.dailyBurn?.let(u::energyText) ?: "—", u.energyLabel, null, Modifier.weight(1f))
        }
        val range = s.healthyRange
        MetricTile(
            tr("BMI 正常体重", "Healthy BMI weight"),
            range?.let { "${u.weightText(it.start)}–${u.weightText(it.endInclusive)}" } ?: "—",
            u.weightLabel,
            null,
            Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CompositionCard(comp: CompositionUi) {
    val u = LocalUnits.current
    val c = KiloTheme.colors
    val tiles = listOfNotNull(
        comp.bodyFatPct?.let { Triple(tr("体脂率", "Body fat"), NumberText.oneDecimal(it), "%") },
        comp.muscleKg?.let { Triple(tr("肌肉", "Muscle"), u.weightText(it), u.weightLabel) },
        comp.waterPct?.let { Triple(tr("水分", "Water"), NumberText.oneDecimal(it), "%") },
        comp.boneKg?.let { Triple(tr("骨量", "Bone mass"), u.weightText(it), u.weightLabel) },
        comp.visceralFat?.let { Triple(tr("内脏脂肪", "Visceral fat"), NumberText.oneDecimal(it).removeSuffix(".0"), "") },
        comp.bmrKcal?.let { Triple(tr("基础代谢", "BMR"), u.energyText(it), u.energyLabel) },
    )
    if (tiles.isEmpty()) return
    KiloCard(spacing = 10.dp, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 2.dp)) {
            Text(tr("身体成分", "Body composition"), Modifier.weight(1f), style = KiloType.cardTitle)
            Text("${comp.sourceLabel} · ${comp.dateLabel}", style = KiloType.caption, color = c.inkMuted)
        }
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value, unit) -> MetricTile(label, value, unit, null, Modifier.weight(1f)) }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, unit: String, note: String?, modifier: Modifier, onClick: (() -> Unit)? = null) {
    val c = KiloTheme.colors
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(c.surfaceMuted)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = KiloType.caption, color = c.inkMuted)
            if (note != null) Text(note, fontSize = 11.sp, color = c.inkMuted)
            // A tile you can fill in carries a plus instead of pretending "记录" is a value.
            if (onClick != null) Icon(KiloIcons.Plus, tr("记录$label", "Log $label"), Modifier.size(16.dp), tint = c.ink)
        }
        ValueUnit(value, unit, 19.sp)
    }
}

@Composable
private fun RecordsCard(records: List<BodyRecord>, canExpand: Boolean, expanded: Boolean, onToggle: () -> Unit, onDelete: (BodyRecord) -> Unit) {
    val u = LocalUnits.current
    val c = KiloTheme.colors
    KiloCard(padding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("记录", "Entries"), Modifier.weight(1f), style = KiloType.cardTitle)
            if (canExpand) {
                Text(
                    if (expanded) tr("收起", "Less") else tr("全部", "All"),
                    Modifier.clickable(role = Role.Button, onClick = onToggle).padding(horizontal = 4.dp, vertical = 6.dp),
                    fontSize = 13.sp,
                    color = c.inkMuted,
                )
            }
        }
        records.forEachIndexed { index, r ->
            androidx.compose.runtime.key(r.id) {
            if (index > 0) Divider()
            SwipeToDelete(onDelete = { onDelete(r) }) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(r.dateLabel, Modifier.alignByBaseline(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        NumText(r.timeLabel, 14.sp, Modifier.alignByBaseline(), color = c.inkMuted, weight = FontWeight.Medium)
                    }
                    Text(
                        listOfNotNull(r.source, r.bodyFatPct?.let { tr("体脂 ${NumberText.oneDecimal(it)}%", "Body fat ${NumberText.oneDecimal(it)}%") }).joinToString(" · "),
                        style = KiloType.caption,
                        color = c.inkMuted,
                    )
                }
                ValueUnit(u.weightText(r.kg), u.weightLabel, 16.sp)
            }
            }
            }
        }
    }
}
