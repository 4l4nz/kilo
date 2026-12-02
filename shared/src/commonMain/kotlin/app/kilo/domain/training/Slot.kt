package app.kilo.domain.training

import kotlinx.serialization.Serializable

/** What a routine's slot asks for, as stamped on every session built from it (openGym plannedOf). */
@Serializable
data class PlanStamp(
    val sets: Int,
    val reps: Int? = null,
    val repsMin: Int? = null,
    val sec: Int? = null,
    val setsMax: Int? = null,
    val weight: Double? = null,
) {
    /** Did the sets or reps change? The weight never decides this on its own. */
    fun samePlan(other: PlanStamp): Boolean =
        sets == other.sets && reps == other.reps && repsMin == other.repsMin && sec == other.sec && setsMax == other.setsMax
}

/**
 * The target a session's exercise was built with (openGym `entry.target` + `planned`): the slot's
 * shape, what the prescription decided and why. Read back by progression, labels and the finish page.
 */
@Serializable
data class EntryTarget(
    val mode: LogMode = LogMode.REPS,
    val sets: Int = 1,
    val reps: Int? = null,
    val repsMin: Int? = null,
    val sec: Int? = null,
    val minutes: Int? = null,
    val speedKmh: Double? = null,
    val weight: Double? = null,
    val setsMax: Int? = null,
    /** Triple progression: each set's own rep aim. */
    val rowReps: List<Int>? = null,
    val backoffStep: Double? = null,
    val perSide: Boolean = false,
    val bodyweight: Boolean = false,
    val assisted: Boolean = false,
    val failureAll: Boolean = false,
    val lastToFailure: Boolean = false,
    val dbLoad: DbLoad? = null,
    val warmupRestSec: Int? = null,
    val pyramid: List<Int>? = null,
    val pyramidRest: List<Int>? = null,
    val intensifier: Intensifier? = null,
    val inc: Double? = null,
    val supersetName: String? = null,
    val supersetRest: Int? = null,
    /** The routine this slot belongs to; progression lines are per routine (openGym #216). */
    val routineId: Long? = null,
    val planned: PlanStamp? = null,
    val policy: ProgressionPolicy? = null,
    val kind: Prescription.Kind? = null,
    val why: String? = null,
    /** Change in weight from last time, e.g. +2.5. */
    val delta: Double? = null,
)

/**
 * A planned exercise resolved against its exercise and routine: the mode it logs in, the rule
 * that progresses it, the step it moves by (openGym `cfg` after policyFor / modeOf / isBw).
 */
