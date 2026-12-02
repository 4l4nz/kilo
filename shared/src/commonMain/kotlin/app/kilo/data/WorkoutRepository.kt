package app.kilo.data

import app.kilo.data.db.SetHistoryRow
import app.kilo.data.db.WorkoutDao
import app.kilo.data.db.WorkoutEntity
import app.kilo.data.db.WorkoutExerciseEntity
import app.kilo.data.db.WorkoutSetEntity
import app.kilo.domain.training.EntryTarget
import app.kilo.domain.training.Exercise
import app.kilo.domain.training.Feel
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.PastEntry
import app.kilo.domain.training.PastSet
import app.kilo.domain.training.SetExtra
import app.kilo.domain.training.SetType
import app.kilo.domain.training.SetValue
import app.kilo.domain.training.Side
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.Instant
import kotlinx.datetime.toLocalDateTime

internal fun decodeTarget(s: String?): EntryTarget? =
    s?.takeIf { it.isNotBlank() && it != "{}" }?.let { runCatching { TrainingJson.decodeFromString<EntryTarget>(it) }.getOrNull() }

internal fun encodeTarget(t: EntryTarget): String = TrainingJson.encodeToString(t)

internal fun decodeExtra(s: String?): SetExtra =
    s?.takeIf { it.isNotBlank() }?.let { runCatching { TrainingJson.decodeFromString<SetExtra>(it) }.getOrNull() } ?: SetExtra()

internal fun encodeExtra(e: SetExtra): String? = if (e.isEmpty) null else TrainingJson.encodeToString(e)

internal fun parseType(s: String): SetType = runCatching { SetType.valueOf(s) }.getOrDefault(SetType.WORKING)

data class WorkoutSet(
    val id: Long,
    val position: Int,
    val type: SetType,
    val weightKg: Double?,
    val reps: Int?,
    val durationSec: Int?,
    val distanceM: Double?,
    val rpe: Double?,
    val rir: Double?,
    val done: Boolean,
    val doneAt: Instant?,
    val targetWeightKg: Double?,
    val targetReps: Int?,
    val targetSec: Int?,
    val side: Side?,
    val failure: Boolean,
    val isMax: Boolean,
    val manualWeight: Boolean,
    val extra: SetExtra,
    val note: String?,
    val speedKmh: Double?,
    val incline: Double?,
) {
    val value: SetValue get() = SetValue(weightKg, reps)
    val warmup: Boolean get() = type == SetType.WARMUP

    /** Load × reps, a drop-set's drops included (a rest-pause row's reps already are its total). */
    val volume: Double
        get() {
            val main = if ((weightKg ?: 0.0) > 0 && (reps ?: 0) > 0) weightKg!! * reps!! else 0.0
            return main + extra.drops.sumOf { it.w * it.r }
        }
}

data class WorkoutItem(
    val id: Long,
    val position: Int,
    val exerciseId: String,
    val exercise: Exercise?,
    val routineExerciseId: Long?,
    val restSec: Int,
    val note: String?,
    val notePin: Boolean,
    val noProg: Boolean,
    val supersetGroup: String?,
    val target: EntryTarget?,
    val sets: List<WorkoutSet>,
) {
    val name: String get() = exercise?.name ?: exerciseId
    val mode: LogMode get() = target?.mode ?: exercise?.recordType?.mode ?: LogMode.REPS
    val doneCounting: List<WorkoutSet> get() = sets.filter { it.done && it.type.counts }
    val finished: Boolean get() = sets.isNotEmpty() && sets.all { it.done }

    /** Set numbers: a per-side L/R pair is one. */
    val units: List<List<WorkoutSet>>
        get() {
            val out = mutableListOf<List<WorkoutSet>>()
            var i = 0
            while (i < sets.size) {
                val n = sets.getOrNull(i + 1)
                if (sets[i].side == Side.L && n?.side == Side.R) {
                    out += listOf(sets[i], n); i += 2
                } else {
                    out += listOf(sets[i]); i++
                }
            }
            return out
        }
}

data class Workout(
    val id: Long,
    val routineId: Long?,
    val programId: Long?,
    val name: String,
    val focus: String,
    val startedAt: Instant,
    val endedAt: Instant?,
    val kcal: Double?,
    val feel: Feel?,
    val note: String?,
    val active: Boolean,
    val noProg: Boolean,
    val items: List<WorkoutItem>,
) {
    val setsDone: Int get() = items.sumOf { i -> i.sets.count { it.done && it.type.counts } }
    val setsPlanned: Int get() = items.sumOf { i -> i.sets.count { it.type.counts } }
    val volumeKg: Double get() = items.sumOf { i -> i.doneCounting.sumOf { it.volume } }
}

