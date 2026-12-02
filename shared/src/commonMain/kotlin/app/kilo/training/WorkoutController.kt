package app.kilo.training

import app.kilo.i18n.tr
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.ExerciseRepository
import app.kilo.data.ProfileRepository
import app.kilo.data.ProgramRepository
import app.kilo.data.TrainingSettingsRepository
import app.kilo.data.Workout
import app.kilo.data.WorkoutItem
import app.kilo.data.WorkoutRepository
import app.kilo.data.db.WorkoutEntity
import app.kilo.data.db.WorkoutExerciseEntity
import app.kilo.data.db.WorkoutSetEntity
import app.kilo.data.decodeExtra
import app.kilo.data.decodeTarget
import app.kilo.data.encodeExtra
import app.kilo.data.encodeTarget
import app.kilo.data.parseType
import app.kilo.domain.NumberText
import app.kilo.domain.training.Backoff
import app.kilo.domain.training.Burst
import app.kilo.domain.training.Drop
import app.kilo.domain.training.EffortScale
import app.kilo.domain.training.Equipment
import app.kilo.domain.training.ExerciseKinds
import app.kilo.domain.training.Feel
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.PastEntry
import app.kilo.domain.training.PastSet
import app.kilo.domain.training.PlanRow
import app.kilo.domain.training.Record
import app.kilo.domain.training.RecordType
import app.kilo.domain.training.Records
import app.kilo.domain.training.Routine
import app.kilo.domain.training.SetPlan
import app.kilo.domain.training.SetType
import app.kilo.domain.training.Side
import app.kilo.domain.training.Slot
import app.kilo.domain.training.Supersets
import app.kilo.domain.training.TrainingSettings
import app.kilo.domain.training.WorkoutMath
import app.kilo.sources.AppScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Instant
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.minutes

data class RestState(val itemId: Long, val endsAtMs: Long, val totalSec: Int)

/** A timed set being held. */
data class HoldState(val setId: Long, val startedAtMs: Long, val targetSec: Int)

/** The editable values of a set. */
data class SetEdit(
    val weightKg: Double?,
    val reps: Int?,
    val durationSec: Int?,
    val distanceM: Double? = null,
    val speedKmh: Double? = null,
    val incline: Double? = null,
)

/** What the workout screen shows. */
data class ActiveWorkoutUi(
    val workout: Workout,
    val currentIndex: Int,
    val rest: RestState?,
    val hold: HoldState?,
    /** Exercise id → that exercise's done work sets last time. */
    val last: Map<String, List<PastSet>>,
    /** Workout item id → the best new record set in this session so far. */
    val records: Map<Long, Record>,
    /** Exercise id → the note pinned for next time. */
    val pinned: Map<String, String>,
    /** Item indices grouped into supersets. */
    val units: List<List<Int>>,
    val settings: TrainingSettings,
) {
    val current: WorkoutItem? get() = workout.items.getOrNull(currentIndex)
}

/** The ongoing notification while a workout runs (PRD NT-01). */
data class WorkoutNotice(
    val title: String,
    val text: String,
    val startedAtMs: Long,
    val restEndsAtMs: Long?,
    val canCompleteSet: Boolean,
)

interface WorkoutNotifier {
    fun show(notice: WorkoutNotice)
    fun hide()

    /** A rest or a hold ran out: buzz and, if asked, flash. */
    fun restFinished(vibrate: Boolean = true, sound: Boolean = false)
}

/** A set removed a moment ago, kept for Undo. */
data class DeletedSets(val itemId: Long, val rows: List<WorkoutSetEntity>)

private data class Loaded(
    val workoutId: Long? = null,
    val history: Map<String, List<PastEntry>> = emptyMap(),
    val pinned: Map<String, String> = emptyMap(),
)

/**
 * Runs workouts the way openGym does: sessions built from the plan and the history (progression,
 * warm-up ramps, back-off, drop-sets, rest-pause, pyramids, per-side sets), sets logged with rest
 * timing that follows supersets and per-set rests, live records, and edits of finished workouts.
 */
