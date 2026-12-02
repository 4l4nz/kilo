package app.kilo.ui.training

import app.kilo.i18n.tr
import app.kilo.ui.components.SwipeToDelete
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import app.kilo.ui.components.enterUp
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.ActivityRepository
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.DiaryRepository
import app.kilo.data.ExerciseRepository
import app.kilo.data.ProfileRepository
import app.kilo.data.ProgramRepository
import app.kilo.data.Workout
import app.kilo.data.WorkoutRepository
import app.kilo.data.db.WorkoutEntity
import app.kilo.data.localDateOf
import app.kilo.data.startOf
import app.kilo.domain.ActivityEnergy
import app.kilo.domain.DateText
import app.kilo.domain.Energy
import app.kilo.domain.LoggedWorkout
import app.kilo.domain.NumberText
import app.kilo.domain.training.Feel
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.Prescription
import app.kilo.domain.training.SetPlan
import app.kilo.domain.training.SetValue
import app.kilo.domain.training.Slot
import app.kilo.data.TrainingSettingsRepository
import app.kilo.domain.training.Record
import app.kilo.domain.training.RecordType
import app.kilo.domain.training.Records
import app.kilo.domain.training.Routine
import app.kilo.domain.training.SetType
import app.kilo.training.WorkoutController
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.Divider
import app.kilo.ui.components.HeroCard
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.sources.ConfirmDialog
import app.kilo.ui.sources.DialogSurface
import app.kilo.ui.sources.OptionDialog
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

// ---------------- Summary (PRD WO-11) ----------------

data class ExerciseRecord(val name: String, val record: Record)

/** One exercise against last time and what next time asks for (openGym finish-compare.js). */
data class CompareRow(val name: String, val today: String, val last: String?, val trend: Int?, val next: String?, val nextKind: Prescription.Kind?)

data class SummaryUi(
    val workout: Workout,
    val records: List<ExerciseRecord>,
    val muscles: List<Pair<String, Int>>,
    val remainingBefore: Int?,
    val remainingAfter: Int?,
    val compare: List<CompareRow> = emptyList(),
    val female: Boolean = false,
)