/** Workouts and their sets; history lookups for prefill, progression and records. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutRepository(
    private val dao: WorkoutDao,
    private val exercises: ExerciseRepository,
) {
    val active: Flow<Workout?> = dao.observeActive().flatMapLatest { w -> if (w == null) flowOf(null) else observeFull(w.id) }

    fun observe(id: Long): Flow<Workout?> = observeFull(id)

    private fun observeFull(id: Long): Flow<Workout?> =
        combine(dao.observe(id), dao.observeExercises(id), dao.observeSets(id), exercises.all) { w, items, sets, all ->
            if (w == null) null else assemble(w, items, sets, all.associateBy { it.id })
        }

    suspend fun get(id: Long): Workout? {
        val w = dao.get(id) ?: return null
        val items = dao.exercises(id)
        return assemble(w, items, dao.sets(id), exercises.byIds(items.map { it.exerciseId }))
    }

    suspend fun activeEntity(): WorkoutEntity? = dao.active()

    fun recent(limit: Int): Flow<List<WorkoutEntity>> = dao.observeRecent(limit)

    fun allDone(): Flow<List<WorkoutEntity>> = dao.observeAllDone()

    fun doneBetween(from: Instant, to: Instant): Flow<List<WorkoutEntity>> = dao.observeDone(from.toEpochMilliseconds(), to.toEpochMilliseconds())

    suspend fun doneBetweenNow(from: Instant, to: Instant): List<WorkoutEntity> = dao.done(from.toEpochMilliseconds(), to.toEpochMilliseconds())

    fun historyBetween(from: Instant, to: Instant): Flow<List<SetHistoryRow>> = dao.observeHistoryBetween(from.toEpochMilliseconds(), to.toEpochMilliseconds())

    suspend fun lastOfProgram(programId: Long): WorkoutEntity? = dao.lastOfProgram(programId)

    /** Every finished workout reduced to what statistics read, oldest first. */
    fun statWorkouts(zone: kotlinx.datetime.TimeZone): Flow<List<app.kilo.domain.training.StatWorkout>> =
        combine(dao.observeAllDone(), dao.observeHistoryBetween(0, Long.MAX_VALUE / 2), exercises.all) { list, rows, all ->
            val known = all.associateBy { it.id }
            val byWorkout = rows.groupBy { it.workoutId }
            list.sortedBy { it.startedAt }.map { w ->
                val items = byWorkout[w.id].orEmpty().groupBy { it.workoutExerciseId }.values.map { entry ->
                    val first = entry.first()
                    val ex = known[first.exerciseId]
                    val target = decodeTarget(first.target)
                    app.kilo.domain.training.StatItem(
                        exerciseId = first.exerciseId,
                        exercise = ex,
                        mode = target?.mode ?: ex?.recordType?.mode ?: LogMode.REPS,
                        bodyweight = target?.bodyweight ?: (ex?.let { app.kilo.domain.training.Slot.bodyweightOf(it, app.kilo.domain.training.ExerciseConfig()) } ?: false),
                        sets = entry.sortedBy { it.position }.map { r ->
                            val t = parseType(r.type)
                            app.kilo.domain.training.StatSet(
                                weight = r.weightKg, reps = r.reps, sec = r.durationSec, warmup = t == SetType.WARMUP, done = r.done,
                                rir = r.rir, rpe = r.rpe, failure = r.failure || t == SetType.FAILURE,
                                dropVolume = decodeExtra(r.extra).drops.sumOf { it.w * it.r },
                            )
                        },
                    )
                }
                val start = Instant.fromEpochMilliseconds(w.startedAt)
                app.kilo.domain.training.StatWorkout(
                    id = w.id,
                    day = start.toLocalDateTime(zone).date,
                    startedAtMs = w.startedAt,
                    minutes = (((w.endedAt ?: w.startedAt) - w.startedAt) / 60_000).toInt(),
                    items = items,
                )
            }
        }

    suspend fun pinnedNote(exerciseId: String, excludeWorkout: Long): String? = dao.pinnedNote(exerciseId, excludeWorkout)?.trim()?.ifEmpty { null }

    // Writes

    suspend fun insertWorkout(w: WorkoutEntity): Long = dao.insert(w)
    suspend fun updateWorkout(w: WorkoutEntity) = dao.update(w)
    suspend fun workoutEntity(id: Long): WorkoutEntity? = dao.get(id)
    suspend fun deleteWorkout(id: Long) = dao.deleteWorkout(id)
    suspend fun insertItem(e: WorkoutExerciseEntity): Long = dao.insertExercise(e)
    suspend fun item(id: Long): WorkoutExerciseEntity? = dao.exercise(id)
    suspend fun items(workoutId: Long): List<WorkoutExerciseEntity> = dao.exercises(workoutId)
    suspend fun updateItem(e: WorkoutExerciseEntity) = dao.updateExercise(e)
    suspend fun updateItems(e: List<WorkoutExerciseEntity>) = dao.updateExercises(e)
    suspend fun deleteItem(id: Long) = dao.deleteExercise(id)
    suspend fun insertSets(sets: List<WorkoutSetEntity>) = dao.insertSets(sets)
    suspend fun insertSet(set: WorkoutSetEntity): Long = dao.insertSet(set)
    suspend fun set(id: Long): WorkoutSetEntity? = dao.set(id)
    suspend fun setsOf(workoutId: Long): List<WorkoutSetEntity> = dao.sets(workoutId)
    suspend fun updateSet(set: WorkoutSetEntity) = dao.updateSet(set)
    suspend fun updateSets(sets: List<WorkoutSetEntity>) = dao.updateSets(sets)
    suspend fun deleteSet(id: Long) = dao.deleteSet(id)

    /** Finished sessions of each exercise, oldest first; ones left out of progression are marked. */
    suspend fun history(exerciseIds: Collection<String>, excludeWorkout: Long? = null): Map<String, List<PastEntry>> {
        if (exerciseIds.isEmpty()) return emptyMap()
        return dao.history(exerciseIds.distinct())
            .filter { it.workoutId != excludeWorkout }
            .groupBy { it.exerciseId }
            .mapValues { (_, rows) -> rows.groupBy { it.workoutExerciseId }.values.map(::entry).sortedBy { it.startedAt } }
    }

    private fun entry(rows: List<SetHistoryRow>): PastEntry {
        val first = rows.first()
        return PastEntry(
            workoutId = first.workoutId,
            startedAt = first.startedAt,
            routineId = first.routineId,
            target = decodeTarget(first.target),
            sets = rows.sortedBy { it.position }.map { it.toPast() },
            excluded = first.noProg,
        )
    }

    private fun assemble(w: WorkoutEntity, items: List<WorkoutExerciseEntity>, sets: List<WorkoutSetEntity>, known: Map<String, Exercise>): Workout {
        val byItem = sets.groupBy { it.workoutExerciseId }
        return Workout(
            id = w.id,
            routineId = w.routineId,
            programId = w.programId,
            name = w.name,
            focus = w.focus,
            startedAt = Instant.fromEpochMilliseconds(w.startedAt),
            endedAt = w.endedAt?.let(Instant::fromEpochMilliseconds),
            kcal = w.kcal,
            feel = w.feel?.let { runCatching { Feel.valueOf(it) }.getOrNull() },
            note = w.note,
            active = w.state == STATE_ACTIVE,
            noProg = w.noProg,
            items = items.sortedBy { it.position }.map { e ->
                WorkoutItem(
                    id = e.id,
                    position = e.position,
                    exerciseId = e.exerciseId,
                    exercise = known[e.exerciseId],
                    routineExerciseId = e.routineExerciseId,
                    restSec = e.restSec,
                    note = e.note,
                    notePin = e.notePin,
                    noProg = e.noProg,
                    supersetGroup = e.supersetGroup,
                    target = decodeTarget(e.target),
                    sets = byItem[e.id].orEmpty().sortedBy { it.position }.map { it.toModel() },
                )
            },
        )
    }

    companion object {
        const val STATE_ACTIVE = "ACTIVE"
        const val STATE_DONE = "DONE"
    }
}

