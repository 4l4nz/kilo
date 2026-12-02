package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.ExerciseRepository
import app.kilo.data.ProgramRepository
import app.kilo.data.WorkoutRepository
import app.kilo.data.localNow
import app.kilo.domain.DateText
import app.kilo.domain.NumberText
import app.kilo.domain.training.Effort
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.TrainingStats
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.Divider
import app.kilo.ui.components.NumText
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

data class ProgressUi(
    val today: LocalDate,
    val activity: Map<LocalDate, Int> = emptyMap(),
    val weeks: List<TrainingStats.Week> = emptyList(),
    val streak: Int = 0,
    val total: Int = 0,
    val lifts: List<TrainingStats.LiftSeries> = emptyList(),
    val muscles: List<TrainingStats.MuscleStat> = emptyList(),
    val effort: List<Int> = emptyList(),
    val effortWeeks: List<Pair<LocalDate, Double?>> = emptyList(),
    val balance: Map<TrainingStats.BalanceTemplate, List<TrainingStats.BalanceRow>> = emptyMap(),
    val female: Boolean = false,
    val loaded: Boolean = false,
)

class ProgressViewModel(
    workouts: WorkoutRepository,
    programs: ProgramRepository,
    exercises: ExerciseRepository,
    body: BodyRepository,
    profiles: app.kilo.data.ProfileRepository,
    private val clock: AppClock,
) : ViewModel() {
    val state: StateFlow<ProgressUi> = combine(workouts.statWorkouts(clock.zone), programs.active, exercises.all, body.latest, profiles.profile) { list, program, all, latest, profile ->
        val now = clock.now().toEpochMilliseconds()
        val today = clock.localNow().date
        val known = all.associateBy { it.id }
        ProgressUi(
            today = today,
            activity = TrainingStats.activity(list),
            weeks = TrainingStats.weeks(list, today, 12),
            streak = TrainingStats.streakWeeks(list, today),
            total = list.size,
            lifts = TrainingStats.lifts(list),
            muscles = TrainingStats.muscles(list, now, today, TrainingStats.planned(program, known)),
            effort = TrainingStats.effortHistogram(list.filter { it.day.toEpochDays() > today.toEpochDays() - 56 }),
            effortWeeks = TrainingStats.effortWeeks(list, today, 8),
            balance = TrainingStats.BalanceTemplate.entries.associateWith { TrainingStats.balance(it, list, latest?.weightKg) },
            female = profile?.sex == app.kilo.domain.Sex.FEMALE,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProgressUi(clock.localNow().date))

    val metric = MutableStateFlow(0)
}

private enum class WeekMetric(val label: String) { VOLUME(tr("容量", "Volume")), SETS(tr("组数", "Sets")), MINUTES(tr("时长", "Time")) }

/** 进步: activity, weeks, muscles, lifts, effort and structural balance (PRD WO-15). */
@Composable
fun ProgressScreen(onBack: () -> Unit, onOpenLift: (String) -> Unit, vm: ProgressViewModel = koinViewModel()) {
    val s by vm.state.collectAsState()
    val c = KiloTheme.colors
    var metric by remember { mutableStateOf(WeekMetric.VOLUME) }
    var template by remember { mutableStateOf(TrainingStats.BalanceTemplate.POLIQUIN) }
    var allLifts by remember { mutableStateOf(false) }
    var muscleView by remember { mutableStateOf(MuscleView.SETS) }
    DetailScreen(title = tr("进步", "Progress"), onBack = onBack) {
        if (!s.loaded) return@DetailScreen
        if (s.total == 0) {
            SectionCard { app.kilo.ui.components.EmptyState(KiloIcons.ChartBars, tr("还没有训练记录", "No workouts yet")) }
            return@DetailScreen
        }
        SectionCard {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(tr("训练日历", "Training calendar"), Modifier.weight(1f), style = KiloType.cardTitle)
                Text(tr("共 ${s.total} 次 · 连续 ${s.streak} 周", "${s.total} total · ${s.streak}-week streak"), style = KiloType.caption, color = c.inkMuted)
            }
            ActivityHeatmap(s.activity, s.today, weeks = 26)
        }

        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("每周", "Weekly"), Modifier.weight(1f), style = KiloType.cardTitle)
            }
            SegmentedControl(WeekMetric.entries.map { it.label }, metric.ordinal, { metric = WeekMetric.entries[it] })
            val values = s.weeks.map {
                when (metric) {
                    WeekMetric.VOLUME -> it.volumeKg / 1000
                    WeekMetric.SETS -> it.sets.toDouble()
                    WeekMetric.MINUTES -> it.minutes.toDouble()
                }
            }
            WeekBars(values, s.weeks.map { "${it.start.monthNumber}/${it.start.dayOfMonth}" }, {
                when (metric) {
                    WeekMetric.VOLUME -> NumberText.oneDecimal(it) + tr(" 吨", " t")
                    WeekMetric.SETS -> tr("${it.roundToInt()} 组", "${it.roundToInt()} sets")
                    WeekMetric.MINUTES -> tr("${it.roundToInt()} 分", "${it.roundToInt()} min")
                }
            })
        }

        if (s.lifts.isNotEmpty()) {
            SectionCard {
                Text(tr("动作", "Exercises"), style = KiloType.cardTitle)
                val shown = if (allLifts) s.lifts else s.lifts.take(8)
                shown.forEachIndexed { i, l ->
                    if (i > 0) Divider()
                    LiftRow(l, s.today) { onOpenLift(l.exerciseId) }
                }
                if (s.lifts.size > 8 && !allLifts) {
                    Text(tr("全部 ${s.lifts.size} 个动作", "All ${s.lifts.size} exercises"), Modifier.fillMaxWidth().clickable { allLifts = true }.padding(vertical = 6.dp), style = KiloType.label, color = c.inkMuted)
                }
            }
        }

        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("肌群", "Muscle groups"), Modifier.weight(1f), style = KiloType.cardTitle)
            }
            SegmentedControl(MuscleView.entries.map { it.label }, muscleView.ordinal, { muscleView = MuscleView.entries[it] })
            MuscleBodyMap(s.muscles, muscleView, s.female)
            Row {
                Text("", Modifier.width(48.dp))
                Text(tr("本周 / 计划", "This week / plan"), Modifier.weight(1f), style = KiloType.caption, color = c.inkMuted)
                Text(tr("恢复", "Recovery"), Modifier.width(64.dp), style = KiloType.caption, color = c.inkMuted)
            }
            val maxSets = s.muscles.maxOf { maxOf(it.setsThisWeek, it.plannedPerWeek) }.coerceAtLeast(1.0)
            s.muscles.filter { it.setsThisWeek > 0 || it.plannedPerWeek > 0 || it.daysSince != null }.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(m.muscle.label, Modifier.width(40.dp), style = KiloType.label)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(c.background)) {
                            if (m.plannedPerWeek > 0) Box(Modifier.fillMaxWidth((m.plannedPerWeek / maxSets).toFloat()).height(8.dp).clip(RoundedCornerShape(4.dp)).background(c.line))
                            Box(Modifier.fillMaxWidth((m.setsThisWeek / maxSets).toFloat().coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(c.ink))
                        }
                        Text(
                            setsText(m.setsThisWeek) + (if (m.plannedPerWeek > 0) " / ${setsText(m.plannedPerWeek)}" else "") +
                                (m.daysSince?.let { d -> if (d == 0) tr(" · 今天", " · today") else tr(" · $d 天前", " · ${d}d ago") } ?: ""),
                            fontSize = 11.sp, color = c.inkMuted,
                        )
                    }
                    val chip = when (m.state) {
                        TrainingStats.State.FATIGUED -> c.danger.copy(alpha = 0.16f) to c.danger
                        TrainingStats.State.RECOVERING -> c.warningBg to c.warningText
                        TrainingStats.State.READY -> c.limeSoft to c.ink
                    }
                    Box(Modifier.width(56.dp), contentAlignment = Alignment.CenterEnd) {
                        Tag(m.state.label, container = chip.first, content = chip.second)
                    }
                }
            }
        }

        if (s.effort.sum() >= 5) {
            SectionCard {
                Text(tr("强度", "Intensity"), style = KiloType.cardTitle)
                val total = s.effort.sum().toFloat()
                s.effort.forEachIndexed { i, n ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val band = Effort.band(i.toDouble())!!
                        Text(if (i == 4) "RIR 4+" else "RIR $i", Modifier.width(52.dp), style = KiloType.label)
                        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(c.background)) {
                            Box(Modifier.fillMaxWidth(n / total).height(10.dp).clip(RoundedCornerShape(5.dp)).background(effortColor(band.rir) ?: c.ink))
                        }
                        NumText("${(n * 100 / total).roundToInt()}%", 12.sp, Modifier.width(40.dp))
                    }
                }
                val weeks = s.effortWeeks.filter { it.second != null }
                if (weeks.size >= 2) {
                    WeekBars(weeks.map { it.second!! }, weeks.map { "${it.first.monthNumber}/${it.first.dayOfMonth}" }, { "RIR " + NumberText.oneDecimal(it) }, height = 120.dp, currentLabel = null)
                }
            }
        }

        SectionCard {
            Text(tr("结构平衡", "Structural balance"), style = KiloType.cardTitle)
            SegmentedControl(TrainingStats.BalanceTemplate.entries.map { it.label }, template.ordinal, { template = TrainingStats.BalanceTemplate.entries[it] })
            s.balance[template].orEmpty().forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(r.label, Modifier.weight(1f), style = if (r.anchor) KiloType.bodyMedium else KiloType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(r.actualPct?.let { "${it.roundToInt()}%" } ?: "—", fontSize = 13.sp)
                    Text(if (r.anchor) tr("基准", "Anchor") else "${NumberText.oneDecimalTrim(r.targetPct)}%", Modifier.width(44.dp), fontSize = 12.sp, color = c.inkMuted)
                    val color = when (r.status) {
                        TrainingStats.BalanceStatus.BALANCED -> c.limeSoft to c.ink
                        TrainingStats.BalanceStatus.BORDERLINE, TrainingStats.BalanceStatus.STRONG -> c.warningBg to c.warningText
                        TrainingStats.BalanceStatus.WEAK -> c.danger.copy(alpha = 0.16f) to c.danger
                        TrainingStats.BalanceStatus.NO_DATA -> c.background to c.inkMuted
                    }
                    Box(Modifier.width(48.dp), contentAlignment = Alignment.CenterEnd) {
                        if (!r.anchor) Tag(r.status.label, container = color.first, content = color.second)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiftRow(l: TrainingStats.LiftSeries, today: LocalDate, onClick: () -> Unit) {
    val c = KiloTheme.colors
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(l.exercise?.name ?: l.exerciseId, style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tr("${l.sessions} 次训练", "${l.sessions} ${if (l.sessions == 1) "session" else "sessions"}"), style = KiloType.caption, color = c.inkMuted)
        }
        val trend = (l.e1rm.takeIf { it.size >= 2 } ?: l.maxReps.takeIf { it.size >= 2 } ?: l.longestHold).takeLast(12).map { it.value }
        if (trend.size >= 2) {
            app.kilo.ui.components.Sparkline(trend, Modifier.padding(end = 12.dp).width(52.dp).height(26.dp), marker = false, stroke = 1.6.dp)
        }
        val value = when {
            l.current != null -> "${kg(l.recentBest(today))} kg"
            l.mode == LogMode.TIME -> l.longestHold.lastOrNull()?.let { tr("${it.value.roundToInt()} 秒", "${it.value.roundToInt()} s") }
            else -> l.maxReps.lastOrNull()?.let { tr("${it.value.roundToInt()} 次", "${it.value.roundToInt()} reps") }
        }
        Column(horizontalAlignment = Alignment.End) {
            value?.let { NumText(it, 15.sp) }
            l.change(today)?.takeIf { it != 0.0 }?.let { d -> NumText((if (d > 0) "+" else "") + NumberText.oneDecimalTrim(d) + " kg", 11.sp, color = if (d > 0) c.positive else c.danger) }
        }
        Icon(KiloIcons.ChevronRight, null, Modifier.padding(start = 8.dp).size(16.dp), tint = c.inkMuted)
    }
}

private enum class LiftMetric(val label: String, val unit: String) { E1RM(tr("估算 1RM", "Estimated 1RM"), "kg"), WEIGHT(tr("最大重量", "Heaviest weight"), "kg"), REPS(tr("最多次数", "Most reps"), tr("次", "reps")), HOLD(tr("最长时间", "Longest hold"), tr("秒", "s")) }

/** One exercise over time: estimated 1RM, heaviest set, most reps or longest hold per workout. */
@Composable
fun LiftProgressScreen(exerciseId: String, onBack: () -> Unit, vm: ProgressViewModel = koinViewModel()) {
    val s by vm.state.collectAsState()
    val c = KiloTheme.colors
    val l = s.lifts.firstOrNull { it.exerciseId == exerciseId }
    val metrics = buildList {
        if (l?.e1rm?.isNotEmpty() == true) add(LiftMetric.E1RM)
        if (l?.bestWeight?.isNotEmpty() == true) add(LiftMetric.WEIGHT)
        if (l?.maxReps?.isNotEmpty() == true) add(LiftMetric.REPS)
        if (l?.longestHold?.isNotEmpty() == true) add(LiftMetric.HOLD)
    }
    var metric by remember(exerciseId) { mutableStateOf<LiftMetric?>(null) }
    val m = metric?.takeIf { it in metrics } ?: metrics.firstOrNull()
    DetailScreen(title = l?.exercise?.name ?: tr("动作", "Exercise"), onBack = onBack) {
        if (l == null || m == null) return@DetailScreen
        val points = when (m) {
            // An estimate: tenths of a kilo are already more than it can claim.
            LiftMetric.E1RM -> l.e1rm.map { it.copy(value = kotlin.math.round(it.value * 10) / 10) }
            LiftMetric.WEIGHT -> l.bestWeight
            LiftMetric.REPS -> l.maxReps
            LiftMetric.HOLD -> l.longestHold
        }
        SectionCard {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(m.label, style = KiloType.caption, color = c.inkMuted)
                    NumText(NumberText.oneDecimalTrim(points.last().value) + " " + m.unit, 28.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(tr("最好", "Best"), style = KiloType.caption, color = c.inkMuted)
                    NumText(NumberText.oneDecimalTrim(points.maxOf { it.value }) + " " + m.unit, 16.sp)
                }
            }
            if (metrics.size > 1) SegmentedControl(metrics.map { it.label }, metrics.indexOf(m), { metric = metrics[it] })
            SeriesChart(points, m.unit)
        }
        SectionCard {
            Text(tr("记录", "History"), style = KiloType.cardTitle)
            points.asReversed().take(20).forEachIndexed { i, p ->
                if (i > 0) Divider()
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(
                        if (p.day.year == s.today.year) DateText.monthDay(p.day) else tr("${p.day.year}年${DateText.monthDay(p.day)}", "${DateText.monthDay(p.day)}, ${p.day.year}"),
                        Modifier.weight(1f),
                        style = KiloType.label,
                    )
                    NumText(NumberText.oneDecimalTrim(p.value) + " " + m.unit, 14.sp)
                }
            }
        }
    }
}

