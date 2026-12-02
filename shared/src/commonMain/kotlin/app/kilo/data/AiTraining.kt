package app.kilo.data

import app.kilo.i18n.tr
import app.kilo.data.db.WorkoutEntity
import app.kilo.data.db.WorkoutExerciseEntity
import app.kilo.data.db.WorkoutSetEntity
import app.kilo.domain.training.Exercise
import app.kilo.domain.training.ExerciseConfig
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.ProgressionPolicy
import app.kilo.domain.training.RecordType
import app.kilo.domain.training.RoutineExercise
import app.kilo.domain.training.ScheduleMode
import app.kilo.domain.training.SetType
import app.kilo.domain.training.WorkoutMath
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toInstant
import kotlin.math.roundToInt

/** Writes the training records the AI proposed once the user confirms them, and takes them back on undo. */
class AiTraining(
    private val exercises: ExerciseRepository,
    private val workouts: WorkoutRepository,
    private val programs: ProgramRepository,
    private val body: BodyRepository,
    private val profiles: ProfileRepository,
    private val clock: AppClock,
) {
    /** The library exercise a spoken name means: an exact name first, then the best search hit. */
    suspend fun resolve(name: String): Exercise? {
        exercises.ensureSeeded()
        val q = name.trim()
        if (q.isEmpty()) return null
        val all = exercises.all.first()
        all.firstOrNull { it.nameZh == q || it.nameEn.equals(q, ignoreCase = true) }?.let { return it }
        val hit = ExerciseSearch.filter(all, q, null, null, exercises.recentIds(), limit = 1).firstOrNull() ?: return null
        val score = ExerciseSearch.matchScore(hit, q.lowercase().replace(" ", "")) ?: return null
        return hit.takeIf { score <= 1 || score == 4 }
    }

    suspend fun resolveId(id: String): Exercise? = exercises.get(id)

    private suspend fun idFor(name: String, known: String?, type: RecordType): String =
        known?.takeIf { exercises.get(it) != null } ?: resolve(name)?.id ?: exercises.createCustom(name, "", "", type).id

    private fun typeOf(sets: List<WorkoutSetPayload>): RecordType = when {
        sets.any { it.minutes != null } -> RecordType.DISTANCE
        sets.any { it.sec != null && it.reps == null } -> RecordType.DURATION
        sets.none { (it.kg ?: 0.0) > 0 } -> RecordType.REPS
        else -> RecordType.WEIGHT_REPS
    }

    suspend fun recordWorkout(p: WorkoutPayload): Long {
        val day = LocalDate.fromEpochDays(p.epochDay)
        val minute = (p.startMinute ?: (18 * 60)).coerceIn(0, 24 * 60 - 1)
        val start = LocalDateTime(day, LocalTime(minute / 60, minute % 60)).toInstant(clock.zone).toEpochMilliseconds()
        val minutes = p.minutes.coerceIn(5, 300)
        val kg = body.latest.first()?.weightKg ?: profiles.goal.first()?.startWeightKg ?: 70.0
        val workoutId = workouts.insertWorkout(
            WorkoutEntity(
                id = 0, routineId = null, programId = null, name = p.name.ifBlank { tr("训练", "Workout") }, focus = "",
                startedAt = start, endedAt = start + minutes * 60_000L, kcal = WorkoutMath.kcal(kg, minutes.toDouble()),
                feel = null, note = null, state = WorkoutRepository.STATE_DONE,
            ),
        )
        p.exercises.forEachIndexed { pos, e ->
            val id = idFor(e.name, e.exerciseId, typeOf(e.sets))
            val mode = exercises.get(id)?.recordType?.mode ?: LogMode.REPS
            val itemId = workouts.insertItem(WorkoutExerciseEntity(0, workoutId, pos, id, null, 0, null))
            workouts.insertSets(
                e.sets.mapIndexed { i, s ->
                    WorkoutSetEntity(
                        id = 0, workoutExerciseId = itemId, position = i, type = SetType.WORKING.name,
                        weightKg = s.kg?.takeIf { it > 0 }, reps = s.reps,
                        durationSec = s.sec ?: s.minutes?.let { (it * 60).roundToInt() },
                        distanceM = null, rpe = null, done = true, doneAt = start + (i + 1) * 60_000L,
                        targetWeightKg = null, targetReps = null,
                        targetSec = if (mode == LogMode.TIME) s.sec else null,
                    )
                },
            )
        }
        return workoutId
    }

    suspend fun deleteWorkout(id: Long) = workouts.deleteWorkout(id)

    /** Creates the plan and makes it current; returns its id and the plan that was current before. */
    suspend fun createPlan(p: PlanPayload): Pair<Long, Long?> {
        val previous = programs.activeNow()?.id
        val rule = runCatching { ProgressionPolicy.valueOf(p.progression.uppercase()) }.getOrDefault(ProgressionPolicy.DOUBLE)
            .takeIf { it in ProgressionPolicy.forMode(LogMode.REPS) } ?: ProgressionPolicy.DOUBLE
        val routines = p.routines.mapIndexed { index, r ->
            ProgramRepository.ImportRoutine(
                key = index.toString(),
                name = r.name.ifBlank { tr("训练日 ${index + 1}", "Day ${index + 1}") },
                progression = rule,
                deload = false,
                exercises = r.exercises.map { e ->
                    val type = when {
                        e.sec != null && e.repsMax == null && e.repsMin == null -> RecordType.DURATION
                        else -> RecordType.WEIGHT_REPS
                    }
                    val id = idFor(e.name, e.exerciseId, type)
                    val mode = exercises.get(id)?.recordType?.mode ?: LogMode.REPS
                    val top = e.repsMax ?: e.repsMin ?: 10
                    RoutineExercise(
                        id = 0, routineId = 0, position = 0, exerciseId = id,
                        sets = e.sets.coerceIn(1, 10), warmups = 0,
                        repsMin = when (mode) {
                            LogMode.REPS -> e.repsMin?.takeIf { it < top }
                            LogMode.TIME -> e.sec ?: 45
                            LogMode.CARDIO -> ((e.sec ?: 1200) / 60).coerceAtLeast(1)
                        },
                        repsMax = if (mode == LogMode.REPS) top else null,
                        failure = false, weightKg = e.weightKg?.takeIf { it > 0 },
                        restSec = e.restSec.coerceIn(0, 600),
                        progression = if (mode == LogMode.CARDIO) ProgressionPolicy.OFF else ProgressionPolicy.ROUTINE,
                        config = ExerciseConfig(),
                    )
                },
            )
        }
        val week = p.mode.uppercase() == "WEEK"
        val imported = programs.importProgram(
            name = p.name.ifBlank { tr("AI 计划", "AI plan") },
            mode = if (week) ScheduleMode.WEEK else ScheduleMode.ROTATION,
            perWeek = p.perWeek.coerceIn(1, 7),
            routines = routines,
            days = if (week) p.days.filterKeys { it in 1..7 }.filterValues { it in routines.indices }.mapValues { it.value.toString() } else emptyMap(),
            activate = true,
        )
        return imported.programId to previous
    }

    /** Takes a confirmed plan back and makes the earlier plan current again. */
    suspend fun removePlan(id: Long, previous: Long?) {
        programs.deleteProgram(id)
        previous?.let { programs.activate(it) }
    }
}
