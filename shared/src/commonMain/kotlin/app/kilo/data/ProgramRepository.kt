package app.kilo.data

import app.kilo.i18n.tr
import app.kilo.data.db.DayPlanEntity
import app.kilo.data.db.ProgramDao
import app.kilo.data.db.ProgramDayEntity
import app.kilo.data.db.ProgramEntity
import app.kilo.data.db.RoutineEntity
import app.kilo.data.db.RoutineExerciseEntity
import app.kilo.domain.training.DayPlan
import app.kilo.domain.training.Exercise
import app.kilo.domain.training.ExerciseConfig
import app.kilo.domain.training.ExerciseKinds
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.Program
import app.kilo.domain.training.ProgramTemplate
import app.kilo.domain.training.ProgressionPolicy
import app.kilo.domain.training.Routine
import app.kilo.domain.training.RoutineExercise
import app.kilo.domain.training.ScheduleMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/** JSON for the training columns: unknown keys tolerated, defaults left out so a plain slot stays `{}`. */
internal val TrainingJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
}

internal fun decodeConfig(s: String?): ExerciseConfig =
    s?.takeIf { it.isNotBlank() }?.let { runCatching { TrainingJson.decodeFromString<ExerciseConfig>(it) }.getOrNull() } ?: ExerciseConfig()

internal fun encodeConfig(c: ExerciseConfig): String = TrainingJson.encodeToString(c)