/**
 * Weekly sets are weighted (a secondary muscle counts 0.4, an easy set less than a hard one), so
 * they come out fractional; people count whole sets, and the bar still shows the exact share.
 */
private fun setsText(sets: Double): String = when {
    sets <= 0.0 -> "0"
    sets < 1.0 -> "1"
    else -> sets.roundToInt().toString()
}

private enum class MuscleView(val label: String) { SETS(tr("本周组数", "Sets this week")), RECOVERY(tr("恢复", "Recovery")) }

/** The week's work, or each muscle's recovery, painted on the body. */
@Composable
private fun MuscleBodyMap(muscles: List<TrainingStats.MuscleStat>, view: MuscleView, female: Boolean) {
    val c = KiloTheme.colors
    val base = c.border.copy(alpha = if (c.isDark) 0.9f else 0.55f)
    val bySlug = remember(muscles, view, c) {
        buildMap {
            muscles.forEach { m ->
                val color = when (view) {
                    MuscleView.SETS -> {
                        if (m.setsThisWeek <= 0) null else {
                            val goal = if (m.plannedPerWeek > 0) m.plannedPerWeek else 10.0
                            val k = (m.setsThisWeek / goal).toFloat().coerceIn(0f, 1f)
                            c.lime.copy(alpha = 0.3f + 0.7f * k)
                        }
                    }
                    MuscleView.RECOVERY -> when {
                        m.daysSince == null -> null
                        m.state == TrainingStats.State.FATIGUED -> c.burnStrong
                        m.state == TrainingStats.State.RECOVERING -> c.carbs
                        else -> c.lime
                    }
                }
                if (color != null) app.kilo.domain.training.MuscleRegions.of(m.muscle).forEach { put(it, color) }
            }
        }
    }
    androidx.compose.animation.Crossfade(bySlug, label = "muscles") { fills ->
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BodyMap(female = female, base = base, modifier = Modifier.padding(horizontal = 24.dp), description = tr("肌群", "Muscle groups: ") + view.label) { fills[it] }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
                when (view) {
                    MuscleView.SETS -> {
                        MapLegend(c.lime.copy(alpha = 0.3f), tr("少", "Few"))
                        MapLegend(c.lime.copy(alpha = 0.65f), tr("过半", "Over half"))
                        MapLegend(c.lime, tr("达到计划", "Hit the plan"))
                    }
                    MuscleView.RECOVERY -> {
                        MapLegend(c.lime, tr("可以练", "Ready"))
                        MapLegend(c.carbs, tr("恢复中", "Recovering"))
                        MapLegend(c.burnStrong, tr("疲劳", "Fatigued"))
                    }
                }
            }
        }
    }
}

@Composable
private fun MapLegend(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(label, fontSize = 11.sp, color = KiloTheme.colors.inkMuted)
    }
}
