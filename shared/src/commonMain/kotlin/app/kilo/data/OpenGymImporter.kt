package app.kilo.data

import app.kilo.i18n.tr
import app.kilo.data.db.WorkoutEntity
import app.kilo.data.db.WorkoutExerciseEntity
import app.kilo.data.db.WorkoutSetEntity
import app.kilo.domain.training.EquipmentGroup
import app.kilo.domain.training.ExerciseKinds
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.OgBackup
import app.kilo.domain.training.OgSet
import app.kilo.domain.training.OpenGymBackup
import app.kilo.domain.training.OpenGymMapping
import app.kilo.domain.training.RecordType
import app.kilo.domain.training.ScheduleMode
import app.kilo.domain.training.SetExtra
import app.kilo.domain.training.WorkoutMath
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes

/** What a backup holds and what an import would add. */
data class OpenGymPreview(
    val backup: OgBackup,
    val newWorkouts: Int,
    val knownWorkouts: Int,
    val routines: Int,
    val customExercises: Int,
    val newWeighIns: Int,
    val firstDay: LocalDate?,
    val lastDay: LocalDate?,
    val planImported: Boolean,
)

data class OpenGymOptions(val plan: Boolean, val activatePlan: Boolean, val settings: Boolean)

data class OpenGymResult(val workouts: Int, val weighIns: Int, val routines: Int, val customExercises: Int, val unknownExercises: Int)

/**
 * Brings an openGym backup into Kilo (PRD ST-07): custom exercises, the plan and its schedule,
 * every logged workout with its targets (so progression continues where openGym left off),
 * weigh-ins, day notes and the training settings. Safe to run again: workouts and weigh-ins
 * already imported are skipped.
 */