/** Plans: the active program, its training days and their exercises (PRD WO-03/04/06). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProgramRepository(
    private val dao: ProgramDao,
    private val clock: AppClock,
) {
    val active: Flow<Program?> = dao.observeActive().flatMapLatest { p ->
        if (p == null) {
            flowOf(null)
        } else {
            combine(dao.observeRoutines(p.id), dao.observeProgramExercises(p.id), dao.observeDays(p.id)) { routines, items, days ->
                assemble(p, routines, items, days)
            }
        }
    }

    suspend fun activeNow(): Program? = active.first()

    suspend fun routine(id: Long): Routine? {
        val r = dao.routine(id) ?: return null
        return r.toModel(dao.routineExercises(id))
    }

    suspend fun routineExercise(id: Long): RoutineExercise? = dao.routineExercise(id)?.toModel()

    suspend fun createFromTemplate(template: ProgramTemplate): Long {
        dao.deactivateAll()
        val programId = dao.insert(ProgramEntity(0, template.name, template.mode.name, template.perWeek, true, clock.now().toEpochMilliseconds()))
        val routineIds = template.routines.mapIndexed { index, r ->
            val id = dao.insertRoutine(RoutineEntity(0, programId, r.name, r.focus, index, progression = template.progression.name))
            dao.insertRoutineExercises(
                r.exercises.mapIndexed { pos, e ->
                    RoutineExerciseEntity(0, id, pos, e.exerciseId, e.sets, e.warmups, e.repsMin, e.repsMax, e.failure, null, e.restSec, e.progression.name, encodeConfig(e.config))
                },
            )
            id
        }
        template.days.forEach { (weekday, index) -> dao.upsertDay(ProgramDayEntity(programId, weekday, routineIds[index])) }
        return programId
    }

    /** A training day brought in from elsewhere (an openGym backup), keyed by its old id. */
    data class ImportRoutine(val key: String, val name: String, val progression: ProgressionPolicy, val deload: Boolean, val exercises: List<RoutineExercise>)

    /** Old routine key → new routine id, and (old routine key, exercise id) → the slot's id. */
    data class ImportedProgram(val programId: Long, val routineIds: Map<String, Long>, val slotIds: Map<Pair<String, String>, Long>)

    suspend fun importProgram(name: String, mode: ScheduleMode, perWeek: Int, routines: List<ImportRoutine>, days: Map<Int, String>, activate: Boolean): ImportedProgram {
        if (activate) dao.deactivateAll()
        val programId = dao.insert(ProgramEntity(0, name, mode.name, perWeek.coerceIn(1, 7), activate, clock.now().toEpochMilliseconds()))
        val routineIds = mutableMapOf<String, Long>()
        val slotIds = mutableMapOf<Pair<String, String>, Long>()
        routines.forEachIndexed { index, r ->
            val id = dao.insertRoutine(RoutineEntity(0, programId, r.name, "", index, progression = r.progression.name, deload = r.deload))
            routineIds[r.key] = id
            r.exercises.forEachIndexed { pos, e ->
                val slotId = dao.insertRoutineExercise(e.copy(id = 0, routineId = id, position = pos).toEntity())
                slotIds.putIfAbsent(r.key to e.exerciseId, slotId)
            }
        }
        days.forEach { (weekday, key) -> routineIds[key]?.let { dao.upsertDay(ProgramDayEntity(programId, weekday, it)) } }
        return ImportedProgram(programId, routineIds, slotIds)
    }

    suspend fun createBlank(name: String): Long {
        dao.deactivateAll()
        val programId = dao.insert(ProgramEntity(0, name, ScheduleMode.ROTATION.name, 3, true, clock.now().toEpochMilliseconds()))
        dao.insertRoutine(RoutineEntity(0, programId, "A", "", 0))
        return programId
    }

    suspend fun rename(program: Program, name: String) = update(program) { it.copy(name = name.trim().ifEmpty { it.name }) }

    suspend fun setMode(program: Program, mode: ScheduleMode) = update(program) { it.copy(mode = mode.name) }

    suspend fun setPerWeek(program: Program, perWeek: Int) = update(program) { it.copy(perWeek = perWeek.coerceIn(1, 7)) }

    private suspend fun update(program: Program, change: (ProgramEntity) -> ProgramEntity) {
        val entity = dao.get(program.id) ?: return
        dao.update(change(entity))
    }

    suspend fun setDay(programId: Long, weekday: Int, routineId: Long?) {
        if (routineId == null) dao.deleteDay(programId, weekday) else dao.upsertDay(ProgramDayEntity(programId, weekday, routineId))
    }

    suspend fun deleteProgram(id: Long) = dao.deleteProgram(id)

    /** Makes [id] the active plan. */
    suspend fun activate(id: Long) {
        val p = dao.get(id) ?: return
        dao.deactivateAll()
        dao.update(p.copy(active = true))
    }

    suspend fun addRoutine(program: Program, name: String): Long =
        dao.insertRoutine(RoutineEntity(0, program.id, name.trim().ifEmpty { tr("新训练日", "New training day") }, "", (program.routines.maxOfOrNull { it.position } ?: -1) + 1))

    suspend fun updateRoutine(routine: Routine, name: String, focus: String) {
        val entity = dao.routine(routine.id) ?: return
        dao.updateRoutine(entity.copy(name = name.trim().ifEmpty { entity.name }, focus = focus.trim()))
    }

    suspend fun setRoutineProgression(routineId: Long, policy: ProgressionPolicy) {
        val entity = dao.routine(routineId) ?: return
        dao.updateRoutine(entity.copy(progression = policy.name))
    }

    suspend fun setRoutineDeload(routineId: Long, deload: Boolean) {
        val entity = dao.routine(routineId) ?: return
        dao.updateRoutine(entity.copy(deload = deload))
    }

    /** A copy of a training day within the same plan, e.g. a lighter variant. */
    suspend fun duplicateRoutine(routineId: Long): Long? {
        val r = dao.routine(routineId) ?: return null
        val all = dao.routines(r.programId)
        val id = dao.insertRoutine(r.copy(id = 0, name = r.name + tr(" 副本", " copy"), position = (all.maxOfOrNull { it.position } ?: -1) + 1))
        dao.insertRoutineExercises(dao.routineExercises(routineId).map { it.copy(id = 0, routineId = id) })
        return id
    }

    suspend fun deleteRoutine(id: Long) = dao.deleteRoutine(id)

    suspend fun moveRoutine(program: Program, routineId: Long, up: Boolean) {
        val list = dao.routines(program.id).toMutableList()
        val i = list.indexOfFirst { it.id == routineId }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        dao.updateRoutines(list.mapIndexed { index, r -> r.copy(position = index) })
    }

    /** Adds an exercise with openGym's defaults for how it is logged (defaultConfig); it follows the day's rule. */
    suspend fun addExercise(routineId: Long, exercise: Exercise): Long {
        val position = (dao.routineExercises(routineId).maxOfOrNull { it.position } ?: -1) + 1
        val bw = ExerciseKinds.isBodyweightEq(exercise.equipment)
        val item = when (exercise.recordType.mode) {
            LogMode.REPS -> RoutineExerciseEntity(0, routineId, position, exercise.id, 3, 0, null, 10, false, null, 0, ProgressionPolicy.ROUTINE.name)
            // Time: repsMin holds the target seconds. Cardio: repsMin holds the minutes.
            LogMode.TIME -> RoutineExerciseEntity(0, routineId, position, exercise.id, 3, 0, 45, null, false, null, 0, ProgressionPolicy.ROUTINE.name)
            LogMode.CARDIO -> RoutineExerciseEntity(0, routineId, position, exercise.id, 1, 0, 20, null, false, null, 0, ProgressionPolicy.OFF.name, encodeConfig(ExerciseConfig(speedKmh = 8.0)))
        }
        return dao.insertRoutineExercise(if (bw && item.repsMax != null) item.copy(config = encodeConfig(ExerciseConfig(bodyweight = true))) else item)
    }

    suspend fun updateExercise(item: RoutineExercise) = dao.updateRoutineExercise(item.toEntity())

    /** Another exercise in the slot, its sets, reps, rule and note kept (openGym routine Replace). */
    suspend fun replaceExercise(itemId: Long, exerciseId: String) {
        val e = dao.routineExercise(itemId) ?: return
        dao.updateRoutineExercise(e.copy(exerciseId = exerciseId))
    }

    suspend fun deleteExercise(id: Long) {
        val e = dao.routineExercise(id) ?: return
        dao.deleteRoutineExercise(id)
        cleanSupersets(e.routineId)
    }

    /** Drag-to-reorder: the exercise at [from] lands at [to]. */
    suspend fun reorderExercise(routineId: Long, from: Int, to: Int) {
        val list = dao.routineExercises(routineId).toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        list.add(to, list.removeAt(from))
        dao.updateRoutineExercises(list.mapIndexed { index, e -> e.copy(position = index) })
        cleanSupersets(routineId)
    }

    suspend fun moveExercise(routineId: Long, itemId: Long, up: Boolean) {
        val list = dao.routineExercises(routineId).toMutableList()
        val i = list.indexOfFirst { it.id == itemId }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        dao.updateRoutineExercises(list.mapIndexed { index, e -> e.copy(position = index) })
        cleanSupersets(routineId)
    }

    /** Joins a slot with the next one into a superset, or adds it to the next one's group. */
    suspend fun pairWithNext(routineId: Long, itemId: Long) {
        val list = dao.routineExercises(routineId)
        val i = list.indexOfFirst { it.id == itemId }
        val a = list.getOrNull(i) ?: return
        val b = list.getOrNull(i + 1) ?: return
        val ca = decodeConfig(a.config)
        val cb = decodeConfig(b.config)
        val group = ca.superset ?: cb.superset ?: "s" + clock.now().toEpochMilliseconds().toString(36)
        val oldB = cb.superset
        dao.updateRoutineExercises(
            list.map { e ->
                val c = decodeConfig(e.config)
                when {
                    e.id == a.id || e.id == b.id || (oldB != null && c.superset == oldB) -> e.copy(config = encodeConfig(c.copy(superset = group)))
                    else -> e
                }
            },
        )
    }

    suspend fun unpair(routineId: Long, itemId: Long) {
        val e = dao.routineExercise(itemId) ?: return
        val c = decodeConfig(e.config)
        dao.updateRoutineExercise(e.copy(config = encodeConfig(c.copy(superset = null, supersetName = null, supersetRest = null))))
        cleanSupersets(routineId)
    }

    suspend fun setSupersetMeta(routineId: Long, group: String, name: String, restSec: Int) {
        dao.updateRoutineExercises(
            dao.routineExercises(routineId).map { e ->
                val c = decodeConfig(e.config)
                if (c.superset == group) e.copy(config = encodeConfig(c.copy(supersetName = name.trim().take(40).ifEmpty { null }, supersetRest = restSec.takeIf { it > 0 }))) else e
            },
        )
    }

    /** Drops group ids that no longer have an adjacent partner. */
    private suspend fun cleanSupersets(routineId: Long) {
        val list = dao.routineExercises(routineId)
        val groups = list.map { decodeConfig(it.config).superset }
        val changed = list.mapIndexedNotNull { i, e ->
            val g = groups[i] ?: return@mapIndexedNotNull null
            if (groups.getOrNull(i - 1) == g || groups.getOrNull(i + 1) == g) null
            else e.copy(config = encodeConfig(decodeConfig(e.config).copy(superset = null, supersetName = null, supersetRest = null)))
        }
        if (changed.isNotEmpty()) dao.updateRoutineExercises(changed)
    }

    // ----- Day plans -----

    fun dayPlans(fromDay: Int, toDay: Int): Flow<Map<Int, DayPlan>> =
        dao.observeDayPlans(fromDay, toDay).map { list -> list.associate { it.epochDay to DayPlan(it.epochDay, it.routineId, it.rest, it.note) } }

    suspend fun dayPlan(day: Int): DayPlan? = dao.dayPlan(day)?.let { DayPlan(it.epochDay, it.routineId, it.rest, it.note) }

    /** Moves a session onto a date (or rests it) without touching the weekly plan. */
    suspend fun setDayOverride(day: Int, routineId: Long?, rest: Boolean) {
        val note = dao.dayPlan(day)?.note
        if (routineId == null && !rest && note == null) dao.deleteDayPlan(day) else dao.upsertDayPlan(DayPlanEntity(day, routineId, rest, note))
    }

    suspend fun setDayNote(day: Int, note: String) {
        val cur = dao.dayPlan(day)
        val text = note.trim().take(500).ifEmpty { null }
        if (text == null && cur?.routineId == null && cur?.rest != true) dao.deleteDayPlan(day)
        else dao.upsertDayPlan(DayPlanEntity(day, cur?.routineId, cur?.rest ?: false, text))
    }

    private fun assemble(p: ProgramEntity, routines: List<RoutineEntity>, items: List<RoutineExerciseEntity>, days: List<ProgramDayEntity>): Program {
        val byRoutine = items.groupBy { it.routineId }
        return Program(
            id = p.id,
            name = p.name,
            mode = runCatching { ScheduleMode.valueOf(p.mode) }.getOrDefault(ScheduleMode.ROTATION),
            perWeek = p.perWeek,
            routines = routines.map { it.toModel(byRoutine[it.id].orEmpty()) },
            days = days.associate { it.weekday to it.routineId },
        )
    }
}

private fun RoutineEntity.toModel(items: List<RoutineExerciseEntity>) = Routine(
    id, programId, name, focus, position, items.sortedBy { it.position }.map { it.toModel() },
    progression = runCatching { ProgressionPolicy.valueOf(progression) }.getOrDefault(ProgressionPolicy.LINEAR).takeIf { it != ProgressionPolicy.ROUTINE } ?: ProgressionPolicy.LINEAR,
    deload = deload,
)

private fun RoutineExerciseEntity.toModel() = RoutineExercise(
    id = id,
    routineId = routineId,
    position = position,
    exerciseId = exerciseId,
    sets = sets,
    warmups = warmups,
    repsMin = repsMin,
    repsMax = repsMax,
    failure = failure,
    weightKg = weightKg,
    restSec = restSec,
    progression = runCatching { ProgressionPolicy.valueOf(progression) }.getOrDefault(ProgressionPolicy.ROUTINE),
    config = decodeConfig(config),
)

private fun RoutineExercise.toEntity() = RoutineExerciseEntity(
    id, routineId, position, exerciseId, sets, warmups, repsMin, repsMax, failure, weightKg, restSec, progression.name, encodeConfig(config),
)