private fun SetHistoryRow.toPast(): PastSet {
    val t = parseType(type)
    return PastSet(
        type = if (t == SetType.FAILURE) SetType.WORKING else t,
        weight = weightKg,
        reps = reps,
        sec = durationSec,
        speed = speedKmh,
        incline = incline,
        side = side?.let { runCatching { Side.valueOf(it) }.getOrNull() },
        isMax = isMax,
        failure = failure || t == SetType.FAILURE,
        done = done,
    )
}

internal fun WorkoutSetEntity.toModel(): WorkoutSet {
    val t = parseType(type)
    return WorkoutSet(
        id = id,
        position = position,
        type = if (t == SetType.FAILURE) SetType.WORKING else t,
        weightKg = weightKg,
        reps = reps,
        durationSec = durationSec,
        distanceM = distanceM,
        rpe = rpe,
        rir = rir,
        done = done,
        doneAt = doneAt?.let(Instant::fromEpochMilliseconds),
        targetWeightKg = targetWeightKg,
        targetReps = targetReps,
        targetSec = targetSec,
        side = side?.let { runCatching { Side.valueOf(it) }.getOrNull() },
        failure = failure || t == SetType.FAILURE,
        isMax = isMax,
        manualWeight = manualWeight,
        extra = decodeExtra(extra),
        note = note,
        speedKmh = speedKmh,
        incline = incline,
    )
}