class OpenGymImporter(
    private val exercises: ExerciseRepository,
    private val programs: ProgramRepository,
    private val workouts: WorkoutRepository,
    private val body: BodyRepository,
    private val profiles: ProfileRepository,
    private val trainingSettings: TrainingSettingsRepository,
    private val clock: AppClock,
) {
    fun parse(text: String): OgBackup = OpenGymBackup.parse(text)

    suspend fun preview(backup: OgBackup): OpenGymPreview {
        val known = backup.workouts.count { body.isMarked(WORKOUT_MARK, it.key) }
        val weighIns = backup.weighIns.count { !body.hasImported(app.kilo.data.MeasurementSource.OPENGYM, it.key) }
        val days = backup.workouts.mapNotNull { it.day ?: it.start?.let { s -> clock.localDateOf(Instant.fromEpochMilliseconds(s)) } }
        return OpenGymPreview(
            backup = backup,
            newWorkouts = backup.workouts.size - known,
            knownWorkouts = known,
            routines = backup.routines.size,
            customExercises = backup.customs.size,
            newWeighIns = weighIns,
            firstDay = days.minOrNull(),
            lastDay = days.maxOrNull(),
            planImported = backup.routines.isNotEmpty() && body.isMarked(PLAN_MARK, planKey(backup)),
        )
    }

    suspend fun import(backup: OgBackup, options: OpenGymOptions): OpenGymResult {
        exercises.ensureSeeded()
        val known = exercises.allIds()
        val aliases = exercises.aliases()
        val customIds = backup.customs.map { it.id }.toSet()
        var unknown = 0

        // Custom exercises keep their own id behind an "og-" prefix, so a second import updates them.
        backup.customs.forEach { c ->
            exercises.upsertCustom(
                id = "og-${c.id}", name = c.name, bodyPart = c.bodyPart, equipment = c.equipment, target = c.target,
                secondary = c.secondary, instructions = c.desc, type = OpenGymMapping.customType(c),
            )
        }
        val created = mutableSetOf<String>()
        suspend fun mapId(id: String): String {
            if (id in customIds) return "og-$id"
            if (id in known) return id
            aliases[id]?.takeIf { it in known }?.let { return it }
            val placeholder = "og-$id"
            if (placeholder !in created && placeholder !in known) {
                exercises.upsertCustom(placeholder, tr("未知动作 $id", "Unknown exercise $id"), "", "", "", emptyList(), null, RecordType.WEIGHT_REPS)
                created += placeholder
                unknown++
            }
            return placeholder
        }
        val ids = (backup.routines.flatMap { r -> r.slots.map { it.exerciseId } } + backup.workouts.flatMap { w -> w.entries.map { it.exerciseId } } +
            backup.settings.favourites + backup.settings.exerciseNotes.keys + backup.settings.barWeights.keys + backup.settings.loadKinds.keys + backup.settings.dbLoads.keys)
            .distinct().associateWith { mapId(it) }
        val byId = exercises.byIds(ids.values.toSet())

        // The plan.
        var imported: ProgramRepository.ImportedProgram? = null
        if (options.plan && backup.routines.isNotEmpty()) {
            val routines = backup.routines.map { r ->
                ProgramRepository.ImportRoutine(
                    key = r.id,
                    name = r.name,
                    progression = r.policy,
                    deload = r.deload,
                    exercises = r.slots.map { s ->
                        val id = ids.getValue(s.exerciseId)
                        val ex = byId[id]
                        OpenGymMapping.routineExercise(s, id, OpenGymMapping.mode(s.modeHint, ex?.bodyPart), ex?.recordType?.mode ?: LogMode.REPS)
                    },
                )
            }
            val rotation = backup.rotation
            val ordered = if (rotation != null) rotation.mapNotNull { k -> routines.firstOrNull { it.key == k } } + routines.filter { it.key !in rotation } else routines
            val perWeek = if (rotation != null) sessionsPerWeek(backup) else backup.week.size
            imported = programs.importProgram(
                name = backup.rotationLabel?.takeIf { it.isNotBlank() } ?: tr("openGym 计划", "openGym plan"),
                mode = if (rotation != null) ScheduleMode.ROTATION else ScheduleMode.WEEK,
                perWeek = perWeek.coerceIn(1, 7),
                routines = ordered,
                days = if (rotation != null) emptyMap() else backup.week,
                activate = options.activatePlan,
            )
            body.markImported(PLAN_MARK, planKey(backup))
            backup.dayPlans.forEach { (day, value) ->
                if (value == "rest") programs.setDayOverride(day.toEpochDays(), null, true)
                else imported.routineIds[value]?.let { programs.setDayOverride(day.toEpochDays(), it, false) }
            }
        }
        backup.dayNotes.forEach { (day, note) -> programs.setDayNote(day.toEpochDays(), note) }

        // Workouts, oldest first.
        val fallbackKg = body.latest.first()?.weightKg ?: profiles.goal.first()?.startWeightKg ?: 70.0
        var added = 0
        val sorted = backup.workouts.sortedBy { it.start ?: it.day?.let { d -> clock.startOf(d).toEpochMilliseconds() } ?: 0L }
        for (w in sorted) {
            if (body.isMarked(WORKOUT_MARK, w.key)) continue
            val start = w.start ?: LocalDateTime(w.day!!, LocalTime(18, 0)).toInstant(clock.zone).toEpochMilliseconds()
            val end = w.end?.takeIf { it > start } ?: (start + 45.minutes.inWholeMilliseconds)
            val routineId = w.routineId?.let { imported?.routineIds?.get(it) }
            val minutes = (end - start) / 60_000.0
            val workoutId = workouts.insertWorkout(
                WorkoutEntity(
                    id = 0,
                    routineId = routineId,
                    programId = routineId?.let { imported?.programId },
                    name = w.name ?: backup.routines.firstOrNull { it.id == w.routineId }?.name ?: tr("训练", "Workout"),
                    focus = "",
                    startedAt = start,
                    endedAt = end,
                    kcal = WorkoutMath.kcal(w.bodyweightKg ?: fallbackKg, minutes),
                    feel = null,
                    note = w.note,
                    state = WorkoutRepository.STATE_DONE,
                    noProg = w.noProg,
                ),
            )
            w.entries.forEachIndexed { pos, e ->
                val id = ids.getValue(e.exerciseId)
                val ex = byId[id]
                val mode = OpenGymMapping.mode(e.target?.modeHint ?: guessMode(e.sets), ex?.bodyPart)
                val bw = e.target?.config?.bodyweight ?: (ex?.let { ExerciseKinds.isBodyweightEq(it.equipment) } ?: false)
                val rid = (e.routineId ?: w.routineId)?.let { imported?.routineIds?.get(it) }
                val target = OpenGymMapping.entryTarget(e, mode, bw, rid)
                val slotId = (e.routineId ?: w.routineId)?.let { imported?.slotIds?.get(it to id) }
                val itemId = workouts.insertItem(
                    WorkoutExerciseEntity(
                        0, workoutId, pos, id, slotId, e.target?.restSec ?: 0, e.note,
                        target = target?.let(::encodeTarget) ?: "{}",
                        noProg = e.noProg,
                        notePin = e.notePin,
                        supersetGroup = e.superset?.let { "og:$it" },
                    ),
                )
                workouts.insertSets(e.sets.mapIndexed { i, s -> s.toEntity(itemId, i, mode, target?.weight, target?.reps) })
            }
            body.markImported(WORKOUT_MARK, w.key)
            added++
        }

        // Weigh-ins, with a same-day body fat reading folded in.
        var weighIns = 0
        backup.weighIns.forEach { b ->
            val day = b.day ?: b.at?.let { clock.localDateOf(Instant.fromEpochMilliseconds(it)) }
            val at = b.at?.let(Instant::fromEpochMilliseconds) ?: LocalDateTime(day!!, LocalTime(8, 0)).toInstant(clock.zone)
            if (body.addImported(MeasurementSource.OPENGYM, b.key, at, b.kg, day?.let { backup.bodyFat[it] })) weighIns++
        }

        if (options.settings) importSettings(backup, ids)

        return OpenGymResult(added, weighIns, if (options.plan) backup.routines.size else 0, backup.customs.size, unknown)
    }

    private suspend fun importSettings(backup: OgBackup, ids: Map<String, String>) {
        val s = backup.settings
        fun <V> remap(m: Map<String, V>) = m.mapKeys { (k, _) -> ids[k] ?: k }
        trainingSettings.update { cur ->
            cur.copy(
                defaultRestSec = s.restSec ?: cur.defaultRestSec,
                restPauseSec = s.restPauseSec ?: cur.restPauseSec,
                effort = s.effort ?: cur.effort,
                startFromLast = s.startFromLast ?: cur.startFromLast,
                sound = s.sound ?: cur.sound,
                flash = s.flash ?: cur.flash,
                keepTimingAfterTarget = s.keepTiming ?: cur.keepTimingAfterTarget,
                collapseDone = s.collapseDone ?: cur.collapseDone,
                plates = s.plates.ifEmpty { cur.plates },
                dumbbells = s.dumbbells.ifEmpty { cur.dumbbells },
                barWeights = cur.barWeights + remap(s.barWeights),
                loadKinds = cur.loadKinds + remap(s.loadKinds),
                dbLoads = cur.dbLoads + remap(s.dbLoads),
                favourites = (cur.favourites + s.favourites.map { ids[it] ?: it }).distinct(),
                exerciseNotes = remap(s.exerciseNotes) + cur.exerciseNotes,
                myEquipment = s.equipment.ifEmpty { cur.myEquipment }.filter { it != EquipmentGroup.OTHER }.toSet(),
            )
        }
    }

    /** Sessions a week over the last four weeks of history, for a rotation plan. */
    private fun sessionsPerWeek(backup: OgBackup): Int {
        val last = backup.workouts.mapNotNull { it.day }.maxOrNull() ?: return 3
        val from = last.minus(28, DateTimeUnit.DAY)
        val n = backup.workouts.count { (it.day ?: return@count false) > from }
        return if (n == 0) 3 else (n / 4.0).roundToInt().coerceIn(1, 7)
    }

    /** A session saved without a target: the rows say how it was logged. */
    private fun guessMode(sets: List<OgSet>): LogMode? = when {
        sets.any { it.speedKmh != null } -> LogMode.CARDIO
        sets.any { it.sec != null && it.reps == null } -> LogMode.TIME
        else -> null
    }

    private fun planKey(b: OgBackup) = b.routines.joinToString(",") { it.id }

    private fun OgSet.toEntity(itemId: Long, position: Int, mode: LogMode, targetWeight: Double?, targetReps: Int?) = WorkoutSetEntity(
        id = 0,
        workoutExerciseId = itemId,
        position = position,
        type = type.name,
        weightKg = weightKg?.takeIf { mode != LogMode.CARDIO },
        reps = reps.takeIf { mode == LogMode.REPS },
        durationSec = sec.takeIf { mode != LogMode.REPS },
        distanceM = null,
        rpe = rpe,
        done = done,
        doneAt = doneAt,
        targetWeightKg = if (warmup) null else targetWeight,
        targetReps = if (warmup || mode != LogMode.REPS) null else targetReps,
        side = side?.name,
        rir = rir,
        failure = failure,
        isMax = isMax,
        extra = encodeExtra(SetExtra(drops, clusters)),
        note = note,
        speedKmh = speedKmh,
        incline = incline,
        targetSec = if (mode == LogMode.TIME) sec else null,
    )

    companion object {
        const val WORKOUT_MARK = "opengym.workout"
        const val PLAN_MARK = "opengym.plan"
    }
}