class WorkoutController(
    private val repo: WorkoutRepository,
    private val programs: ProgramRepository,
    private val exercises: ExerciseRepository,
    private val body: BodyRepository,
    private val profiles: ProfileRepository,
    private val trainingSettings: TrainingSettingsRepository,
    private val notifier: WorkoutNotifier,
    private val clock: AppClock,
    private val scope: AppScope,
) {
    private val currentIndex = MutableStateFlow(0)
    private val rest = MutableStateFlow<RestState?>(null)
    private val hold = MutableStateFlow<HoldState?>(null)
    private val loaded = MutableStateFlow(Loaded())
    private val _deleted = MutableStateFlow<DeletedSets?>(null)
    private val lock = Mutex()
    private var restJob: Job? = null
    private var holdJob: Job? = null

    /** The set removed last, until it is undone or another one goes. */
    val deleted: StateFlow<DeletedSets?> = _deleted.asStateFlow()

    private val timers = combine(currentIndex, rest, hold) { i, r, h -> Triple(i, r, h) }

    val state: StateFlow<ActiveWorkoutUi?> = combine(repo.active, timers, loaded, trainingSettings.settings) { w, t, l, settings ->
        if (w == null) {
            null
        } else {
            val (index, r, h) = t
            val history = if (l.workoutId == w.id) l.history else emptyMap()
            ActiveWorkoutUi(
                workout = w,
                currentIndex = index.coerceIn(0, max(0, w.items.lastIndex)),
                rest = r?.takeIf { it.endsAtMs > clock.now().toEpochMilliseconds() },
                hold = h,
                last = history.mapValues { (_, list) -> SetPlan.lastEntry(list, null).orEmpty() },
                records = records(w, history),
                pinned = if (l.workoutId == w.id) l.pinned else emptyMap(),
                units = Supersets.units(w.items.map { it.supersetGroup }),
                settings = settings,
            )
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            repo.active.map { w -> w?.let { it.id to it.items.map { i -> i.exerciseId } } }
                .distinctUntilChanged()
                .collect { key ->
                    if (key == null) {
                        loaded.value = Loaded()
                        rest.value = null
                        hold.value = null
                        notifier.hide()
                    } else {
                        load(key.first)
                    }
                }
        }
        scope.launch { state.collect { ui -> ui?.let { notifier.show(notice(it)) } } }
    }

    private fun records(w: Workout, history: Map<String, List<PastEntry>>): Map<Long, Record> = w.items.mapNotNull { item ->
        val type = when (item.mode) {
            LogMode.REPS -> if (item.target?.bodyweight == true && item.doneCounting.all { (it.weightKg ?: 0.0) <= 0 }) RecordType.REPS else RecordType.WEIGHT_REPS
            else -> null
        } ?: return@mapNotNull null
        val past = history[item.exerciseId].orEmpty().flatMap { e -> e.doneWork().map { app.kilo.domain.training.SetValue(it.weight, it.reps) } }
        Records.newRecord(type, past, item.doneCounting.map { it.value })?.let { item.id to it }
    }.toMap()

    private suspend fun load(workoutId: Long) {
        val w = repo.get(workoutId) ?: return
        val ids = w.items.map { it.exerciseId }.distinct()
        val history = repo.history(ids, excludeWorkout = workoutId)
        val pinned = ids.mapNotNull { id -> repo.pinnedNote(id, workoutId)?.let { id to it } }.toMap()
        if (loaded.value.workoutId != workoutId) currentIndex.value = w.items.indexOfFirst { !it.finished }.coerceAtLeast(0)
        loaded.value = Loaded(workoutId, history, pinned)
    }

    // ----- Starting -----

    /** Starts a workout from [routineId] (or an empty one); returns the running one if there is already one. */
    suspend fun start(routineId: Long?): Long = lock.withLock {
        repo.activeEntity()?.let { return it.id }
        create(routineId?.let { programs.routine(it) }, clock.now(), active = true)
    }

    /** Logs a past workout (补记): a finished workout at [at] with the routine's sets prefilled, none checked. */
    suspend fun backfill(routineId: Long?, at: Instant): Long = lock.withLock {
        create(routineId?.let { programs.routine(it) }, at, active = false)
    }

    /** Starts a new session shaped like a past one: same exercises, sets and loads (openGym repeatWorkout). */
    suspend fun repeat(workoutId: Long): Long? = lock.withLock {
        repo.activeEntity()?.let { return it.id }
        val past = repo.get(workoutId) ?: return null
        val id = repo.insertWorkout(
            WorkoutEntity(0, past.routineId, past.programId, past.name, past.focus, clock.now().toEpochMilliseconds(), null, null, null, null, WorkoutRepository.STATE_ACTIVE),
        )
        past.items.forEachIndexed { pos, item ->
            val itemId = repo.insertItem(
                WorkoutExerciseEntity(
                    0, id, pos, item.exerciseId, item.routineExerciseId, item.restSec, null,
                    item.target?.copy(kind = null, why = null, delta = null)?.let(::encodeTarget) ?: "{}",
                    supersetGroup = item.supersetGroup,
                ),
            )
            repo.insertSets(
                item.sets.mapIndexed { i, s ->
                    WorkoutSetEntity(
                        0, itemId, i, s.type.name, s.weightKg, s.reps, s.durationSec, s.distanceM, null, false, null, s.weightKg, s.reps,
                        side = s.side?.name, failure = s.failure, isMax = s.isMax,
                        extra = encodeExtra(s.extra.copy(drops = s.extra.drops.map { it.copy(done = false) }, clusters = s.extra.clusters.map { it.copy(done = false) })),
                        speedKmh = s.speedKmh, incline = s.incline, targetSec = s.durationSec,
                    )
                },
            )
        }
        currentIndex.value = 0
        rest.value = null
        id
    }

    private suspend fun create(routine: Routine?, at: Instant, active: Boolean): Long {
        val minutes = routine?.let { WorkoutMath.estimatedMinutes(it) } ?: 45
        val workoutId = repo.insertWorkout(
            WorkoutEntity(
                id = 0,
                routineId = routine?.id,
                programId = routine?.programId,
                name = routine?.name ?: tr("自由训练", "Free workout"),
                focus = routine?.focus.orEmpty(),
                startedAt = at.toEpochMilliseconds(),
                endedAt = if (active) null else (at + minutes.minutes).toEpochMilliseconds(),
                kcal = null,
                feel = null,
                note = null,
                state = if (active) WorkoutRepository.STATE_ACTIVE else WorkoutRepository.STATE_DONE,
                noProg = routine?.deload == true,
            ),
        )
        if (routine != null) addRoutineItems(workoutId, routine, 0)
        if (!active) recalcKcal(workoutId)
        if (active) {
            currentIndex.value = 0
            rest.value = null
        }
        return workoutId
    }

    private suspend fun addRoutineItems(workoutId: Long, routine: Routine, from: Int) {
        val settings = trainingSettings.current()
        val history = repo.history(routine.exercises.map { it.exerciseId }, excludeWorkout = workoutId)
        val known = exercises.byIds(routine.exercises.map { it.exerciseId })
        routine.exercises.forEachIndexed { i, re ->
            val slot = Slot.of(re, known[re.exerciseId], routine)
            insertBuilt(workoutId, from + i, slot, history[re.exerciseId].orEmpty(), settings, re.config.superset?.let { "${routine.id}:$it" })
        }
    }

    private suspend fun insertBuilt(workoutId: Long, position: Int, slot: Slot, history: List<PastEntry>, settings: TrainingSettings, group: String?) {
        val built = SetPlan.build(slot, history, settings)
        val itemId = repo.insertItem(
            WorkoutExerciseEntity(
                0, workoutId, position, slot.exerciseId, slot.routineExerciseId, slot.restSec, null,
                target = encodeTarget(built.target),
                noProg = slot.deloadDay,
                supersetGroup = group,
            ),
        )
        repo.insertSets(built.units.flatten().mapIndexed { i, r -> r.toEntity(itemId, i) })
    }

    /** Adds another training day's exercises to the running session (openGym "Add routine"). */
    fun addRoutine(workoutId: Long, routineId: Long) = scope.launch {
        lock.withLock {
            val routine = programs.routine(routineId) ?: return@withLock
            addRoutineItems(workoutId, routine, (repo.items(workoutId).maxOfOrNull { it.position } ?: -1) + 1)
        }
    }

    // ----- Sets -----

    fun completeSet(setId: Long) = scope.launch { completeSetNow(setId, null) }

    /** Saves what was typed and checks the set off in one step. */
    fun completeSet(setId: Long, values: SetEdit) = scope.launch { completeSetNow(setId, values) }

    /** From the notification: checks off the next open set of the current exercise. */
    fun completeNextSet() = scope.launch {
        val ui = state.value ?: return@launch
        val item = ui.current ?: return@launch
        item.sets.firstOrNull { !it.done }?.let { completeSetNow(it.id, null) }
    }

    private suspend fun completeSetNow(setId: Long, values: SetEdit?) = lock.withLock {
        val stored = repo.set(setId) ?: return@withLock
        if (stored.done) return@withLock
        val s = values?.let { applyEdit(stored, it) } ?: stored
        val item = repo.item(s.workoutExerciseId) ?: return@withLock
        val workout = repo.workoutEntity(item.workoutId) ?: return@withLock
        val active = workout.state == WorkoutRepository.STATE_ACTIVE
        val now = clock.now().toEpochMilliseconds()
        val done = s.copy(done = true, doneAt = if (active) now else s.doneAt, weightKg = s.weightKg ?: s.targetWeightKg, reps = s.reps ?: s.targetReps)
        repo.updateSet(done)
        if (values != null && values.weightKg != stored.weightKg) cascade(done)
        if (hold.value?.setId == setId) stopHoldTimer()
        if (!active) return@withLock
        afterSet(item, done)
    }

    /** Rest and where to go next after a set is checked off (openGym supersetFlow.js). */
    private suspend fun afterSet(item: WorkoutExerciseEntity, set: WorkoutSetEntity) {
        val settings = trainingSettings.current()
        val items = repo.items(item.workoutId).sortedBy { it.position }
        val all = repo.setsOf(item.workoutId)
        val byItem = all.groupBy { it.workoutExerciseId }
        val idx = items.indexOfFirst { it.id == item.id }
        val mine = byItem[item.id].orEmpty().sortedBy { it.position }
        // One side of a per-side set: the other side comes next, no rest in between.
        if (set.side == Side.L.name) {
            val partner = mine.getOrNull(mine.indexOfFirst { it.id == set.id } + 1)
            if (partner?.side == Side.R.name && !partner.done) return
        }
        fun hasWork(i: Int) = byItem[items[i].id].orEmpty().any { !it.done }
        val units = Supersets.units(items.map { it.supersetGroup })
        val unit = units.firstOrNull { idx in it } ?: listOf(idx)
        val target = decodeTarget(item.target)
        val baseRest = restOf(item, settings)
        val lastUnit = units.none { u -> u != unit && u.any(::hasWork) }
        val step = Supersets.step(::hasWork, unit, idx)
        when {
            step != null && !step.unitDone && !step.roundDone -> {
                startRest(item.id, 0)
                step.nextIdx?.let { currentIndex.value = it }
            }
            step != null -> {
                val members = unit.map { restOf(items[it], settings) }
                val groupRest = unit.firstNotNullOfOrNull { decodeTarget(items[it].target)?.supersetRest }
                val sec = Supersets.restFor(groupRest, members, settings.defaultRestSec)
                startRest(item.id, if (step.unitDone && lastUnit) 0 else sec)
                if (step.unitDone) advance(items, byItem, idx) else step.nextIdx?.let { currentIndex.value = it }
            }
            else -> {
                val finished = mine.all { it.done || it.id == set.id }
                var sec = baseRest
                // A pyramid set may carry its own rest.
                if (parseType(set.type) != SetType.WARMUP) {
                    val k = mine.filter { parseType(it.type) != SetType.WARMUP }.let { work -> unitIndex(work, set.id) }
                    target?.pyramidRest?.getOrNull(k)?.takeIf { it > 0 }?.let { sec = it }
                } else {
                    val next = mine.firstOrNull { !it.done && it.id != set.id }
                    if (next != null && parseType(next.type) == SetType.WARMUP) target?.warmupRestSec?.takeIf { it > 0 }?.let { sec = it }
                }
                startRest(item.id, if (finished && lastUnit) 0 else sec)
                if (finished) advance(items, byItem, idx)
            }
        }
    }

    /** Index of the set number holding [setId] among [rows] (a per-side pair counts once). */
    private fun unitIndex(rows: List<WorkoutSetEntity>, setId: Long): Int {
        var k = -1
        var i = 0
        while (i < rows.size) {
            k++
            val pair = rows[i].side == Side.L.name && rows.getOrNull(i + 1)?.side == Side.R.name
            if (rows[i].id == setId || (pair && rows[i + 1].id == setId)) return k
            i += if (pair) 2 else 1
        }
        return k
    }

    private fun restOf(item: WorkoutExerciseEntity, settings: TrainingSettings): Int = if (item.restSec > 0) item.restSec else settings.defaultRestSec

    private fun advance(items: List<WorkoutExerciseEntity>, byItem: Map<Long, List<WorkoutSetEntity>>, from: Int) {
        fun open(i: Int) = byItem[items[i].id].orEmpty().any { !it.done }
        val next = (from + 1 until items.size).firstOrNull(::open) ?: items.indices.firstOrNull(::open)
        if (next != null) currentIndex.value = next
    }

    fun uncompleteSet(setId: Long) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            repo.updateSet(s.copy(done = false, doneAt = null))
        }
    }

    private fun applyEdit(s: WorkoutSetEntity, v: SetEdit): WorkoutSetEntity {
        val reps = v.reps
        var extra = decodeExtra(s.extra)
        // A rest-pause row's reps are its bursts' total: keep the breakdown adding up.
        if (parseType(s.type) == SetType.RESTPAUSE && reps != null && s.reps != null && reps != s.reps && extra.clusters.isNotEmpty()) {
            val diff = reps - s.reps
            val first = extra.clusters.first()
            extra = extra.copy(clusters = listOf(first.copy(r = max(1, first.r + diff))) + extra.clusters.drop(1))
        }
        return s.copy(
            weightKg = v.weightKg,
            reps = reps,
            durationSec = v.durationSec,
            distanceM = v.distanceM,
            speedKmh = v.speedKmh ?: s.speedKmh,
            incline = v.incline ?: s.incline,
            manualWeight = s.manualWeight || v.weightKg != s.weightKg,
            extra = encodeExtra(extra),
        )
    }

    fun updateSet(setId: Long, values: SetEdit) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val next = applyEdit(s, values)
            repo.updateSet(next)
            if (values.weightKg != s.weightKg) cascade(next)
        }
    }

    /**
     * A weight changed on a work set flows down to the open work sets below it that were not typed
     * by hand; with back-off sets each one steps down from it (openGym cascadeWeight).
     */
    private suspend fun cascade(source: WorkoutSetEntity) {
        if (parseType(source.type) == SetType.WARMUP) return
        val item = repo.item(source.workoutExerciseId) ?: return
        val step = decodeTarget(item.target)?.backoffStep ?: 0.0
        val rows = repo.setsOf(item.workoutId).filter { it.workoutExerciseId == item.id }.sortedBy { it.position }
        val from = rows.indexOfFirst { it.id == source.id }
        if (from < 0) return
        val value = source.weightKg
        var k = 0
        val changed = mutableListOf<WorkoutSetEntity>()
        for (j in from + 1 until rows.size) {
            val r = rows[j]
            if (parseType(r.type) == SetType.WARMUP) continue
            if (source.side != null && r.side != source.side) continue
            if (source.side == null && r.side != null) continue
            k++
            if (r.done || r.manualWeight) continue
            val w = if (step > 0 && value != null) Backoff.at(value, k, step) else value
            changed += r.copy(weightKg = w)
        }
        if (changed.isNotEmpty()) repo.updateSets(changed)
        // The first work set sets the target the open warm-ups ramp toward.
        val firstWork = rows.firstOrNull { parseType(it.type) != SetType.WARMUP }
        if (firstWork?.id == source.id || (source.side == Side.R.name && rows.getOrNull(from - 1)?.id == firstWork?.id)) {
            reramp(item, rows, value ?: 0.0)
        }
    }

    private suspend fun reramp(item: WorkoutExerciseEntity, rows: List<WorkoutSetEntity>, target: Double) {
        if (target <= 0) return
        val t = decodeTarget(item.target)
        val ex = exercises.get(item.exerciseId)
        val settings = trainingSettings.current()
        val step = t?.inc ?: ExerciseKinds.increment(ex?.bodyPart.orEmpty())
        val ramp = SetPlan.Ramp(Equipment.ownedWeights(settings, ex, t?.bodyweight ?: false, t?.perSide ?: false, t?.dbLoad), step)
        val floor = Equipment.barWeight(settings, ex) ?: 0.0
        var from = 0.0
        val changed = mutableListOf<WorkoutSetEntity>()
        var i = 0
        while (i < rows.size && parseType(rows[i].type) == SetType.WARMUP) {
            val pair = rows[i].side == Side.L.name && rows.getOrNull(i + 1)?.side == Side.R.name
            val unit = if (pair) rows.subList(i, i + 2) else rows.subList(i, i + 1)
            if (unit.all { it.done }) {
                from = unit.maxOf { it.weightKg ?: 0.0 }
            } else if (unit.none { it.manualWeight }) {
                val w = SetPlan.rampTo(from, target, ramp, floor)
                changed += unit.filter { !it.done }.map { it.copy(weightKg = w.takeIf { x -> x > 0 }) }
                from = w
            } else {
                from = unit.maxOf { it.weightKg ?: 0.0 }
            }
            i += unit.size
        }
        if (changed.isNotEmpty()) repo.updateSets(changed)
    }

    fun setType(setId: Long, type: SetType) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            repo.updateSet(s.copy(type = type.name))
        }
    }

    /** Effort on the scale being logged; null clears it. */
    fun setEffort(setId: Long, scale: EffortScale, value: Double?) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            repo.updateSet(if (scale == EffortScale.RPE) s.copy(rpe = value, rir = null) else s.copy(rir = value, rpe = null))
        }
    }

    fun toggleFailure(setId: Long) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            if (parseType(s.type) == SetType.WARMUP) return@withLock
            repo.updateSet(s.copy(failure = !s.failure))
        }
    }

    fun setSetNote(setId: Long, note: String) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            repo.updateSet(s.copy(note = note.trim().take(500).ifEmpty { null }))
        }
    }

    private suspend fun rowsOf(itemId: Long): List<WorkoutSetEntity> {
        val item = repo.item(itemId) ?: return emptyList()
        return repo.setsOf(item.workoutId).filter { it.workoutExerciseId == itemId }.sortedBy { it.position }
    }

    /** The rows a set number takes at [setId]: a per-side pair moves together. */
    private fun spanOf(rows: List<WorkoutSetEntity>, setId: Long): IntRange {
        val i = rows.indexOfFirst { it.id == setId }
        if (i < 0) return IntRange.EMPTY
        if (rows[i].side == Side.L.name && rows.getOrNull(i + 1)?.side == Side.R.name) return i..i + 1
        if (rows[i].side == Side.R.name && rows.getOrNull(i - 1)?.side == Side.L.name) return i - 1..i
        return i..i
    }

    private suspend fun renumber(rows: List<WorkoutSetEntity>) {
        repo.updateSets(rows.mapIndexed { i, r -> r.copy(position = i) }.filterIndexed { i, r -> rows[i].position != r.position })
    }

    /** Writes [rows] as the exercise's sets in this order: existing rows updated, new ones (id 0) inserted. */
    private suspend fun rewrite(rows: List<WorkoutSetEntity>) {
        val placed = rows.mapIndexed { i, r -> r.copy(position = i) }
        repo.updateSets(placed.filter { it.id != 0L })
        repo.insertSets(placed.filter { it.id == 0L })
    }

    /** "One more like this one": a copy right below it, unticked, without drops, bursts or notes. */
    fun copySet(setId: Long) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val rows = rowsOf(s.workoutExerciseId)
            val span = spanOf(rows, setId)
            if (span.isEmpty()) return@withLock
            val copies = rows.slice(span).map {
                it.copy(id = 0, done = false, doneAt = null, manualWeight = false, extra = null, note = null, rir = null, rpe = null, type = if (parseType(it.type) == SetType.WARMUP) it.type else SetType.WORKING.name)
            }
            rewrite(rows.take(span.last + 1) + copies + rows.drop(span.last + 1))
        }
    }

    /** Removes the set (both sides of a pair), never the exercise's last; Undo puts it back. */
    fun deleteSet(setId: Long) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val rows = rowsOf(s.workoutExerciseId)
            val span = spanOf(rows, setId)
            if (span.isEmpty() || rows.size <= span.count()) return@withLock
            val removed = rows.slice(span)
            removed.forEach { repo.deleteSet(it.id) }
            renumber(rows.filterIndexed { i, _ -> i !in span })
            _deleted.value = DeletedSets(s.workoutExerciseId, removed)
        }
    }

    fun undoDelete() = scope.launch {
        lock.withLock {
            val d = _deleted.value ?: return@withLock
            _deleted.value = null
            val rows = rowsOf(d.itemId)
            val at = d.rows.first().position.coerceIn(0, rows.size)
            rewrite(rows.take(at) + d.rows.map { it.copy(id = 0) } + rows.drop(at))
        }
    }

    fun dismissUndo() {
        _deleted.value = null
    }

    /** Makes a plain set a warm-up, moved to the end of the warm-ups (openGym makeWarmupAt). */
    fun makeWarmup(setId: Long) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            if (s.side != null || parseType(s.type) != SetType.WORKING) return@withLock
            val rows = rowsOf(s.workoutExerciseId).filter { it.id != setId }
            val firstWork = rows.indexOfFirst { parseType(it.type) != SetType.WARMUP }.let { if (it < 0) rows.size else it }
            val warm = s.copy(type = SetType.WARMUP.name, failure = false, extra = null, rir = null, rpe = null)
            rewrite(rows.take(firstWork) + warm + rows.drop(firstWork))
        }
    }

    /** And back: the warm-up becomes the first work set. */
    fun makeWork(setId: Long) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            if (parseType(s.type) != SetType.WARMUP) return@withLock
            val rows = rowsOf(s.workoutExerciseId).filter { it.id != setId }
            val firstWork = rows.indexOfFirst { parseType(it.type) != SetType.WARMUP }.let { if (it < 0) rows.size else it }
            val work = s.copy(type = SetType.WORKING.name)
            rewrite(rows.take(firstWork) + work + rows.drop(firstWork))
        }
    }

    /** Adds a set copying the last work set's values. */
    fun addSet(itemId: Long) = scope.launch {
        lock.withLock {
            val rows = rowsOf(itemId)
            val lastWork = rows.lastOrNull { parseType(it.type) != SetType.WARMUP } ?: rows.lastOrNull()
            val span = lastWork?.let { spanOf(rows, it.id) } ?: IntRange.EMPTY
            val seed = if (span.isEmpty()) emptyList() else rows.slice(span)
            val copies = seed.ifEmpty { listOf(blankRow(itemId)) }.map { r ->
                r.copy(id = 0, done = false, doneAt = null, manualWeight = false, note = null, rir = null, rpe = null, isMax = false, type = if (r.extra != null) r.type else SetType.WORKING.name,
                    extra = encodeExtra(decodeExtra(r.extra).let { e -> e.copy(drops = e.drops.map { it.copy(done = false) }, clusters = e.clusters.map { it.copy(done = false) }) }))
            }
            rewrite(rows + copies)
        }
    }

    private fun blankRow(itemId: Long) = WorkoutSetEntity(0, itemId, 0, SetType.WORKING.name, null, null, null, null, null, false, null, null, null)

    /** A warm-up added at the end of the warm-ups, halfway to the work weight (openGym insertWarmupRow). */
    fun addWarmupSet(itemId: Long) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            val target = decodeTarget(item.target)
            val ex = exercises.get(item.exerciseId)
            val settings = trainingSettings.current()
            val rows = rowsOf(itemId)
            val firstWork = rows.indexOfFirst { parseType(it.type) != SetType.WARMUP }
            val at = if (firstWork < 0) rows.size else firstWork
            val prev = rows.getOrNull(at - 1)
            val work = rows.getOrNull(firstWork)
            val step = target?.inc ?: ExerciseKinds.increment(ex?.bodyPart.orEmpty())
            val owned = Equipment.ownedWeights(settings, ex, target?.bodyweight ?: false, target?.perSide ?: false, target?.dbLoad)
            val floor = Equipment.barWeight(settings, ex) ?: 0.0
            val w = SetPlan.rampTo(prev?.weightKg ?: 0.0, work?.weightKg ?: target?.weight ?: 0.0, SetPlan.Ramp(owned, step), floor)
            val warm = WorkoutSetEntity(
                0, itemId, at, SetType.WARMUP.name, w.takeIf { it > 0 }, work?.reps ?: prev?.reps ?: target?.reps,
                if (target?.mode == LogMode.TIME) prev?.durationSec ?: work?.durationSec ?: target.sec else null,
                null, null, false, null, null, null,
            )
            rewrite(rows.take(at) + warm + rows.drop(at))
        }
    }

    fun markAllDone(itemId: Long) = scope.launch {
        lock.withLock {
            val now = clock.now().toEpochMilliseconds()
            repo.updateSets(rowsOf(itemId).filter { !it.done }.map { it.copy(done = true, doneAt = now, weightKg = it.weightKg ?: it.targetWeightKg, reps = it.reps ?: it.targetReps) })
        }
    }

    // ----- Drop-sets and rest-pause -----

    private suspend fun stepFor(itemId: Long): Pair<Double, ((Double) -> Double)?> {
        val item = repo.item(itemId) ?: return 2.5 to null
        val target = decodeTarget(item.target)
        val ex = exercises.get(item.exerciseId)
        val settings = trainingSettings.current()
        val step = target?.inc ?: ExerciseKinds.increment(ex?.bodyPart.orEmpty())
        return step to Equipment.dropGrid(settings, ex, target?.bodyweight ?: false, target?.perSide ?: false, target?.dbLoad)
    }

    /** Adds a weight drop after the set: about 20% lighter, same reps (both sides of a pair). */
    fun addDrop(setId: Long) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val (step, grid) = stepFor(s.workoutExerciseId)
            val pct = decodeTarget(repo.item(s.workoutExerciseId)?.target)?.intensifier?.pct ?: 20
            val rows = rowsOf(s.workoutExerciseId)
            repo.updateSets(rows.slice(spanOf(rows, setId)).map { r ->
                val extra = decodeExtra(r.extra)
                val from = extra.drops.lastOrNull()?.w ?: r.weightKg ?: 0.0
                r.copy(type = SetType.DROP.name, extra = encodeExtra(extra.copy(drops = extra.drops + Drop(SetPlan.nextDropWeight(from, pct, grid, step), r.reps ?: 0))))
            })
        }
    }

    fun updateDrop(setId: Long, index: Int, drop: Drop) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val extra = decodeExtra(s.extra)
            if (index !in extra.drops.indices) return@withLock
            repo.updateSet(s.copy(extra = encodeExtra(extra.copy(drops = extra.drops.toMutableList().apply { set(index, drop) }))))
        }
    }

    fun removeDrop(setId: Long, index: Int) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val rows = rowsOf(s.workoutExerciseId)
            repo.updateSets(rows.slice(spanOf(rows, setId)).map { r ->
                val extra = decodeExtra(r.extra)
                val drops = extra.drops.filterIndexed { i, _ -> i != index }
                r.copy(type = if (drops.isEmpty()) SetType.WORKING.name else r.type, extra = encodeExtra(extra.copy(drops = drops)))
            })
        }
    }

    /** Adds a rest-pause burst of about half the previous reps; the set's reps grow by it. */
    fun addBurst(setId: Long) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val restSec = trainingSettings.current().restPauseSec
            val rows = rowsOf(s.workoutExerciseId)
            repo.updateSets(rows.slice(spanOf(rows, setId)).map { r ->
                val extra = decodeExtra(r.extra)
                val added = SetPlan.nextBurstReps(extra.clusters.lastOrNull()?.r ?: r.reps ?: 0)
                r.copy(type = SetType.RESTPAUSE.name, reps = (r.reps ?: 0) + added, extra = encodeExtra(extra.copy(clusters = extra.clusters + Burst(added, restSec))))
            })
        }
    }

    fun updateBurst(setId: Long, index: Int, reps: Int) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val extra = decodeExtra(s.extra)
            val cur = extra.clusters.getOrNull(index) ?: return@withLock
            val diff = reps - cur.r
            repo.updateSet(s.copy(reps = max(0, (s.reps ?: 0) + diff), extra = encodeExtra(extra.copy(clusters = extra.clusters.toMutableList().apply { set(index, cur.copy(r = reps)) }))))
        }
    }

    fun removeBurst(setId: Long, index: Int) = scope.launch {
        lock.withLock {
            val s = repo.set(setId) ?: return@withLock
            val rows = rowsOf(s.workoutExerciseId)
            repo.updateSets(rows.slice(spanOf(rows, setId)).map { r ->
                val extra = decodeExtra(r.extra)
                val removed = extra.clusters.getOrNull(index)?.r ?: 0
                val clusters = extra.clusters.filterIndexed { i, _ -> i != index }
                r.copy(type = if (clusters.isEmpty()) SetType.WORKING.name else r.type, reps = max(0, (r.reps ?: 0) - removed), extra = encodeExtra(extra.copy(clusters = clusters)))
            })
        }
    }

    // ----- Timed sets -----

    /** Starts holding a timed set; at the target it buzzes and, unless you keep timing, logs the set. */
    fun startHold(setId: Long) = scope.launch {
        val s = repo.set(setId) ?: return@launch
        val target = s.durationSec ?: s.targetSec ?: Slot.DEFAULT_SEC
        skipRest()
        hold.value = HoldState(setId, clock.now().toEpochMilliseconds(), target)
        holdJob?.cancel()
        holdJob = scope.launch {
            delay(target * 1000L)
            val h = hold.value ?: return@launch
            if (h.setId != setId) return@launch
            val settings = trainingSettings.current()
            notifier.restFinished(settings.vibrate, settings.sound)
            if (!settings.keepTimingAfterTarget) {
                // Clear the hold without cancelling this very job, so the rest after the set still starts.
                hold.value = null
                completeSetNow(setId, SetEdit(s.weightKg, s.reps, target, speedKmh = s.speedKmh, incline = s.incline))
            } else {
                delay(KEEP_TIMING_MAX_SEC * 1000L)
                if (hold.value?.setId == setId) stopHold()
            }
        }
    }

    /** Stops the hold and logs how long it lasted. */
    fun stopHold() = scope.launch {
        val h = hold.value ?: return@launch
        val elapsed = ((clock.now().toEpochMilliseconds() - h.startedAtMs) / 1000).toInt()
        val s = repo.set(h.setId) ?: return@launch
        stopHoldTimer()
        completeSetNow(h.setId, SetEdit(s.weightKg, s.reps, max(1, min(elapsed, h.targetSec + KEEP_TIMING_MAX_SEC)), speedKmh = s.speedKmh, incline = s.incline))
    }

    fun cancelHold() = stopHoldTimer()

    private fun stopHoldTimer() {
        holdJob?.cancel()
        hold.value = null
    }

    // ----- Exercises -----

    fun select(index: Int) {
        currentIndex.value = index
    }

    /** Adds an exercise shaped like its last session (openGym freestyleConfig). */
    fun addExercise(workoutId: Long, exerciseId: String) = scope.launch {
        lock.withLock {
            val items = repo.items(workoutId)
            val history = repo.history(listOf(exerciseId), excludeWorkout = workoutId)[exerciseId].orEmpty()
            val ex = exercises.get(exerciseId)
            val lastEntry = history.lastOrNull { !it.excluded && it.doneWork().isNotEmpty() }
            val lastSets = lastEntry?.workUnits()?.size
            val slot = Slot.freestyle(ex, exerciseId, lastEntry?.target, lastSets, 0)
            // Adding mid-exercise keeps you on the sets you are doing; move on only from a finished one.
            val current = items.getOrNull(currentIndex.value)
            val currentDone = current == null || rowsOf(current.id).all { it.done }
            insertBuilt(workoutId, (items.maxOfOrNull { it.position } ?: -1) + 1, slot, history, trainingSettings.current(), null)
            if (currentDone && repo.workoutEntity(workoutId)?.state == WorkoutRepository.STATE_ACTIVE) currentIndex.value = repo.items(workoutId).size - 1
        }
    }

    /** Another exercise in the slot; an untouched one is rebuilt from the new exercise's history. */
    fun replaceExercise(itemId: Long, exerciseId: String) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            val rows = rowsOf(itemId)
            if (rows.none { it.done }) {
                val ex = exercises.get(exerciseId)
                val history = repo.history(listOf(exerciseId), excludeWorkout = item.workoutId)[exerciseId].orEmpty()
                val old = decodeTarget(item.target)
                val lastEntry = history.lastOrNull { !it.excluded && it.doneWork().isNotEmpty() }
                val slot = Slot.freestyle(ex, exerciseId, lastEntry?.target ?: old?.copy(mode = ex?.recordType?.mode ?: old.mode), rows.count { parseType(it.type) != SetType.WARMUP }.coerceAtLeast(1), item.restSec)
                val built = SetPlan.build(slot, history, trainingSettings.current())
                rows.forEach { repo.deleteSet(it.id) }
                repo.insertSets(built.units.flatten().mapIndexed { i, r -> r.toEntity(itemId, i) })
                repo.updateItem(item.copy(exerciseId = exerciseId, routineExerciseId = null, target = encodeTarget(built.target)))
            } else {
                repo.updateItem(item.copy(exerciseId = exerciseId, routineExerciseId = null))
            }
        }
    }

    fun moveExercise(itemId: Long, up: Boolean) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            val list = repo.items(item.workoutId).sortedBy { it.position }.toMutableList()
            val i = list.indexOfFirst { it.id == itemId }
            val j = if (up) i - 1 else i + 1
            if (i < 0 || j !in list.indices) return@withLock
            list.add(j, list.removeAt(i))
            repo.updateItems(cleanGroups(list).mapIndexed { index, e -> e.copy(position = index) })
            if (repo.workoutEntity(item.workoutId)?.state == WorkoutRepository.STATE_ACTIVE) currentIndex.value = j
        }
    }

    /** Joins an exercise with the next (or previous) one into a superset. */
    fun pairSuperset(itemId: Long, withNext: Boolean) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            val list = repo.items(item.workoutId).sortedBy { it.position }
            val i = list.indexOfFirst { it.id == itemId }
            val j = if (withNext) i + 1 else i - 1
            val other = list.getOrNull(j) ?: return@withLock
            val group = item.supersetGroup ?: other.supersetGroup ?: "w" + clock.now().toEpochMilliseconds().toString(36)
            val old = listOfNotNull(item.supersetGroup, other.supersetGroup).toSet()
            repo.updateItems(list.map { e -> if (e.id == item.id || e.id == other.id || e.supersetGroup in old) e.copy(supersetGroup = group) else e })
        }
    }

    fun unpairSuperset(itemId: Long) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            val list = repo.items(item.workoutId).sortedBy { it.position }.map { if (it.id == itemId) it.copy(supersetGroup = null) else it }
            repo.updateItems(cleanGroups(list))
        }
    }

    private fun cleanGroups(list: List<WorkoutExerciseEntity>): List<WorkoutExerciseEntity> = list.mapIndexed { i, e ->
        val g = e.supersetGroup ?: return@mapIndexed e
        if (list.getOrNull(i - 1)?.supersetGroup == g || list.getOrNull(i + 1)?.supersetGroup == g) e else e.copy(supersetGroup = null)
    }

    fun removeExercise(itemId: Long) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            repo.deleteItem(itemId)
            val rest = cleanGroups(repo.items(item.workoutId).sortedBy { it.position })
            repo.updateItems(rest.mapIndexed { index, e -> e.copy(position = index) })
            currentIndex.value = currentIndex.value.coerceAtMost(max(0, rest.lastIndex))
        }
    }

    /** A note on this session's exercise; pinned, it comes back next time. */
    fun setNote(itemId: Long, note: String, pin: Boolean = false) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            val text = note.trim().take(500).ifEmpty { null }
            repo.updateItem(item.copy(note = text, notePin = pin && text != null))
        }
    }

    fun setRest(itemId: Long, restSec: Int) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            repo.updateItem(item.copy(restSec = max(0, restSec)))
        }
    }

    /** Leaves this exercise's session out of progression (a light day, a tweak). */
    fun setNoProg(itemId: Long, noProg: Boolean) = scope.launch {
        lock.withLock {
            val item = repo.item(itemId) ?: return@withLock
            repo.updateItem(item.copy(noProg = noProg))
        }
    }

    /** Writes this session's sets, top weight and rest back into the routine's slot. */
    suspend fun updateRoutineFrom(itemId: Long): Boolean = lock.withLock {
        val item = repo.item(itemId) ?: return false
        val reId = item.routineExerciseId ?: return false
        val re = programs.routineExercise(reId) ?: return false
        val rows = rowsOf(itemId)
        val work = rows.filter { parseType(it.type) != SetType.WARMUP }
        val units = PastEntry.units(work.map { PastSet(parseType(it.type), it.weightKg, it.reps, it.durationSec, it.speedKmh, it.incline, it.side?.let(Side::valueOf), it.isMax, it.failure, it.done) })
        val warmups = PastEntry.units(rows.filter { parseType(it.type) == SetType.WARMUP }.map { PastSet(SetType.WARMUP, it.weightKg, it.reps, it.durationSec, null, null, it.side?.let(Side::valueOf), false, false, it.done) }).size
        val top = units.maxOfOrNull { it.weight }?.takeIf { it > 0 }
        programs.updateExercise(
            re.copy(
                sets = units.size.coerceAtLeast(1),
                warmups = warmups,
                weightKg = top ?: re.weightKg,
                restSec = item.restSec,
            ),
        )
        true
    }

    // ----- Rest -----

    private suspend fun startRest(itemId: Long, seconds: Int) {
        restJob?.cancel()
        if (seconds <= 0) {
            rest.value = null
            return
        }
        val ends = clock.now().toEpochMilliseconds() + seconds * 1000L
        rest.value = RestState(itemId, ends, seconds)
        scheduleRestEnd()
    }

    private fun scheduleRestEnd() {
        restJob?.cancel()
        val r = rest.value ?: return
        restJob = scope.launch {
            delay(max(0, r.endsAtMs - clock.now().toEpochMilliseconds()))
            if (rest.value == r) {
                rest.value = null
                val s = trainingSettings.current()
                notifier.restFinished(s.vibrate, s.sound)
            }
        }
    }

    fun adjustRest(deltaSec: Int) {
        val r = rest.value ?: return
        val ends = r.endsAtMs + deltaSec * 1000L
        if (ends <= clock.now().toEpochMilliseconds()) {
            skipRest()
            return
        }
        rest.value = r.copy(endsAtMs = ends, totalSec = max(1, r.totalSec + deltaSec))
        scheduleRestEnd()
    }

    fun skipRest() {
        restJob?.cancel()
        rest.value = null
    }

    // ----- Finishing and editing -----

    /** Ends the running workout; returns its id for the summary. */
    suspend fun finish(): Long? = lock.withLock {
        val w = repo.activeEntity() ?: return null
        skipRest()
        stopHoldTimer()
        repo.updateWorkout(w.copy(endedAt = endFor(w.startedAt, repo.setsOf(w.id).mapNotNull { it.doneAt }.maxOrNull()), state = WorkoutRepository.STATE_DONE))
        recalcKcal(w.id)
        w.id
    }

    /**
     * When a workout ends: now, unless it was left running long after the last set (forgotten
     * overnight), in which case it ends a couple of minutes after that set.
     */
    private fun endFor(startedAt: Long, lastSetAt: Long?): Long {
        val now = clock.now().toEpochMilliseconds()
        val last = lastSetAt ?: startedAt
        return if (now - last > STALE_MS) last + TAIL_MS else now
    }

    /** True when the running workout looks forgotten: nothing logged for [STALE_MS]. */
    suspend fun isStale(): Boolean {
        val w = repo.activeEntity() ?: return false
        val last = repo.setsOf(w.id).mapNotNull { it.doneAt }.maxOrNull() ?: w.startedAt
        return clock.now().toEpochMilliseconds() - last > STALE_MS
    }

    suspend fun discardActive() = lock.withLock {
        val w = repo.activeEntity() ?: return
        skipRest()
        stopHoldTimer()
        repo.deleteWorkout(w.id)
    }

    suspend fun rename(workoutId: Long, name: String) {
        val w = repo.workoutEntity(workoutId) ?: return
        repo.updateWorkout(w.copy(name = name.trim().take(60).ifEmpty { w.name }))
    }

    suspend fun setSessionNote(workoutId: Long, note: String) {
        val w = repo.workoutEntity(workoutId) ?: return
        repo.updateWorkout(w.copy(note = note.trim().take(500).ifEmpty { null }))
    }

    suspend fun setWorkoutNoProg(workoutId: Long, noProg: Boolean) {
        val w = repo.workoutEntity(workoutId) ?: return
        repo.updateWorkout(w.copy(noProg = noProg))
    }

    suspend fun setFeel(workoutId: Long, feel: Feel?) {
        val w = repo.workoutEntity(workoutId) ?: return
        repo.updateWorkout(w.copy(feel = feel?.name))
    }

    suspend fun setTimes(workoutId: Long, start: Instant, end: Instant) {
        val w = repo.workoutEntity(workoutId) ?: return
        repo.updateWorkout(w.copy(startedAt = start.toEpochMilliseconds(), endedAt = max(end.toEpochMilliseconds(), start.toEpochMilliseconds() + 60_000)))
        recalcKcal(workoutId)
    }

    suspend fun delete(workoutId: Long) = repo.deleteWorkout(workoutId)

    /** MET × body weight × duration (PRD WO-12). */
    private suspend fun recalcKcal(workoutId: Long) {
        val w = repo.workoutEntity(workoutId) ?: return
        val end = w.endedAt ?: return
        val minutes = (end - w.startedAt) / 60_000.0
        val kg = body.latest.first()?.weightKg ?: profiles.goal.first()?.startWeightKg ?: DEFAULT_WEIGHT_KG
        repo.updateWorkout(w.copy(kcal = WorkoutMath.kcal(kg, minutes)))
    }

    private fun notice(ui: ActiveWorkoutUi): WorkoutNotice {
        val item = ui.current
        val open = item?.sets?.firstOrNull { !it.done }
        val text = when {
            item == null -> tr("${ui.workout.setsDone} / ${ui.workout.setsPlanned} 组", "${ui.workout.setsDone} / ${ui.workout.setsPlanned} sets")
            open == null -> tr("${item.name} · 已完成", "${item.name} · done")
            else -> {
                val work = item.units.filter { u -> !u.first().warmup }
                val index = work.indexOfFirst { u -> u.any { it.id == open.id } }
                val side = open.side?.let { " · ${it.label}" }.orEmpty()
                val label = if (open.warmup) tr("热身", "Warm-up") else tr("第 ${index + 1} / ${work.size} 组$side", "Set ${index + 1} of ${work.size}$side")
                val value = when (item.mode) {
                    LogMode.REPS -> listOfNotNull(open.weightKg?.takeIf { it > 0 }?.let { "${NumberText.oneDecimalTrim(it)} kg" }, open.reps?.let { tr("$it 次", "$it reps") }).joinToString(" × ")
                    LogMode.TIME -> open.durationSec?.let { tr("$it 秒", "$it s") }.orEmpty()
                    LogMode.CARDIO -> open.durationSec?.let { tr("${it / 60} 分钟", "${it / 60} min") }.orEmpty()
                }
                listOf(item.name, label, value).filter { it.isNotEmpty() }.joinToString(" · ")
            }
        }
        return WorkoutNotice(
            title = ui.workout.name,
            text = text,
            startedAtMs = ui.workout.startedAt.toEpochMilliseconds(),
            restEndsAtMs = ui.rest?.endsAtMs,
            canCompleteSet = open != null && item.mode != LogMode.TIME,
        )
    }

    private companion object {
        const val DEFAULT_WEIGHT_KG = 70.0
        const val KEEP_TIMING_MAX_SEC = 15 * 60
    }
}

private fun PlanRow.toEntity(itemId: Long, position: Int) = WorkoutSetEntity(
    id = 0,
    workoutExerciseId = itemId,
    position = position,
    type = type.name,
    weightKg = weight,
    reps = reps,
    durationSec = sec,
    distanceM = null,
    rpe = null,
    done = done,
    doneAt = null,
    targetWeightKg = if (warmup) null else weight,
    targetReps = if (warmup || failure) null else reps,
    side = side?.name,
    failure = failure,
    isMax = isMax,
    extra = encodeExtra(app.kilo.domain.training.SetExtra(drops, clusters)),
    speedKmh = speed,
    incline = incline,
    targetSec = sec,
)

/** A running workout with nothing logged for three hours is treated as forgotten. */
private const val STALE_MS = 3 * 60 * 60 * 1000L

/** How long after its last set a forgotten workout is taken to have ended. */
private const val TAIL_MS = 2 * 60 * 1000L
