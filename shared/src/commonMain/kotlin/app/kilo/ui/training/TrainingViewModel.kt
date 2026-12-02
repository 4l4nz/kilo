package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.ExerciseRepository
import app.kilo.data.ProfileRepository
import app.kilo.data.ProgramRepository
import app.kilo.data.WorkoutRepository
import app.kilo.data.TrainingSettingsRepository
import app.kilo.data.decodeExtra
import app.kilo.data.db.WorkoutEntity
import app.kilo.data.localDateOf
import app.kilo.data.localNow
import app.kilo.data.startOf
import app.kilo.domain.DateText
import app.kilo.domain.training.Exercise
import app.kilo.domain.training.Program
import app.kilo.domain.training.ProgramTemplate
import app.kilo.domain.training.DayPlan
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.SetPlan
import app.kilo.domain.training.Slot
import app.kilo.domain.training.Routine
import app.kilo.domain.training.Schedule
import app.kilo.domain.training.ScheduleMode
import app.kilo.domain.training.SetType
import app.kilo.domain.training.WorkoutMath
import app.kilo.training.WorkoutController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.roundToInt

enum class CellState { DONE, PLANNED, REST, BLANK }

data class DayCell(val date: LocalDate, val weekday: String, val label: String, val state: CellState, val today: Boolean, val note: String? = null, val moved: Boolean = false)

/** One line of a routine preview: 杠铃卧推 · 4 × 8 · 82.5 kg, with the progression step and why. */
data class ExercisePreview(val name: String, val sets: String, val reps: String, val weightKg: Double?, val delta: Double?, val why: String? = null, val superset: Boolean = false)

data class DueRoutine(
    val routine: Routine,
    val dateLabel: String,
    val today: Boolean,
    val exercises: List<ExercisePreview>,
    val minutes: Int,
    val kcal: Int,
)

data class WeekStats(val sessions: Int, val planned: Int, val volumeTons: Double, val minutes: Int)

data class ActiveBrief(val name: String, val setsDone: Int, val setsPlanned: Int, val startedAtMs: Long, val lastAtMs: Long) {
    /** Nothing logged for three hours: probably left running. */
    fun stale(nowMs: Long): Boolean = nowMs - lastAtMs > 3 * 60 * 60 * 1000L
}

data class TrainingUiState(
    val program: Program? = null,
    val week: List<DayCell> = emptyList(),
    val due: DueRoutine? = null,
    val doneToday: List<WorkoutEntity> = emptyList(),
    val stats: WeekStats = WeekStats(0, 0, 0.0, 0),
    val nextRoutineId: Long? = null,
    val active: ActiveBrief? = null,
    val loaded: Boolean = false,
)

private data class WeekData(val start: LocalDate, val today: LocalDate, val workouts: List<WorkoutEntity>, val volume: Double, val overrides: Map<Int, DayPlan>)

@OptIn(ExperimentalCoroutinesApi::class)
/** Backfilled workouts start at 18:00 on their day, like the history page's. */
private val BACKFILL_TIME = kotlinx.datetime.LocalTime(18, 0)