data class Slot(
    val exerciseId: String,
    val exercise: Exercise?,
    val routineId: Long?,
    val routineExerciseId: Long?,
    val mode: LogMode,
    val sets: Int,
    /** Rep target: the top of the range. */
    val reps: Int?,
    /** Bottom of the range, only when there is one. */
    val repsMin: Int?,
    val sec: Int?,
    val minutes: Int?,
    val speedKmh: Double?,
    val weight: Double?,
    val warmups: Int,
    val restSec: Int,
    val failureAll: Boolean,
    val policy: ProgressionPolicy,
    val config: ExerciseConfig,
    val bodyweight: Boolean,
    val assisted: Boolean,
    val inc: Double,
    val deloadFactor: Double,
    /** A planned deload day: built from the routine's own weights, out of progression. */
    val deloadDay: Boolean = false,
) {
    val perSide: Boolean get() = config.perSide
    val repStep: Int get() = if (perSide && mode == LogMode.REPS) 2 else 1

    /** Work with no load to enter climbs in reps, then sets, when logged at 0. */
    val climbsReps: Boolean get() = bodyweight || !ExerciseKinds.isLoadedEq(exercise?.equipment.orEmpty()) || assisted

    val pyramid: List<Int>? get() = config.pyramid?.takeIf { it.isNotEmpty() && mode == LogMode.REPS }

    val backoffOn: Boolean
        get() = config.backoff && mode == LogMode.REPS && pyramid == null &&
            config.intensifier?.type != Intensifier.Type.RESTPAUSE && !assisted

    fun planned(): PlanStamp = PlanStamp(
        sets = maxOf(1, sets),
        reps = reps?.takeIf { mode == LogMode.REPS && it > 0 },
        repsMin = repsMin?.takeIf { mode == LogMode.REPS && it > 0 },
        sec = sec?.takeIf { mode == LogMode.TIME && it > 0 },
        setsMax = config.setsMax?.takeIf { mode == LogMode.REPS && it > 0 },
        weight = weight,
    )

    companion object {
        const val DEFAULT_SEC = 45
        const val DEFAULT_MINUTES = 20
        const val DEFAULT_SPEED = 8.0
        const val DEFAULT_SEC_INCREMENT = 5.0

        /** The mode a catalogue exercise logs in unless the slot says otherwise; cardio is never overridden. */
        fun modeOf(ex: Exercise?, config: ExerciseConfig): LogMode {
            val natural = ex?.recordType?.mode ?: LogMode.REPS
            if (natural == LogMode.CARDIO) return LogMode.CARDIO
            return config.mode?.takeIf { it != LogMode.CARDIO } ?: natural
        }

        fun bodyweightOf(ex: Exercise?, config: ExerciseConfig): Boolean =
            config.bodyweight ?: (ex?.let { ExerciseKinds.isBodyweightEq(it.equipment) || it.recordType == RecordType.REPS } ?: false)

        fun policyOf(slot: ProgressionPolicy, routine: ProgressionPolicy?, mode: LogMode, pyramid: Boolean, failureAll: Boolean): ProgressionPolicy {
            if (pyramid || failureAll) return ProgressionPolicy.OFF
            val pick = if (slot == ProgressionPolicy.ROUTINE) routine ?: (if (mode == LogMode.REPS) ProgressionPolicy.LINEAR else ProgressionPolicy.OFF) else slot
            return if (pick in ProgressionPolicy.forMode(mode)) pick else ProgressionPolicy.OFF
        }

        fun of(re: RoutineExercise, ex: Exercise?, routine: Routine?): Slot {
            val cfg = re.config
            val mode = modeOf(ex, cfg)
            val top = re.repsMax ?: re.repsMin
            val pyramid = !cfg.pyramid.isNullOrEmpty() && mode == LogMode.REPS
            val policy = policyOf(re.progression, routine?.progression, mode, pyramid, re.failure)
            val bw = bodyweightOf(ex, cfg)
            val step = cfg.inc?.takeIf { it > 0 } ?: if (mode == LogMode.TIME) DEFAULT_SEC_INCREMENT else ExerciseKinds.increment(ex?.bodyPart.orEmpty())
            return Slot(
                exerciseId = re.exerciseId,
                exercise = ex,
                routineId = re.routineId,
                routineExerciseId = re.id,
                mode = mode,
                sets = if (pyramid) cfg.pyramid!!.size else maxOf(1, re.sets),
                reps = if (mode == LogMode.REPS && !re.failure) top else null,
                repsMin = if (mode == LogMode.REPS && re.repsMax != null && re.repsMin != null && re.repsMin < re.repsMax) re.repsMin else null,
                sec = if (mode == LogMode.TIME) re.repsMin ?: DEFAULT_SEC else null,
                minutes = if (mode == LogMode.CARDIO) re.repsMin ?: DEFAULT_MINUTES else null,
                speedKmh = if (mode == LogMode.CARDIO) cfg.speedKmh ?: DEFAULT_SPEED else null,
                weight = re.weightKg,
                warmups = if (mode == LogMode.CARDIO || cfg.intensifier?.type == Intensifier.Type.RESTPAUSE) 0 else re.warmups.coerceIn(0, SetPlan.MAX_PLANNED_WARMUPS),
                restSec = re.restSec,
                failureAll = re.failure && mode == LogMode.REPS,
                policy = policy,
                config = cfg,
                bodyweight = bw && mode != LogMode.CARDIO,
                assisted = cfg.assisted ?: ExerciseKinds.isAssisted(ex),
                inc = step,
                deloadFactor = cfg.deloadFactor?.takeIf { it in 0.5..0.95 } ?: Progression.DELOAD_FACTOR,
                deloadDay = routine?.deload == true,
            )
        }

        /** An exercise added outside a plan: shaped like its last target, no automatic progression. */
        fun freestyle(ex: Exercise?, exerciseId: String, last: EntryTarget?, lastSets: Int?, restSec: Int): Slot {
            val config = ExerciseConfig(perSide = last?.perSide ?: false, bodyweight = last?.bodyweight)
            val mode = last?.mode ?: modeOf(ex, config)
            return Slot(
                exerciseId = exerciseId,
                exercise = ex,
                routineId = null,
                routineExerciseId = null,
                mode = mode,
                sets = maxOf(1, lastSets ?: 3),
                reps = if (mode == LogMode.REPS) last?.reps ?: 10 else null,
                repsMin = null,
                sec = if (mode == LogMode.TIME) last?.sec ?: DEFAULT_SEC else null,
                minutes = if (mode == LogMode.CARDIO) last?.minutes ?: DEFAULT_MINUTES else null,
                speedKmh = if (mode == LogMode.CARDIO) last?.speedKmh ?: DEFAULT_SPEED else null,
                weight = null,
                warmups = 0,
                restSec = restSec,
                failureAll = false,
                policy = ProgressionPolicy.OFF,
                config = config,
                bodyweight = bodyweightOf(ex, config) && mode != LogMode.CARDIO,
                assisted = ExerciseKinds.isAssisted(ex),
                inc = if (mode == LogMode.TIME) DEFAULT_SEC_INCREMENT else ExerciseKinds.increment(ex?.bodyPart.orEmpty()),
                deloadFactor = Progression.DELOAD_FACTOR,
            )
        }
    }
}

