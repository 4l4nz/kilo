package app.kilo.domain.training

import app.kilo.i18n.tr
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Muscle groups for volume and recovery, each with how fast it recovers (openGym recovery.js half-lives). */
enum class Muscle(val label: String, val halfLifeH: Int) {
    CHEST(tr("胸", "Chest"), 30),
    DELTS(tr("肩", "Delts"), 24),
    TRICEPS(tr("三头", "Triceps"), 24),
    BICEPS(tr("二头", "Biceps"), 24),
    FOREARMS(tr("前臂", "Forearms"), 24),
    LATS(tr("背阔", "Lats"), 30),
    UPPER_BACK(tr("上背", "Upper back"), 30),
    TRAPS(tr("斜方", "Traps"), 30),
    LOWER_BACK(tr("下背", "Lower back"), 48),
    ABS(tr("腹", "Abs"), 24),
    GLUTES(tr("臀", "Glutes"), 48),
    QUADS(tr("股四", "Quads"), 48),
    HAMSTRINGS(tr("腘绳", "Hamstrings"), 48),
    ADDUCTORS(tr("内收", "Adductors"), 48),
    CALVES(tr("小腿", "Calves"), 48),
    ;

    companion object {
        /** A catalogue muscle term (target or secondary) → its group; null for cardio and the like. */
        fun of(term: String): Muscle? = when (term.trim().lowercase()) {
            "pectorals", "chest", "upper chest" -> CHEST
            "delts", "shoulders", "deltoids", "rear deltoids", "front deltoids", "rotator cuff" -> DELTS
            "triceps" -> TRICEPS
            "biceps", "brachialis" -> BICEPS
            "forearms", "grip muscles", "wrist flexors", "wrist extensors", "wrists", "hands" -> FOREARMS
            "lats", "latissimus dorsi", "back" -> LATS
            "upper back", "rhomboids", "serratus anterior" -> UPPER_BACK
            "traps", "trapezius", "levator scapulae" -> TRAPS
            "spine", "lower back" -> LOWER_BACK
            "abs", "core", "obliques", "lower abs", "abdominals", "hip flexors" -> ABS
            "glutes", "abductors" -> GLUTES
            "quads", "quadriceps" -> QUADS
            "hamstrings" -> HAMSTRINGS
            "adductors", "inner thighs", "groin" -> ADDUCTORS
            "calves", "soleus" -> CALVES
            else -> null
        }

        /** Primary group weighs 1, secondaries 0.4 (openGym musclesOf). */
        fun weights(e: Exercise?): Map<Muscle, Double> {
            if (e == null) return emptyMap()
            val out = linkedMapOf<Muscle, Double>()
            (of(e.target) ?: of(e.bodyPart))?.let { out[it] = 1.0 }
            e.secondary.mapNotNull(::of).forEach { m -> if (m !in out) out[m] = 0.4 }
            return out
        }
    }
}

/** One logged set, as statistics read it. */
data class StatSet(
    val weight: Double?,
    val reps: Int?,
    val sec: Int?,
    val warmup: Boolean,
    val done: Boolean,
    val rir: Double?,
    val rpe: Double?,
    val failure: Boolean,
    /** A drop-set's extra load × reps. */
    val dropVolume: Double = 0.0,
)

data class StatItem(val exerciseId: String, val exercise: Exercise?, val mode: LogMode, val bodyweight: Boolean, val sets: List<StatSet>) {
    val work: List<StatSet> get() = sets.filter { it.done && !it.warmup }
}

data class StatWorkout(val id: Long, val day: LocalDate, val startedAtMs: Long, val minutes: Int, val items: List<StatItem>) {
    val volume: Double get() = items.sumOf { i -> i.work.sumOf { s -> (if ((s.weight ?: 0.0) > 0 && (s.reps ?: 0) > 0) s.weight!! * s.reps!! else 0.0) + s.dropVolume } }
    val workSets: Int get() = items.sumOf { it.work.size }
}

