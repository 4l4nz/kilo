package app.kilo.domain.training

import app.kilo.i18n.tr
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

/** Estimated one-rep max (openGym lib/onerm.js, Epley by default). */
object OneRm {
    /** Beyond this many reps a formula guess says little about a single. */
    const val REP_CAP = 12

    fun epley(weight: Double, reps: Int): Double = weight * (1 + reps / 30.0)
    fun brzycki(weight: Double, reps: Int): Double = weight * 36 / (37 - reps)

    /** Null when the set cannot give a sensible estimate. Rounded to 0.1 kg. */
    fun estimate(weight: Double?, reps: Int?): Double? {
        if (weight == null || reps == null || !weight.isFinite() || weight <= 0 || reps < 1) return null
        if (reps == 1) return round1(weight)
        if (reps > REP_CAP) return null
        val est = epley(weight, reps)
        return if (est.isFinite() && est > 0) round1(est) else null
    }
}

internal fun round1(v: Double): Double = round(v * 10) / 10

/** A personal best set. */
data class Record(val kind: Kind, val value: Double, val reps: Int?, val delta: Double?) {
    enum class Kind(val label: String) { E1RM(tr("估算 1RM", "Estimated 1RM")), MAX_WEIGHT(tr("最大重量", "Heaviest weight")), MAX_REPS(tr("单组最多次数", "Most reps in a set")), MAX_VOLUME(tr("单组最大容量", "Best set volume")) }
}

data class SetValue(val weightKg: Double?, val reps: Int?)

object Records {
    data class Bests(val e1rm: Double?, val maxWeight: Double?, val maxReps: Int?, val maxVolume: Double?)

    fun bests(sets: List<SetValue>): Bests = Bests(
        e1rm = sets.mapNotNull { OneRm.estimate(it.weightKg, it.reps) }.maxOrNull(),
        maxWeight = sets.mapNotNull { s -> s.weightKg?.takeIf { it > 0 && (s.reps ?: 0) > 0 } }.maxOrNull(),
        maxReps = sets.mapNotNull { it.reps?.takeIf { r -> r > 0 } }.maxOrNull(),
        maxVolume = sets.mapNotNull { s -> if ((s.weightKg ?: 0.0) > 0 && (s.reps ?: 0) > 0) s.weightKg!! * s.reps!! else null }.maxOrNull(),
    )

    /**
     * The most telling new best of [current] over [history], or null. Nothing counts as a record
     * the first time an exercise is done: that session is the baseline.
     */
    fun newRecord(type: RecordType, history: List<SetValue>, current: List<SetValue>): Record? {
        if (history.isEmpty() || current.isEmpty()) return null
        val before = bests(history)
        val now = bests(current)
        fun better(a: Double?, b: Double?) = a != null && (b == null || a > b + 1e-6)
        return when (type) {
            RecordType.WEIGHT_REPS -> when {
                better(now.e1rm, before.e1rm) -> Record(Record.Kind.E1RM, now.e1rm!!, null, before.e1rm?.let { round1(now.e1rm - it) })
                better(now.maxWeight, before.maxWeight) -> Record(Record.Kind.MAX_WEIGHT, now.maxWeight!!, null, before.maxWeight?.let { round1(now.maxWeight - it) })
                better(now.maxVolume, before.maxVolume) -> {
                    val best = current.maxBy { (it.weightKg ?: 0.0) * (it.reps ?: 0) }
                    Record(Record.Kind.MAX_VOLUME, best.weightKg ?: 0.0, best.reps, before.maxVolume?.let { round1(now.maxVolume!! - it) })
                }
                else -> null
            }
            RecordType.REPS -> if (better(now.maxReps?.toDouble(), before.maxReps?.toDouble())) {
                Record(Record.Kind.MAX_REPS, 0.0, now.maxReps, before.maxReps?.let { (now.maxReps!! - it).toDouble() })
            } else {
                null
            }
            else -> null
        }
    }
}

object WorkoutMath {
    /** Resistance training, mixed effort (Compendium 02054/02052 average). */
    const val STRENGTH_MET = 4.5
    private const val WORK_SEC_PER_SET = 40
    private const val WARMUP_SEC = 60
    private const val DEFAULT_REST_SEC = 90

    fun volume(sets: List<SetValue>): Double = sets.sumOf { s -> if ((s.weightKg ?: 0.0) > 0 && (s.reps ?: 0) > 0) s.weightKg!! * s.reps!! else 0.0 }

    fun kcal(weightKg: Double, minutes: Double, met: Double = STRENGTH_MET): Double = met * weightKg * minutes / 60.0

    /** Rough length of a routine: work plus rest for each set; a rest of 0 means the default rest. */
    fun estimatedMinutes(routine: Routine, defaultRestSec: Int = DEFAULT_REST_SEC): Int {
        val sec = routine.exercises.sumOf { e -> e.sets * (WORK_SEC_PER_SET + (e.restSec.takeIf { it > 0 } ?: defaultRestSec)) + e.warmups * WARMUP_SEC }
        return max(5, (sec / 60.0 / 5).roundToInt() * 5)
    }
}