class WorkoutSummaryViewModel(
    private val workouts: WorkoutRepository,
    private val exercises: ExerciseRepository,
    private val programs: ProgramRepository,
    private val trainingSettings: TrainingSettingsRepository,
    private val controller: WorkoutController,
    private val profiles: ProfileRepository,
    private val body: BodyRepository,
    private val diary: DiaryRepository,
    private val activity: ActivityRepository,
    private val clock: AppClock,
) : ViewModel() {
    private val id = MutableStateFlow<Long?>(null)
    private var job: kotlinx.coroutines.Job? = null
    val state = MutableStateFlow<SummaryUi?>(null)

    fun load(workoutId: Long) {
        if (id.value == workoutId) return
        id.value = workoutId
        state.value = null
        job?.cancel()
        job = viewModelScope.launch {
            workouts.observe(workoutId).collect { w -> state.value = w?.let { build(it) } }
        }
    }

    private suspend fun build(w: Workout): SummaryUi {
        val ids = w.items.map { it.exerciseId }
        val history = workouts.history(ids, excludeWorkout = w.id)
        val records = w.items.mapNotNull { item ->
            if (item.mode != LogMode.REPS) return@mapNotNull null
            val bwOnly = item.target?.bodyweight == true && item.doneCounting.all { (it.weightKg ?: 0.0) <= 0 }
            val past = history[item.exerciseId].orEmpty().flatMap { e -> e.doneWork().map { SetValue(it.weight, it.reps) } }
            Records.newRecord(if (bwOnly) RecordType.REPS else RecordType.WEIGHT_REPS, past, item.doneCounting.map { it.value })?.let { ExerciseRecord(item.name, it) }
        }
        val labels = exercises.labels.value
        val muscles = w.items.flatMap { item ->
            val key = item.exercise?.target?.takeIf { it.isNotBlank() } ?: item.exercise?.bodyPart.orEmpty()
            List(item.doneCounting.size) { labels[key] ?: key }
        }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }
        val female = profiles.profile.first()?.sex == app.kilo.domain.Sex.FEMALE
        return SummaryUi(w, records, muscles, remaining(w, include = false), remaining(w, include = true), compare(w, history), female)
    }

    private suspend fun compare(w: Workout, before: Map<String, List<app.kilo.domain.training.PastEntry>>): List<CompareRow> {
        val settings = trainingSettings.current()
        val withThis = workouts.history(w.items.map { it.exerciseId })
        val seen = mutableSetOf<String>()
        return w.items.mapNotNull { item ->
            if (item.mode != LogMode.REPS || !seen.add(item.exerciseId)) return@mapNotNull null
            val today = item.doneCounting.filter { (it.reps ?: 0) > 0 }
            if (today.isEmpty()) return@mapNotNull null
            val last = before[item.exerciseId].orEmpty().lastOrNull { !it.excluded && it.doneWork().isNotEmpty() }?.doneWork()
            fun top(ws: List<Double?>) = ws.maxOfOrNull { it ?: 0.0 } ?: 0.0
            val trend = last?.let { l ->
                val dw = top(today.map { it.weightKg }) - top(l.map { it.weight })
                if (kotlin.math.abs(dw) > 1e-9) (if (dw > 0) 1 else -1) else (today.sumOf { it.reps ?: 0 } - l.sumOf { it.reps ?: 0 }).let { if (it > 0) 1 else if (it < 0) -1 else 0 }
            }
            val bw = item.target?.bodyweight ?: false
            val next = item.routineExerciseId?.takeIf { !item.noProg && !w.noProg }?.let { programs.routineExercise(it) }?.let { re ->
                val routine = programs.routine(re.routineId)
                val built = SetPlan.build(Slot.of(re, item.exercise, routine), withThis[item.exerciseId].orEmpty(), settings)
                val firstWork = built.units.firstOrNull { u -> !u.first().warmup }
                val nw = firstWork?.maxOf { it.weight ?: 0.0 }?.takeIf { it > 0 }
                val nr = built.target.reps
                listOfNotNull(nw?.let { (if (bw) "+" else "") + "${kg(it)} kg" }, nr?.let { "${built.target.sets} × $it" }).joinToString(" · ").ifEmpty { null }?.let { it to built.prescription.kind }
            }
            CompareRow(
                name = item.name,
                today = today.joinToString("  ") { SetFields.value(it.value, bw) },
                last = last?.joinToString("  ") { SetFields.value(SetValue(it.weight, it.reps), bw) },
                trend = trend,
                next = next?.first,
                nextKind = next?.second,
            )
        }
    }

    /** 还可以吃 before and after this workout, as on the Today page. */
    private suspend fun remaining(w: Workout, include: Boolean): Int? {
        val profile = profiles.profile.first() ?: return null
        val goal = profiles.goal.first() ?: return null
        val date = clock.localDateOf(w.startedAt)
        val day = date.toEpochDays()
        val kg = body.latest.first()?.weightKg ?: goal.startWeightKg
        val bmr = Energy.bmr(profile.sex, kg, profile.heightCm, date.year - profile.birthYear)
        val from = clock.startOf(date)
        val logged = workouts.doneBetweenNow(from, clock.startOf(date.plus(1, DateTimeUnit.DAY)))
            .filter { include || it.id != w.id }
            .map { LoggedWorkout(it.name, it.kcal ?: 0.0, (((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000).toInt()) }
        val act = ActivityEnergy.withWorkouts(activity.dayNow(day), day, logged)
        val exercise = ActivityEnergy.compute(act, kg, bmr, profile.activity, goal.budgetKcal).exerciseKcal
        val intake = diary.food(day).first().sumOf { it.kcal }.roundToInt()
        return goal.budgetKcal + exercise - intake
    }

    fun setFeel(feel: Feel) {
        val w = state.value?.workout ?: return
        viewModelScope.launch { controller.setFeel(w.id, feel) }
    }
}

@Composable
fun WorkoutSummaryScreen(workoutId: Long, onClose: () -> Unit, vm: WorkoutSummaryViewModel = koinViewModel()) {
    vm.load(workoutId)
    val ui by vm.state.collectAsState()
    val c = KiloTheme.colors
    val s = ui
    DetailScreen(
        title = "",
        onBack = null,
        trailing = { CircleIconButton(KiloIcons.Close, tr("关闭", "Close"), onClose, container = c.background, iconSize = 22.dp) },
        bottomBar = { PrimaryButton(tr("保存", "Save"), onClose, Modifier.fillMaxWidth()) },
    ) {
        if (s == null) return@DetailScreen
        val w = s.workout
        val minutes = ((w.endedAt ?: w.startedAt).toEpochMilliseconds() - w.startedAt.toEpochMilliseconds()) / 1000
        HeroCard(Modifier.enterUp(0), spacing = 18.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                DoneBadge()
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("训练完成", "Workout complete"), style = KiloType.title.copy(fontSize = 26.sp), color = c.onHero)
                    Text(listOf(w.name, w.focus, DateText.monthDay(w.startedAt.toLocalDateTime(TimeZone.currentSystemDefault()).date)).filter { it.isNotBlank() }.joinToString(" · "), style = KiloType.label, color = c.onHeroMuted)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(tr("时长", "Time"), clockText(minutes), null, Modifier.weight(1f))
                StatTile(tr("总容量", "Volume"), NumberText.grouped(app.kilo.ui.components.countUp(w.volumeKg.roundToInt())), "kg", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(tr("完成组数", "Sets done"), "${app.kilo.ui.components.countUp(w.setsDone, 700)}", "/ ${w.setsPlanned}", Modifier.weight(1f))
                val u = app.kilo.ui.components.LocalUnits.current
                val kcal = w.kcal?.let { app.kilo.ui.components.countUp(u.energy(it.toDouble())) }
                StatTile(tr("消耗", "Burned"), kcal?.let { NumberText.grouped(it) } ?: "—", u.energyLabel, Modifier.weight(1f), highlight = true)
            }
            if (s.remainingBefore != null && s.remainingAfter != null) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.heroRaised))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("还可以吃", "Left to eat"), Modifier.weight(1f), style = KiloType.label, color = c.onHeroMuted)
                    val u = app.kilo.ui.components.LocalUnits.current
                    NumText(u.energyText(s.remainingBefore), 16.sp, color = c.onHeroMuted)
                    Icon(KiloIcons.ArrowRight, null, Modifier.padding(horizontal = 8.dp).size(16.dp), tint = c.onHeroMuted)
                    NumText(u.energyText(s.remainingAfter), 20.sp, color = c.lime)
                    Text(" ${u.energyLabel}", fontSize = 12.sp, color = c.onHeroMuted)
                }
            }
        }
        if (s.records.isNotEmpty()) {
            SectionCard(Modifier.enterUp(1)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("新纪录", "New records"), Modifier.weight(1f), style = KiloType.cardTitle)
                    Box(Modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(c.lime).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                        NumText("${s.records.size}", 13.sp, color = c.onLime)
                    }
                }
                s.records.forEachIndexed { i, r ->
                    if (i > 0) Divider()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(c.background), contentAlignment = Alignment.Center) {
                            Icon(KiloIcons.Trophy, null, Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(r.name, style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.record.kind.label, style = KiloType.caption, color = c.inkMuted)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            val value = when (r.record.kind) {
                                Record.Kind.MAX_REPS -> tr("${r.record.reps} 次", "${r.record.reps} reps")
                                Record.Kind.MAX_VOLUME -> "${kg(r.record.value)} kg × ${r.record.reps}"
                                else -> "${kg(r.record.value)} kg"
                            }
                            NumText(value, 17.sp)
                            r.record.delta?.let {
                                val unit = if (r.record.kind == Record.Kind.MAX_REPS) tr(" 次", " reps") else " kg"
                                NumText((if (it > 0) "+" else "") + NumberText.oneDecimalTrim(it) + unit, 12.sp, color = c.positive)
                            }
                        }
                    }
                }
            }
        }
        if (s.compare.isNotEmpty()) {
            SectionCard(Modifier.enterUp(2)) {
                Text(tr("和上次比", "Compared with last time"), style = KiloType.cardTitle)
                s.compare.forEachIndexed { i, r ->
                    if (i > 0) Divider()
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.name, Modifier.weight(1f), style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            r.trend?.let { t -> Text(if (t > 0) "↑" else if (t < 0) "↓" else "=", fontSize = 15.sp, color = if (t > 0) c.positive else if (t < 0) c.danger else c.inkMuted) }
                        }
                        Text(tr("这次  ${r.today}", "This time  ${r.today}"), style = KiloType.caption)
                        r.last?.let { Text(tr("上次  $it", "Last time  $it"), style = KiloType.caption, color = c.inkMuted) }
                        r.next?.let {
                            val tag = when (r.nextKind) {
                                Prescription.Kind.UP -> tr("加重", "Go up")
                                Prescription.Kind.DELOAD -> tr("减载", "Deload")
                                else -> null
                            }
                            Text(tr("下次  $it", "Next time  $it") + (tag?.let { t -> " · $t" } ?: ""), style = KiloType.caption, color = c.ink)
                        }
                    }
                }
            }
        }
        if (s.muscles.isNotEmpty()) {
            SectionCard(Modifier.enterUp(3)) {
                Text(tr("肌群组数", "Sets per muscle group"), style = KiloType.cardTitle)
                val highlight = remember(w) {
                    val parts = w.items.filter { it.doneCounting.isNotEmpty() }.mapNotNull { it.exercise }.map { app.kilo.domain.training.MuscleRegions.of(it) }
                    val primary = parts.flatMap { it.primary }.toSet()
                    app.kilo.domain.training.MuscleHighlight(primary, parts.flatMap { it.secondary }.toSet() - primary)
                }
                if (!highlight.isEmpty) {
                    BodyMap(
                        highlight,
                        female = s.female,
                        base = c.border.copy(alpha = if (c.isDark) 0.9f else 0.55f),
                        primary = c.lime,
                        secondary = c.lime.copy(alpha = 0.4f),
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 4.dp),
                        description = tr("这次练到的肌群", "Muscle groups worked this time"),
                    )
                }
                val max = s.muscles.maxOf { it.second }.coerceAtLeast(1)
                s.muscles.take(6).forEach { (label, n) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(label, Modifier.width(72.dp), style = KiloType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(c.background)) {
                            Box(Modifier.fillMaxWidth(n.toFloat() / max).height(10.dp).clip(RoundedCornerShape(5.dp)).background(c.ink))
                        }
                        NumText("$n", 14.sp, Modifier.width(24.dp))
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(tr("这次感觉", "How did it feel?"), Modifier.weight(1f), style = KiloType.bodyMedium.copy(fontWeight = FontWeight.Bold))
            Feel.entries.forEach { f -> ChoicePill(f.label, w.feel == f, { vm.setFeel(f) }) }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, unit: String?, modifier: Modifier = Modifier, highlight: Boolean = false) {
    val c = KiloTheme.colors
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.heroRaised).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 12.sp, color = c.onHeroMuted)
        Row(verticalAlignment = Alignment.Bottom) {
            NumText(value, 24.sp, color = if (highlight) c.burnStrong else c.onHero)
            if (unit != null) Text(" $unit", Modifier.padding(bottom = 3.dp), fontSize = 12.sp, color = c.onHeroMuted)
        }
    }
}

