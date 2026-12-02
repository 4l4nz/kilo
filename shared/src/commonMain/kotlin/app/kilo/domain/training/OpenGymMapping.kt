package app.kilo.domain.training

/** Turns openGym's planned exercises and session targets into Kilo's (pure, for tests). */
object OpenGymMapping {
    /** openGym's mode rule: an explicit one, else cardio for a cardio exercise, else reps. */
    fun mode(hint: LogMode?, bodyPart: String?): LogMode = hint ?: if (bodyPart == "cardio") LogMode.CARDIO else LogMode.REPS

    /**
     * A routine slot. Kilo keeps reps as a range (repsMin..repsMax), seconds and minutes in
     * repsMin, and states the mode only where it differs from what the exercise logs naturally.
     */
    fun routineExercise(slot: OgSlot, exerciseId: String, mode: LogMode, natural: LogMode, routineId: Long = 0): RoutineExercise {
        val config = slot.config.copy(mode = if (mode != natural && mode != LogMode.CARDIO) mode else null)
        return when (mode) {
            LogMode.REPS -> RoutineExercise(
                id = 0, routineId = routineId, position = 0, exerciseId = exerciseId,
                sets = slot.sets, warmups = slot.warmups,
                repsMin = slot.repsMin, repsMax = slot.reps ?: 10, failure = false,
                weightKg = slot.weightKg, restSec = slot.restSec, progression = slot.policy, config = config,
            )
            LogMode.TIME -> RoutineExercise(
                id = 0, routineId = routineId, position = 0, exerciseId = exerciseId,
                sets = slot.sets, warmups = slot.warmups, repsMin = slot.sec ?: Slot.DEFAULT_SEC, repsMax = null, failure = false,
                weightKg = slot.weightKg, restSec = slot.restSec, progression = slot.policy, config = config,
            )
            LogMode.CARDIO -> RoutineExercise(
                id = 0, routineId = routineId, position = 0, exerciseId = exerciseId,
                sets = slot.sets, warmups = 0, repsMin = slot.minutes ?: Slot.DEFAULT_MINUTES, repsMax = null, failure = false,
                weightKg = null, restSec = slot.restSec, progression = ProgressionPolicy.OFF,
                config = config.copy(speedKmh = slot.speedKmh ?: config.speedKmh ?: Slot.DEFAULT_SPEED),
            )
        }
    }

    /** What a logged session was built with, so progression reads it the way openGym did. */
    fun entryTarget(entry: OgEntry, mode: LogMode, bodyweight: Boolean, routineId: Long?): EntryTarget? {
        val t = entry.target ?: return null
        val c = t.config
        return EntryTarget(
            mode = mode,
            sets = t.sets,
            reps = t.reps.takeIf { mode == LogMode.REPS },
            repsMin = t.repsMin.takeIf { mode == LogMode.REPS },
            sec = t.sec.takeIf { mode == LogMode.TIME },
            minutes = t.minutes.takeIf { mode == LogMode.CARDIO },
            speedKmh = t.speedKmh.takeIf { mode == LogMode.CARDIO },
            weight = t.weightKg,
            setsMax = c.setsMax,
            rowReps = entry.rowReps,
            backoffStep = entry.backoffStep,
            perSide = c.perSide,
            bodyweight = c.bodyweight ?: bodyweight,
            assisted = c.assisted ?: false,
            lastToFailure = c.lastToFailure,
            dbLoad = entry.dbLoad ?: c.dbLoad,
            warmupRestSec = c.warmupRestSec,
            pyramid = c.pyramid,
            pyramidRest = c.pyramidRest,
            intensifier = c.intensifier,
            inc = c.inc,
            supersetName = entry.supersetName,
            supersetRest = entry.supersetRest,
            routineId = routineId,
            planned = entry.planned,
            policy = t.policy.takeIf { it != ProgressionPolicy.ROUTINE },
        )
    }

    /** The record type a custom exercise logs with. */
    fun customType(c: OgCustom): RecordType = when {
        c.bodyPart == "cardio" || c.modeHint == LogMode.CARDIO -> RecordType.DISTANCE
        c.modeHint == LogMode.TIME -> RecordType.DURATION
        ExerciseKinds.isBodyweightEq(c.equipment) -> RecordType.REPS
        else -> RecordType.WEIGHT_REPS
    }
}