class TrainingViewModel(
    private val programs: ProgramRepository,
    private val workouts: WorkoutRepository,
    private val exercises: ExerciseRepository,
    private val controller: WorkoutController,
    private val body: BodyRepository,
    private val profiles: ProfileRepository,
    private val trainingSettings: TrainingSettingsRepository,
    private val clock: AppClock,
) : ViewModel() {
    private val today: Flow<LocalDate> = flow {
        while (true) {
            emit(clock.localNow().date)
            delay(60_000)
        }
    }.distinctUntilChanged()

    private val week: Flow<WeekData> = today.flatMapLatest { day ->
        val start = day.minus(day.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
        val from = clock.startOf(start)
        val to = clock.startOf(start.plus(7, DateTimeUnit.DAY))
        combine(
            workouts.doneBetween(from, to),
            workouts.historyBetween(from, to),
            programs.dayPlans(start.toEpochDays() - 7, start.toEpochDays() + 14),
        ) { list, rows, overrides ->
            val volume = rows.filter { it.done && it.type != SetType.WARMUP.name }.sumOf { r ->
                (r.weightKg ?: 0.0) * (r.reps ?: 0) + decodeExtra(r.extra).drops.sumOf { it.w * it.r }
            }
            WeekData(start, day, list, volume, overrides)
        }
    }

    private val previews = MutableStateFlow<Pair<Long, List<ExercisePreview>>?>(null)

    private val lastRoutine: Flow<Long?> = combine(programs.active, workouts.recent(30)) { p, recent ->
        p?.let { program -> recent.firstOrNull { it.programId == program.id }?.routineId }
    }.distinctUntilChanged()

    /** Ends a workout left running; a forgotten one ends just after its last set. */
    fun finishActive(onFinished: (Long) -> Unit) {
        viewModelScope.launch { controller.finish()?.let(onFinished) }
    }

    val state: StateFlow<TrainingUiState> = combine(
        programs.active,
        week,
        lastRoutine,
        controller.state,
        combine(previews, exercises.all) { p, all -> p to all.associateBy { it.id } },
    ) { program, w, last, active, (preview, known) ->
        build(program, w, last, active?.workout?.let { w ->
            val last = w.items.flatMap { i -> i.sets.mapNotNull { s -> s.doneAt } }.maxOrNull() ?: w.startedAt
            ActiveBrief(w.name, w.setsDone, w.setsPlanned, w.startedAt.toEpochMilliseconds(), last.toEpochMilliseconds())
        }, preview, known)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrainingUiState())

    init {
        viewModelScope.launch { exercises.ensureSeeded() }
        // Prescriptions for the due routine's preview, recomputed when it or its history changes.
        viewModelScope.launch {
            combine(state.map { it.due?.routine }.distinctUntilChanged(), workouts.recent(1)) { r, _ -> r }.collect { routine ->
                previews.value = routine?.let { it.id to preview(it) }
            }
        }
    }

    private suspend fun preview(routine: Routine): List<ExercisePreview> {
        val known = exercises.byIds(routine.exercises.map { it.exerciseId })
        val history = workouts.history(routine.exercises.map { it.exerciseId })
        val settings = trainingSettings.current()
        return routine.exercises.map { cfg ->
            val slot = Slot.of(cfg, known[cfg.exerciseId], routine)
            val built = SetPlan.build(slot, history[cfg.exerciseId].orEmpty(), settings)
            val t = built.target
            val firstWork = built.units.firstOrNull { u -> !u.first().warmup }
            ExercisePreview(
                name = known[cfg.exerciseId]?.name ?: cfg.exerciseId,
                sets = SlotText.sets(slot, t),
                reps = SlotText.reps(slot, t),
                weightKg = if (slot.mode == LogMode.REPS) firstWork?.maxOf { it.weight ?: 0.0 }?.takeIf { it > 0 } else null,
                delta = t.delta,
                why = t.why,
                superset = cfg.config.superset != null,
            )
        }
    }

    private suspend fun build(
        program: Program?,
        w: WeekData,
        lastRoutineId: Long?,
        active: ActiveBrief?,
        preview: Pair<Long, List<ExercisePreview>>?,
        known: Map<String, Exercise>,
    ): TrainingUiState {
        val byDay = w.workouts.groupBy { clock.localDateOf(kotlinx.datetime.Instant.fromEpochMilliseconds(it.startedAt)) }
        val doneToday = byDay[w.today].orEmpty()
        val next = program?.let { Schedule.nextInRotation(it, lastRoutineId) }
        val cells = (0 until 7).map { i ->
            val date = w.start.plus(i, DateTimeUnit.DAY)
            val done = byDay[date].orEmpty()
            val override = w.overrides[date.toEpochDays()]
            val planned = when {
                program == null -> null
                override != null && (override.rest || override.routineId != null) -> Schedule.plannedOn(program, date, w.overrides)
                program.mode == ScheduleMode.WEEK -> program.routine(program.days[date.dayOfWeek.isoDayNumber])
                date == w.today -> next
                else -> null
            }
            val (label, cell) = when {
                done.isNotEmpty() -> (program?.routine(done.first().routineId)?.short ?: app.kilo.domain.training.RoutineShort.of(done.first().name)) to CellState.DONE
                planned != null && date >= w.today -> planned.short to CellState.PLANNED
                override?.rest == true || program?.mode == ScheduleMode.WEEK || date < w.today -> tr("休", "Off") to CellState.REST
                else -> "" to CellState.BLANK
            }
            DayCell(
                date, DateText.weekdayInitial(date.dayOfWeek), label, cell, date == w.today,
                note = override?.note, moved = override != null && (override.rest || override.routineId != null),
            )
        }
        val due = program?.let { p ->
            val todays = Schedule.dueOn(p, w.today, lastRoutineId, w.overrides)?.takeIf { doneToday.isEmpty() }
            val (date, routine) = todays?.let { w.today to it } ?: Schedule.upcoming(p, w.today, lastRoutineId, w.overrides) ?: return@let null
            val kg = body.latest.first()?.weightKg ?: profiles.goal.first()?.startWeightKg ?: 70.0
            val minutes = WorkoutMath.estimatedMinutes(routine, trainingSettings.current().defaultRestSec)
            DueRoutine(
                routine = routine,
                dateLabel = if (date == w.today) tr("今天", "Today") else if (date == w.today.plus(1, DateTimeUnit.DAY)) tr("明天", "Tomorrow") else DateText.weekday(date.dayOfWeek),
                today = date == w.today,
                exercises = preview?.takeIf { it.first == routine.id }?.second ?: routine.exercises.map { cfg ->
                    val slot = Slot.of(cfg, known[cfg.exerciseId], routine)
                    ExercisePreview(known[cfg.exerciseId]?.name ?: "", SlotText.sets(slot, null), SlotText.reps(slot, null), cfg.weightKg, null, superset = cfg.config.superset != null)
                },
                minutes = minutes,
                kcal = WorkoutMath.kcal(kg, minutes.toDouble()).roundToInt(),
            )
        }
        val minutes = w.workouts.sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
        return TrainingUiState(
            program = program,
            week = cells,
            due = due,
            doneToday = doneToday,
            stats = WeekStats(w.workouts.size, program?.sessionsPerWeek ?: 0, w.volume / 1000.0, minutes),
            nextRoutineId = if (program?.mode == ScheduleMode.ROTATION) next?.id else null,
            active = active,
            loaded = true,
        )
    }

    /** Finished workouts on [date], oldest first, as (id, name). */
    suspend fun workoutsOn(date: LocalDate): List<Pair<Long, String>> {
        val from = kotlinx.datetime.LocalDateTime(date, kotlinx.datetime.LocalTime(0, 0)).toInstant(clock.zone)
        val to = kotlinx.datetime.LocalDateTime(date.plus(1, kotlinx.datetime.DateTimeUnit.DAY), kotlinx.datetime.LocalTime(0, 0)).toInstant(clock.zone)
        // The start time tells two sessions of the same day apart.
        return workouts.doneBetweenNow(from, to).sortedBy { it.startedAt }.map {
            val time = kotlinx.datetime.Instant.fromEpochMilliseconds(it.startedAt).toLocalDateTime(clock.zone).time
            it.id to tr("${it.name.ifBlank { "训练" }} · ${app.kilo.domain.DateText.clock(time)}", "${it.name.ifBlank { "Workout" }} · ${app.kilo.domain.DateText.clock(time)}")
        }
    }

    fun backfill(routineId: Long?, date: LocalDate, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            onCreated(controller.backfill(routineId, kotlinx.datetime.LocalDateTime(date, BACKFILL_TIME).toInstant(clock.zone)))
        }
    }

    fun start(routineId: Long?, onStarted: () -> Unit) {
        viewModelScope.launch {
            controller.start(routineId)
            onStarted()
        }
    }

    /** Moves a session onto [date] (or rests the day) without touching the weekly plan. */
    fun setDayOverride(date: LocalDate, routineId: Long?, rest: Boolean) {
        viewModelScope.launch { programs.setDayOverride(date.toEpochDays(), routineId, rest) }
    }

    fun setDayNote(date: LocalDate, note: String) {
        viewModelScope.launch { programs.setDayNote(date.toEpochDays(), note) }
    }

    fun useTemplate(template: ProgramTemplate, onDone: () -> Unit) {
        viewModelScope.launch {
            exercises.ensureSeeded()
            programs.createFromTemplate(template)
            onDone()
        }
    }

    fun createBlank(onDone: () -> Unit) {
        viewModelScope.launch {
            programs.createBlank(tr("我的计划", "My plan"))
            onDone()
        }
    }

    companion object {
        fun weekdayShort(day: DayOfWeek): String = DateText.weekdayShort(day)
    }
}