/** One logged set as history stores it. */
data class PastSet(
    val type: SetType,
    val weight: Double?,
    val reps: Int?,
    val sec: Int?,
    val speed: Double?,
    val incline: Double?,
    val side: Side?,
    val isMax: Boolean,
    val failure: Boolean,
    val done: Boolean,
) {
    val warmup: Boolean get() = type == SetType.WARMUP
}

/** One past session of one exercise. */
data class PastEntry(
    val workoutId: Long,
    val startedAt: Long,
    val routineId: Long?,
    val target: EntryTarget?,
    val sets: List<PastSet>,
    /** Left out of progression (a deload, "don't count"): not a baseline and not "last time". */
    val excluded: Boolean = false,
) {
    /** Work sets, a per-side L/R pair merged into one: reps added, the heavier side, done when both are. */
    fun workUnits(): List<WorkUnit> = units(sets.filter { !it.warmup })

    /** The done work sets, the way "last time" reads them. */
    fun doneWork(): List<PastSet> = sets.filter { it.done && !it.warmup }

    companion object {
        fun units(sets: List<PastSet>): List<WorkUnit> {
            val out = mutableListOf<WorkUnit>()
            var i = 0
            while (i < sets.size) {
                val s = sets[i]
                val n = sets.getOrNull(i + 1)
                if (s.side == Side.L && n?.side == Side.R) {
                    out += WorkUnit(
                        weight = maxOf(s.weight ?: 0.0, n.weight ?: 0.0),
                        reps = (s.reps ?: 0) + (n.reps ?: 0),
                        sec = minOf(s.sec ?: 0, n.sec ?: 0),
                        done = s.done && n.done,
                    )
                    i += 2
                } else {
                    out += WorkUnit(s.weight ?: 0.0, s.reps ?: 0, s.sec ?: 0, s.done)
                    i++
                }
            }
            return out
        }
    }
}

data class WorkUnit(val weight: Double, val reps: Int, val sec: Int, val done: Boolean)