/** Training statistics (PRD WO-15, after openGym's Stats view): activity, weeks, muscles, lifts, effort, balance. */
object TrainingStats {
    // ----- Activity -----

    /** Minutes trained per day. */
    fun activity(workouts: List<StatWorkout>): Map<LocalDate, Int> = workouts.groupBy { it.day }.mapValues { (_, l) -> l.sumOf { max(1, it.minutes) } }

    data class Week(val start: LocalDate, val sessions: Int, val volumeKg: Double, val sets: Int, val minutes: Int)

    /** The last [count] calendar weeks (Monday first), oldest first. */
    fun weeks(workouts: List<StatWorkout>, today: LocalDate, count: Int): List<Week> {
        val thisMonday = today.minus(today.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
        return (count - 1 downTo 0).map { k ->
            val start = thisMonday.minus(k * 7, DateTimeUnit.DAY)
            val end = start.plus(7, DateTimeUnit.DAY)
            val list = workouts.filter { it.day >= start && it.day < end }
            Week(start, list.size, list.sumOf { it.volume }, list.sumOf { it.workSets }, list.sumOf { it.minutes })
        }
    }

    /** Consecutive weeks, back from this one, with at least one session. */
    fun streakWeeks(workouts: List<StatWorkout>, today: LocalDate): Int {
        val weeks = weeks(workouts, today, 104).asReversed()
        val skipThis = weeks.firstOrNull()?.sessions == 0
        return weeks.drop(if (skipThis) 1 else 0).takeWhile { it.sessions > 0 }.size
    }

    // ----- Exercises -----

    data class Point(val day: LocalDate, val value: Double)

    data class LiftSeries(
        val exerciseId: String,
        val exercise: Exercise?,
        val mode: LogMode,
        val sessions: Int,
        val lastDay: LocalDate,
        /** Best estimated 1RM per workout. */
        val e1rm: List<Point>,
        val bestWeight: List<Point>,
        val maxReps: List<Point>,
        val longestHold: List<Point>,
    ) {
        val current: Double? get() = e1rm.lastOrNull()?.value

        /** The best estimated 1RM of the last four weeks, so a light day does not read as lost strength. */
        fun recentBest(today: LocalDate): Double? =
            e1rm.filter { it.day > today.minus(28, DateTimeUnit.DAY) }.maxOfOrNull { it.value } ?: current

        /** Change of the best estimated 1RM over the last four weeks. */
        fun change(today: LocalDate): Double? {
            val recent = e1rm.filter { it.day > today.minus(28, DateTimeUnit.DAY) }.maxOfOrNull { it.value } ?: return null
            val before = e1rm.filter { it.day <= today.minus(28, DateTimeUnit.DAY) }.maxOfOrNull { it.value } ?: return null
            return round1(recent - before)
        }
    }

    /** Per exercise, the numbers worth charting, oldest first; most recently trained first. */
    fun lifts(workouts: List<StatWorkout>): List<LiftSeries> {
        val byEx = workouts.sortedBy { it.startedAtMs }.flatMap { w -> w.items.map { w to it } }.groupBy { it.second.exerciseId }
        return byEx.map { (id, list) ->
            fun series(f: (StatItem) -> Double?) = list.mapNotNull { (w, i) -> f(i)?.let { Point(w.day, it) } }
            LiftSeries(
                exerciseId = id,
                exercise = list.first().second.exercise,
                mode = list.last().second.mode,
                sessions = list.count { it.second.work.isNotEmpty() },
                lastDay = list.last().first.day,
                e1rm = series { i -> i.work.mapNotNull { OneRm.estimate(it.weight, it.reps) }.maxOrNull() },
                bestWeight = series { i -> i.work.filter { (it.reps ?: 0) > 0 }.mapNotNull { it.weight?.takeIf { w -> w > 0 } }.maxOrNull() },
                maxReps = series { i -> i.work.mapNotNull { it.reps?.takeIf { r -> r > 0 }?.toDouble() }.maxOrNull() },
                longestHold = series { i -> if (i.mode == LogMode.TIME) i.work.mapNotNull { it.sec?.toDouble() }.maxOrNull() else null },
            )
        }.filter { it.sessions > 0 }.sortedByDescending { it.lastDay }
    }

    // ----- Muscles and recovery (openGym lib/recovery.js, simplified) -----

    private const val SETS_PER_UNIT = 8.0
    private const val MAX_SETS_PER_SESSION = 12.0
    private const val HARD_RIR = 3.0
    private const val FLOOR_WEIGHT = 0.3
    private const val STRENGTH_FULL_DAYS = 14
    private const val STRENGTH_HALF_LIFE_DAYS = 28.0
    private const val STRENGTH_FLOOR = 0.5

    /** A set's share of a hard set: near failure counts in full, far from it no less than 0.3. */
    fun hardShare(s: StatSet): Double {
        val rir = Effort.rirOf(s.rir, s.rpe, s.failure) ?: return 1.0
        if (rir <= HARD_RIR) return 1.0
        return max(FLOOR_WEIGHT, 1.0 - (rir - HARD_RIR) * (1 - FLOOR_WEIGHT) / 4)
    }

    enum class State(val label: String) { READY(tr("可以练", "Ready")), RECOVERING(tr("恢复中", "Recovering")), FATIGUED(tr("疲劳", "Fatigued")) }

    data class MuscleStat(
        val muscle: Muscle,
        val setsThisWeek: Double,
        val setsLastWeek: Double,
        val plannedPerWeek: Double,
        val fatigue: Double,
        val state: State,
        val daysSince: Int?,
        /** Retained strength: 1 until two weeks off, then halving every four weeks, floor 0.5. */
        val strength: Double,
    )

    /** Hard sets per muscle for one workout, capped per session. */
    fun stimulus(w: StatWorkout): Map<Muscle, Double> {
        val out = mutableMapOf<Muscle, Double>()
        w.items.forEach { item ->
            val sets = item.work.sumOf(::hardShare)
            Muscle.weights(item.exercise).forEach { (m, k) -> out[m] = (out[m] ?: 0.0) + sets * k }
        }
        return out.mapValues { min(it.value, MAX_SETS_PER_SESSION) }
    }

    fun muscles(workouts: List<StatWorkout>, nowMs: Long, today: LocalDate, planned: Map<Muscle, Double>): List<MuscleStat> {
        val stim = workouts.map { it to stimulus(it) }
        val weekAgo = today.minus(7, DateTimeUnit.DAY)
        val twoWeeksAgo = today.minus(14, DateTimeUnit.DAY)
        return Muscle.entries.map { m ->
            val fatigue = stim.sumOf { (w, s) ->
                val sets = s[m] ?: return@sumOf 0.0
                val hours = max(0.0, (nowMs - w.startedAtMs) / 3_600_000.0)
                if (hours > 30 * 24) 0.0 else sets / SETS_PER_UNIT * 0.5.pow(hours / m.halfLifeH)
            }
            val last = stim.filter { (it.second[m] ?: 0.0) > 0 }.maxOfOrNull { it.first.day }
            val days = last?.let { today.toEpochDays() - it.toEpochDays() }
            val strength = when {
                days == null -> STRENGTH_FLOOR
                days <= STRENGTH_FULL_DAYS -> 1.0
                else -> max(STRENGTH_FLOOR, 0.5.pow((days - STRENGTH_FULL_DAYS) / STRENGTH_HALF_LIFE_DAYS))
            }
            MuscleStat(
                muscle = m,
                setsThisWeek = stim.filter { it.first.day > weekAgo }.sumOf { it.second[m] ?: 0.0 },
                setsLastWeek = stim.filter { it.first.day in (twoWeeksAgo.plus(1, DateTimeUnit.DAY))..weekAgo }.sumOf { it.second[m] ?: 0.0 },
                plannedPerWeek = planned[m] ?: 0.0,
                fatigue = fatigue,
                state = when {
                    fatigue > 0.5 -> State.FATIGUED
                    fatigue >= 0.25 -> State.RECOVERING
                    else -> State.READY
                },
                daysSince = days,
                strength = strength,
            )
        }
    }

    /** Planned working sets per muscle per week, from the plan's routines and how often each is trained. */
    fun planned(program: Program?, exercises: Map<String, Exercise>): Map<Muscle, Double> {
        if (program == null || program.routines.isEmpty()) return emptyMap()
        val perRoutine: Map<Long, Double> = when (program.mode) {
            ScheduleMode.WEEK -> program.days.values.groupingBy { it }.eachCount().mapValues { it.value.toDouble() }
            ScheduleMode.ROTATION -> program.routines.associate { it.id to program.perWeek.toDouble() / program.routines.size }
        }
        val out = mutableMapOf<Muscle, Double>()
        program.routines.forEach { r ->
            val times = perRoutine[r.id] ?: 0.0
            r.exercises.forEach { e ->
                val sets = (e.config.pyramid?.size ?: e.sets) * times
                Muscle.weights(exercises[e.exerciseId]).forEach { (m, k) -> out[m] = (out[m] ?: 0.0) + sets * k }
            }
        }
        return out
    }

    // ----- Effort -----

    /** Rated work sets by RIR bucket 0, 1, 2, 3, 4+ (openGym effortHistogram). */
    fun effortHistogram(workouts: List<StatWorkout>): List<Int> {
        val bins = IntArray(5)
        workouts.forEach { w -> w.items.forEach { i -> i.work.forEach { s -> Effort.rirOf(s.rir, s.rpe, s.failure)?.let { r -> bins[min(4, max(0, r.toInt()))]++ } } } }
        return bins.toList()
    }

    /** Average RIR per week with at least two rated sets. */
    fun effortWeeks(workouts: List<StatWorkout>, today: LocalDate, count: Int): List<Pair<LocalDate, Double?>> {
        val thisMonday = today.minus(today.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
        return (count - 1 downTo 0).map { k ->
            val start = thisMonday.minus(k * 7, DateTimeUnit.DAY)
            val end = start.plus(7, DateTimeUnit.DAY)
            val rirs = workouts.filter { it.day >= start && it.day < end }.flatMap { w -> w.items.flatMap { i -> i.work.mapNotNull { Effort.rirOf(it.rir, it.rpe, it.failure) } } }
            start to (if (rirs.size >= 2) round1(rirs.average()) else null)
        }
    }

    // ----- Structural balance (openGym structuralBalance.js) -----

    enum class BalanceTemplate(val label: String) { POLIQUIN("Poliquin"), THIBAUDEAU("Thibaudeau"), ATG("ATG") }

    private data class Role(val id: String, val label: String, val ids: List<String>, val target: Double, val anchor: String? = null, val bodyweightReps: Int? = null)

    private val ROLES = mapOf(
        BalanceTemplate.POLIQUIN to listOf(
            Role("narrowBench", tr("窄握卧推", "Close-grip bench press"), listOf("0030", "1719"), 100.0),
            Role("inclineBench", tr("上斜卧推", "Incline bench press"), listOf("0047"), 91.0, "narrowBench"),
            Role("dips", tr("双杠臂屈伸（含体重）", "Dips (incl. bodyweight)"), listOf("0251"), 117.0, "narrowBench"),
            Role("chinups", tr("反握引体（含体重）", "Chin-ups (incl. bodyweight)"), listOf("0652", "0841"), 87.0, "narrowBench"),
            Role("curl", tr("站姿杠铃弯举", "Standing barbell curl"), listOf("0031"), 40.0, "narrowBench"),
            Role("highBarSquat", tr("高杠深蹲", "High-bar squat"), listOf("1436", "0043"), 100.0),
            Role("frontSquat", tr("前蹲", "Front squat"), listOf("0042"), 85.0, "highBarSquat"),
            Role("deadlift", tr("硬拉", "Deadlift"), listOf("0032"), 125.0, "highBarSquat"),
            Role("powerClean", tr("高翻", "Power clean"), listOf("0648"), 61.0, "highBarSquat"),
        ),
        BalanceTemplate.THIBAUDEAU to listOf(
            Role("squat", tr("深蹲", "Squat"), listOf("0043", "1436"), 100.0),
            Role("bench", tr("卧推", "Bench press"), listOf("0025"), 75.0, "squat"),
            Role("deadlift", tr("硬拉", "Deadlift"), listOf("0032"), 120.0, "squat"),
            Role("press", tr("站姿推举", "Overhead press"), listOf("0091", "1456", "1457", "0086"), 45.0, "squat"),
        ),
        BalanceTemplate.ATG to listOf(
            Role("rdl", tr("罗马尼亚硬拉 12 次", "Romanian deadlift × 12"), listOf("0085"), 100.0, bodyweightReps = 12),
            Role("goodMorning", tr("坐姿体前屈 10 次", "Seated good morning × 10"), listOf("0090"), 66.0, bodyweightReps = 10),
            Role("stepUp", tr("登阶 15 次", "Step-up × 15"), listOf("0114", "0431"), 50.0, bodyweightReps = 15),
            Role("inclineDb", tr("上斜哑铃卧推 单手 8 次", "Incline dumbbell press, one hand × 8"), listOf("0314", "3545"), 40.0, bodyweightReps = 8),
            Role("dbPress", tr("哑铃推举 单手 8 次", "Dumbbell press, one hand × 8"), listOf("0405", "0404", "0361", "0360"), 33.0, bodyweightReps = 8),
        ),
    )

    enum class BalanceStatus(val label: String) { BALANCED(tr("均衡", "Balanced")), BORDERLINE(tr("接近", "Close")), WEAK(tr("偏弱", "Weak")), STRONG(tr("偏强", "Strong")), NO_DATA("—") }

    data class BalanceRow(val label: String, val anchor: Boolean, val targetPct: Double, val actualPct: Double?, val valueKg: Double?, val status: BalanceStatus)

    /** Each role's best estimated 1RM against its anchor (or the body weight), within ±5% counting as balanced. */
    fun balance(template: BalanceTemplate, workouts: List<StatWorkout>, bodyweightKg: Double?): List<BalanceRow> {
        fun best(ids: List<String>): Double? = workouts.flatMap { w -> w.items.filter { it.exerciseId in ids } }.flatMap { i ->
            i.work.mapNotNull { s ->
                val load = when {
                    i.bodyweight -> bodyweightKg?.let { it + (s.weight ?: 0.0) }
                    else -> s.weight
                }
                OneRm.estimate(load, s.reps)
            }
        }.maxOrNull()
        val roles = ROLES.getValue(template)
        val values = roles.associate { it.id to best(it.ids) }
        return roles.map { r ->
            val v = values[r.id]
            val actual = when {
                r.bodyweightReps != null -> if (v != null && (bodyweightKg ?: 0.0) > 0) v / (1 + r.bodyweightReps / 30.0) / bodyweightKg!! * 100 else null
                r.anchor == null -> if (v != null) 100.0 else null
                else -> {
                    val a = values[r.anchor]
                    if (v != null && a != null && a > 0) v / a * 100 else null
                }
            }
            val status = when {
                actual == null -> BalanceStatus.NO_DATA
                r.anchor == null && r.bodyweightReps == null -> BalanceStatus.BALANCED
                actual < r.target - 2 * BORDER -> BalanceStatus.WEAK
                actual < r.target - BORDER -> BalanceStatus.BORDERLINE
                actual > r.target + 2 * BORDER -> BalanceStatus.STRONG
                else -> BalanceStatus.BALANCED
            }
            BalanceRow(r.label, r.anchor == null && r.bodyweightReps == null, r.target, actual?.let { (it * 10).roundToInt() / 10.0 }, v, status)
        }
    }

    private const val BORDER = 5.0
}