// ---------------- History (PRD WO-14) ----------------

data class HistoryRow(val workout: WorkoutEntity, val date: LocalDate, val minutes: Int, val volumeKg: Double, val sets: Int)

class WorkoutHistoryViewModel(
    private val workouts: WorkoutRepository,
    private val programs: ProgramRepository,
    private val controller: WorkoutController,
    private val clock: AppClock,
) : ViewModel() {
    fun delete(id: Long) {
        viewModelScope.launch { controller.delete(id) }
    }

    val rows: StateFlow<List<HistoryRow>> = combine(
        workouts.recent(500),
        workouts.historyBetween(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(Long.MAX_VALUE / 2)),
    ) { list, sets ->
        val byWorkout = sets.filter { it.done && it.type != SetType.WARMUP.name }.groupBy { it.workoutId }
        list.map { w ->
            val done = byWorkout[w.id].orEmpty()
            HistoryRow(
                workout = w,
                date = clock.localDateOf(Instant.fromEpochMilliseconds(w.startedAt)),
                minutes = (((w.endedAt ?: w.startedAt) - w.startedAt) / 60_000).toInt(),
                volumeKg = done.sumOf { r -> (r.weightKg ?: 0.0) * (r.reps ?: 0) + app.kilo.data.decodeExtra(r.extra).drops.sumOf { it.w * it.r } },
                sets = done.size,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val routines: Flow<List<Routine>> = kotlinx.coroutines.flow.flow { emit(programs.activeNow()?.routines.orEmpty()) }

    fun backfill(routineId: Long?, date: LocalDate, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            val at = LocalDateTime(date, LocalTime(18, 0)).toInstant(clock.zone)
            onCreated(controller.backfill(routineId, at))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutHistoryScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, vm: WorkoutHistoryViewModel = koinViewModel()) {
    val rows by vm.rows.collectAsState()
    val routines by vm.routines.collectAsState(emptyList())
    val c = KiloTheme.colors
    var pickRoutine by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<HistoryRow?>(null) }
    var chosen by remember { mutableStateOf<Routine?>(null) }
    var pickDate by remember { mutableStateOf(false) }
    DetailScreen(
        title = tr("训练历史", "Workout history"),
        onBack = onBack,
        trailing = { CircleIconButton(KiloIcons.Plus, tr("补记", "Log past workout"), { pickRoutine = true }, container = c.background) },
    ) {
        deleting?.let { r ->
            ConfirmDialog(tr("删除这次训练？", "Delete this workout?"), tr("删除", "Delete"), danger = true, body = listOf(DateText.monthDay(r.date), r.workout.name).joinToString(" · "), onDismiss = { deleting = null }) {
                vm.delete(r.workout.id)
                deleting = null
            }
        }
        rows.groupBy { DateText.yearMonth(it.date) }.forEach { (month, list) ->
            Text(month, Modifier.padding(start = 4.dp, top = 4.dp), style = KiloType.label.copy(fontWeight = FontWeight.Medium), color = c.inkMuted)
            SettingGroup {
                list.forEachIndexed { i, r ->
                    androidx.compose.runtime.key(r.workout.id) {
                    if (i > 0) Divider()
                    SwipeToDelete(onDelete = { deleting = r }, confirm = true) {
                    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(r.workout.id) }) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                NumText("${r.date.dayOfMonth}", 20.sp)
                                Text(DateText.weekday(r.date.dayOfWeek), fontSize = 11.sp, color = c.inkMuted)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(listOf(r.workout.name, r.workout.focus).filter { it.isNotBlank() }.joinToString(" · "), style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(tr("${r.minutes} 分钟 · ${NumberText.grouped(r.volumeKg.roundToInt())} kg · ${r.sets} 组", "${r.minutes} min · ${NumberText.grouped(r.volumeKg.roundToInt())} kg · ${r.sets} sets"), style = KiloType.caption, color = c.inkMuted)
                            }
                            Icon(KiloIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.inkMuted)
                        }
                    }
                    }
                    }
                }
            }
        }
    }
    if (pickRoutine) {
        val options: List<Routine?> = listOf<Routine?>(null) + routines
        OptionDialog(tr("补记", "Log past workout"), options, { it?.let { r -> listOf(r.name, r.focus).filter { s -> s.isNotBlank() }.joinToString(" · ") } ?: tr("自由训练", "Free workout") }, null, { pickRoutine = false }) {
            chosen = it
            pickRoutine = false
            pickDate = true
        }
    }
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = kotlinx.datetime.Clock.System.now().toEpochMilliseconds())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickDate = false
                    val millis = state.selectedDateMillis ?: return@TextButton
                    val date = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date
                    vm.backfill(chosen?.id, date, onOpen)
                }) { Text(tr("确定", "OK")) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(tr("取消", "Cancel")) } },
        ) { DatePicker(state) }
    }
}

class WorkoutEditViewModel(
    private val workouts: WorkoutRepository,
    val controller: WorkoutController,
    trainingSettings: TrainingSettingsRepository,
    private val clock: AppClock,
) : ViewModel() {
    val settings = trainingSettings.settings
    private var loadedId: Long? = null
    private var job: kotlinx.coroutines.Job? = null
    val state = MutableStateFlow<Workout?>(null)

    fun load(id: Long) {
        if (loadedId == id) return
        loadedId = id
        state.value = null
        job?.cancel()
        job = viewModelScope.launch { workouts.observe(id).collect { state.value = it } }
    }

    fun setDate(w: Workout, date: LocalDate) {
        val zone = clock.zone
        val start = w.startedAt.toLocalDateTime(zone)
        val duration = (w.endedAt ?: w.startedAt) - w.startedAt
        val newStart = LocalDateTime(date, start.time).toInstant(zone)
        viewModelScope.launch { controller.setTimes(w.id, newStart, newStart + duration) }
    }

    fun setStart(w: Workout, time: LocalTime) {
        val zone = clock.zone
        val duration = (w.endedAt ?: w.startedAt) - w.startedAt
        val newStart = LocalDateTime(w.startedAt.toLocalDateTime(zone).date, time).toInstant(zone)
        viewModelScope.launch { controller.setTimes(w.id, newStart, newStart + duration) }
    }

    fun setMinutes(w: Workout, minutes: Int) {
        viewModelScope.launch { controller.setTimes(w.id, w.startedAt, w.startedAt + kotlin.time.Duration.parse("${minutes.coerceAtLeast(1)}m")) }
    }

    /** A new session shaped like this one. */
    fun repeat(w: Workout, onStarted: () -> Unit) {
        viewModelScope.launch {
            controller.repeat(w.id)
            onStarted()
        }
    }

    fun rename(w: Workout, name: String) {
        viewModelScope.launch { controller.rename(w.id, name) }
    }

    fun setNote(w: Workout, note: String) {
        viewModelScope.launch { controller.setSessionNote(w.id, note) }
    }

    fun setNoProg(w: Workout, on: Boolean) {
        viewModelScope.launch { controller.setWorkoutNoProg(w.id, on) }
    }

    fun delete(w: Workout, onDone: () -> Unit) {
        viewModelScope.launch {
            controller.delete(w.id)
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutEditScreen(workoutId: Long, onBack: () -> Unit, onAddExercise: (Long) -> Unit, onRepeat: () -> Unit, vm: WorkoutEditViewModel = koinViewModel()) {
    vm.load(workoutId)
    val w by vm.state.collectAsState()
    val settings by vm.settings.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var noting by remember { mutableStateOf(false) }
    val c = KiloTheme.colors
    val zone = remember { TimeZone.currentSystemDefault() }
    var dateDialog by remember { mutableStateOf(false) }
    var timeDialog by remember { mutableStateOf(false) }
    var minutesDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val workout = w
    DetailScreen(
        title = workout?.name ?: tr("训练", "Workout"),
        onBack = onBack,
        bottomBar = { PrimaryButton(tr("添加动作", "Add exercise"), { onAddExercise(workoutId) }, Modifier.fillMaxWidth(), leading = KiloIcons.Plus) },
    ) {
        if (workout == null) return@DetailScreen
        val start = workout.startedAt.toLocalDateTime(zone)
        val minutes = (((workout.endedAt ?: workout.startedAt) - workout.startedAt).inWholeMinutes).toInt()
        SettingGroup {
            SettingRow(tr("名称", "Name"), workout.name, showDivider = false, onClick = { renaming = true })
            SettingRow(tr("日期", "Date"), DateText.monthDayWeekday(start.date), onClick = { dateDialog = true })
            SettingRow(tr("开始时间", "Start time"), DateText.clock(start.time), onClick = { timeDialog = true })
            SettingRow(tr("时长", "Duration"), tr("$minutes 分钟", "$minutes min"), onClick = { minutesDialog = true })
            SettingRow(tr("消耗", "Burned"), workout.kcal?.let { app.kilo.ui.components.LocalUnits.current.energyWithUnit(it) } ?: "—", chevron = false)
            SettingRow(tr("备注", "Note"), workout.note ?: tr("无", "None"), onClick = { noting = true })
            SwitchRow(tr("不计入渐进", "Don't count for progression"), workout.noProg, { vm.setNoProg(workout, it) })
        }
        workout.items.forEach { item ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.name, Modifier.weight(1f), style = KiloType.cardTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    CircleIconButton(KiloIcons.Trash, tr("删除动作", "Remove exercise"), { vm.controller.removeExercise(item.id) }, size = 36.dp, iconSize = 16.dp, container = c.background)
                }
                SetTable(item, emptyList(), live = false, controller = vm.controller, settings = settings)
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { vm.controller.addSet(item.id) }.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(KiloIcons.Plus, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("添加一组", "Add a set"), fontSize = 14.sp)
                }
            }
        }
        SettingGroup {
            SettingRow(tr("再练一次", "Do it again"), null, showDivider = false, onClick = { vm.repeat(workout, onRepeat) })
            SettingRow(tr("删除这次训练", "Delete this workout"), null, titleColor = c.danger, chevron = false, onClick = { confirmDelete = true })
        }
    }
    if (workout != null) {
        if (dateDialog) {
            val state = rememberDatePickerState(initialSelectedDateMillis = workout.startedAt.toLocalDateTime(zone).date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds())
            DatePickerDialog(
                onDismissRequest = { dateDialog = false },
                confirmButton = {
                    TextButton(onClick = {
                        dateDialog = false
                        state.selectedDateMillis?.let { vm.setDate(workout, Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date) }
                    }) { Text(tr("确定", "OK")) }
                },
                dismissButton = { TextButton(onClick = { dateDialog = false }) { Text(tr("取消", "Cancel")) } },
            ) { DatePicker(state) }
        }
        if (timeDialog) {
            val t = workout.startedAt.toLocalDateTime(zone).time
            val picker = rememberTimePickerState(initialHour = t.hour, initialMinute = t.minute, is24Hour = true)
            DialogSurface(tr("开始时间", "Start time"), { timeDialog = false }) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(picker) }
                PrimaryButton(tr("保存", "Save"), { vm.setStart(workout, LocalTime(picker.hour, picker.minute)); timeDialog = false }, Modifier.fillMaxWidth())
            }
        }
        if (minutesDialog) {
            val current = (((workout.endedAt ?: workout.startedAt) - workout.startedAt).inWholeMinutes).toDouble()
            NumberDialog(tr("时长", "Duration"), current, tr("分钟", "min"), decimal = false, onDismiss = { minutesDialog = false }) { v ->
                v?.let { vm.setMinutes(workout, it.roundToInt()) }
                minutesDialog = false
            }
        }
        if (renaming) {
            var text by remember { mutableStateOf(workout.name) }
            DialogSurface(tr("名称", "Name"), { renaming = false }) {
                app.kilo.ui.components.TextFieldCard(tr("名称", "Name"), text, { text = it }, container = c.background)
                PrimaryButton(tr("保存", "Save"), { vm.rename(workout, text); renaming = false }, Modifier.fillMaxWidth())
            }
        }
        if (noting) {
            var text by remember { mutableStateOf(workout.note.orEmpty()) }
            DialogSurface(tr("备注", "Note"), { noting = false }) {
                app.kilo.ui.components.TextFieldCard(tr("备注", "Note"), text, { text = it }, container = c.background, singleLine = false)
                PrimaryButton(tr("保存", "Save"), { vm.setNote(workout, text); noting = false }, Modifier.fillMaxWidth())
            }
        }
        if (confirmDelete) ConfirmDialog(tr("删除这次训练？", "Delete this workout?"), tr("删除", "Delete"), danger = true, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.delete(workout, onBack)
        }
    }
}

/** The lime check that pops in with a ring spreading out behind it. */
@Composable
private fun DoneBadge() {
    val c = KiloTheme.colors
    val pop = remember { androidx.compose.animation.core.Animatable(0f) }
    val ring = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(120)
        launch { pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 420f)) }
        ring.animateTo(1f, androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
    }
    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.size(52.dp)) {
            val r = ring.value
            if (r in 0.01f..0.99f) {
                drawCircle(c.lime.copy(alpha = 0.55f * (1f - r)), radius = size.minDimension / 2 * (1f + 0.9f * r), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx() * (1f - r) + 0.5f))
            }
        }
        Box(
            Modifier.size(52.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(c.lime),
            contentAlignment = Alignment.Center,
        ) {
            Icon(KiloIcons.Check, null, Modifier.size(26.dp).graphicsLayer { rotationZ = (1f - pop.value) * -40f }, tint = c.onLime)
        }
    }
}
