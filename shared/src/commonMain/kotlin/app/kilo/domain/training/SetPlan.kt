package app.kilo.domain.training

import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

@Serializable
data class Drop(val w: Double, val r: Int, val done: Boolean = false)

@Serializable
data class Burst(val r: Int, val restSec: Int, val done: Boolean = false)

/** A drop-set's drops or a rest-pause set's bursts, stored with the row. */
@Serializable
data class SetExtra(val drops: List<Drop> = emptyList(), val clusters: List<Burst> = emptyList()) {
    val isEmpty: Boolean get() = drops.isEmpty() && clusters.isEmpty()
}

/** One row a session starts with. A per-side set is an L row and an R row. */
data class PlanRow(
    val type: SetType = SetType.WORKING,
    val weight: Double? = null,
    val reps: Int? = null,
    val sec: Int? = null,
    val speed: Double? = null,
    val incline: Double? = null,
    val side: Side? = null,
    val isMax: Boolean = false,
    val failure: Boolean = false,
    val drops: List<Drop> = emptyList(),
    val clusters: List<Burst> = emptyList(),
    val done: Boolean = false,
) {
    val warmup: Boolean get() = type == SetType.WARMUP
}

/** One set number: a single row, or a per-side L/R pair. */
typealias SetUnit = List<PlanRow>

private val SetUnit.warmup: Boolean get() = first().warmup
private val SetUnit.done: Boolean get() = all { it.done }
private val SetUnit.weight: Double get() = maxOf { it.weight ?: 0.0 }
private val SetUnit.reps: Int? get() = if (size == 2) sumOf { it.reps ?: 0 } else first().reps

/**
 * Builds the rows a planned exercise starts a session with (openGym buildPlannedEntry): rows from
 * last time or the plan, warm-ups ramping toward the work weight, the prescription, back-off steps,
 * drop-set / rest-pause shape and the last set to failure.
 */
object SetPlan {
    const val MAX_PLANNED_WARMUPS = 5

    data class Built(val units: List<SetUnit>, val target: EntryTarget, val prescription: Prescription, val lastTop: Double?)

    fun build(slot: Slot, history: List<PastEntry>, settings: TrainingSettings, noProg: Boolean = false): Built {
        val ex = slot.exercise
        val meaning = if (slot.mode == LogMode.REPS) Equipment.dbLoad(settings, ex, slot.config.dbLoad) else null
        val bells = Equipment.bellsIn(ex, slot.perSide)
        val hist = history.map { e -> scale(e, Equipment.meaningFactor(e.target?.dbLoad, meaning, bells)) }
        val owned = if (slot.mode == LogMode.REPS) Equipment.ownedWeights(settings, ex, slot.bodyweight, slot.perSide, meaning) else null
        val plan = if (noProg || slot.deloadDay) Prescription(ProgressionPolicy.OFF, Prescription.Kind.OFF) else Progression.next(slot, hist, owned)
        val step = if (slot.mode == LogMode.REPS) slot.inc else ExerciseKinds.increment(ex?.bodyPart.orEmpty())
        val floor = Equipment.barWeight(settings, ex) ?: 0.0
        val ramp = Ramp(owned, step)
        val last = lastEntry(hist, slot.routineId)
        var units = workSets(slot, last, useTarget = plan.kind == Prescription.Kind.OFF, planReps = !settings.startFromLast)
        repeat(slot.warmups) { units = insertWarmup(units, slot, ramp, floor) }
        units = applyPrescription(units, plan, ramp, floor)
        val backoffStep = if (slot.backoffOn) step else 0.0
        if (backoffStep > 0) units = applyBackoff(units, backoffStep)
        units = applyIntensifier(units, slot, Equipment.dropGrid(settings, ex, slot.bodyweight, slot.perSide, meaning), step)
        units = applyFailure(units, slot)
        if (slot.bodyweight) units = units.map { u -> u.map { r -> if ((r.weight ?: 0.0) <= 0) r.copy(weight = null) else r } }
        // A warm-up with nothing to ramp toward has no weight to show yet.
        units = units.map { u -> u.map { r -> if (r.warmup && (r.weight ?: 0.0) <= 0) r.copy(weight = null) else r } }
        val lastTop = last?.let { PastEntry.units(it).filter { u -> u.done }.maxOfOrNull { u -> u.weight } }
        val target = EntryTarget(
            mode = slot.mode,
            sets = plan.sets ?: slot.sets,
            reps = plan.reps ?: slot.reps,
            repsMin = slot.repsMin,
            sec = plan.sec ?: slot.sec,
            minutes = slot.minutes,
            speedKmh = slot.speedKmh,
            weight = plan.weightKg ?: slot.weight,
            setsMax = slot.config.setsMax,
            rowReps = plan.rowReps,
            backoffStep = backoffStep.takeIf { it > 0 },
            perSide = slot.perSide,
            bodyweight = slot.bodyweight,
            assisted = slot.assisted,
            failureAll = slot.failureAll,
            lastToFailure = slot.config.lastToFailure,
            dbLoad = meaning,
            warmupRestSec = slot.config.warmupRestSec,
            pyramid = slot.pyramid,
            pyramidRest = slot.config.pyramidRest?.takeIf { slot.pyramid != null },
            intensifier = slot.config.intensifier,
            inc = slot.inc,
            supersetName = slot.config.supersetName,
            supersetRest = slot.config.supersetRest,
            routineId = slot.routineId,
            planned = slot.planned(),
            policy = slot.policy,
            kind = plan.kind,
            why = plan.why.ifEmpty { null },
            delta = plan.delta(lastTop),
        )
        return Built(units, target, plan, lastTop)
    }

    /** History read in the meaning this session logs in (each vs both bells together). */
    private fun scale(e: PastEntry, f: Double): PastEntry =
        if (f == 1.0) e else e.copy(sets = e.sets.map { s -> s.copy(weight = s.weight?.let { Equipment.round3(it * f) }) })

    /** The last counting session's done work sets: the routine's own first, else any (openGym lastEntryFor). */
    fun lastEntry(history: List<PastEntry>, routineId: Long?): List<PastSet>? {
        fun lastIn(list: List<PastEntry>) = list.asReversed().firstNotNullOfOrNull { e -> e.doneWork().takeIf { !e.excluded && it.isNotEmpty() } }
        routineId?.let { rid -> lastIn(history.filter { (it.target?.routineId ?: it.routineId) == rid })?.let { return it } }
        return lastIn(history)
    }

    private fun group(sets: List<PastSet>): List<List<PastSet>> {
        val out = mutableListOf<List<PastSet>>()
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

    private fun split(row: PlanRow): SetUnit {
        val half = round((row.reps ?: 0) / 2.0).toInt()
        return listOf(row.copy(side = Side.L, reps = row.reps?.let { half }), row.copy(side = Side.R, reps = row.reps?.let { half }))
    }

    private fun workSets(slot: Slot, last: List<PastSet>?, useTarget: Boolean, planReps: Boolean): List<SetUnit> {
        val units = last?.let(::group)
        fun prevAt(i: Int): List<PastSet>? = if (!useTarget && units != null && units.isNotEmpty()) units.getOrElse(i) { units.last() } else null
        fun lastRegular(i: Int): List<PastSet>? = units?.takeIf { it.isNotEmpty() }?.let { it.getOrElse(i) { _ -> it.last() } }
        val n = max(1, slot.sets)
        return when (slot.mode) {
            LogMode.CARDIO -> List(n) { i ->
                val prev = prevAt(i)?.first()
                listOf(PlanRow(sec = prev?.sec ?: (slot.minutes ?: Slot.DEFAULT_MINUTES) * 60, speed = prev?.speed ?: slot.speedKmh, incline = prev?.incline))
            }
            LogMode.TIME -> List(n) { i ->
                val prev = prevAt(i)?.first()?.takeIf { (it.sec ?: 0) > 0 }
                val row = PlanRow(sec = prev?.sec ?: slot.sec ?: Slot.DEFAULT_SEC, weight = prev?.weight ?: slot.weight)
                if (slot.perSide) listOf(row.copy(side = Side.L), row.copy(side = Side.R)) else listOf(row)
            }
            LogMode.REPS -> List(n) { i ->
                val prevUnit = prevAt(i)
                val usableReps = prevUnit?.sumOf { it.reps ?: 0 } ?: 0
                val usable = prevUnit?.takeIf { usableReps > 0 }
                val regular = lastRegular(i)
                val regularW = regular?.maxOf { it.weight ?: 0.0 }
                val regularR = regular?.sumOf { it.reps ?: 0 } ?: 0
                val w = if (useTarget) {
                    slot.weight?.takeIf { it > 0 } ?: (if (regularR > 0) regularW else slot.weight)
                } else {
                    usable?.maxOf { it.weight ?: 0.0 } ?: slot.weight
                }
                var row = PlanRow(weight = w, reps = if (planReps || usable == null) slot.reps else usableReps)
                if (slot.failureAll) row = row.copy(reps = usable?.let { usableReps } ?: regularR.takeIf { it > 0 })
                slot.pyramid?.let { list ->
                    val t = list.getOrElse(i) { list.last() }
                    val seed = usable ?: regular?.takeIf { regularR > 0 }
                    val seedR = seed?.sumOf { it.reps ?: 0 }
                    row = if (t == ExerciseConfig.PYRAMID_MAX) row.copy(reps = seedR, isMax = true) else row.copy(reps = t)
                    val planned = slot.config.pyramidWeight?.let { ws -> ws.getOrElse(i) { ws.lastOrNull() ?: 0.0 } } ?: 0.0
                    if (planned > 0) row = row.copy(weight = planned) else if (useTarget && seed != null) row = row.copy(weight = seed.maxOf { it.weight ?: 0.0 })
                }
                if (slot.perSide) {
                    if (usable != null && usable.size == 2) {
                        val half = round((row.reps ?: 0) / 2.0).toInt()
                        listOf(
                            row.copy(side = Side.L, weight = usable[0].weight, reps = if (planReps) row.reps?.let { half } else usable[0].reps),
                            row.copy(side = Side.R, weight = usable[1].weight, reps = if (planReps) row.reps?.let { half } else usable[1].reps),
                        )
                    } else {
                        split(row)
                    }
                } else {
                    listOf(row)
                }
            }
        }
    }

    /** A loadable rung: the owned bells, or the step's grid. */
    data class Ramp(val owned: List<Double>?, val step: Double) {
        fun down(x: Double): Double = owned?.let { Equipment.ownedFloor(it, x) } ?: if (step > 0) floor(x / step) * step else x
    }

    /** Each warm-up closes half the gap to the work weight, never under the bar (openGym insertWarmupRow). */
    fun rampTo(from: Double, to: Double, ramp: Ramp, floor: Double): Double {
        if (to <= 0) return 0.0
        if (to <= from) return to
        return min(to, max(max(0.0, floor), round1(ramp.down(from + (to - from) / 2))))
    }

    fun insertWarmup(units: List<SetUnit>, slot: Slot, ramp: Ramp, floor: Double): List<SetUnit> {
        if (slot.mode == LogMode.CARDIO) return units
        val firstWork = units.indexOfFirst { !it.warmup }
        val at = if (firstWork == -1) units.size else firstWork
        val prev = units.getOrNull(at - 1)
        val work = units.getOrNull(firstWork)
        val from = prev?.weight ?: 0.0
        val to = work?.weight ?: slot.weight ?: 0.0
        val w = rampTo(from, to, ramp, floor)
        val row = if (slot.mode == LogMode.TIME) {
            PlanRow(type = SetType.WARMUP, sec = prev?.first()?.sec ?: work?.first()?.sec ?: slot.sec, weight = w)
        } else {
            PlanRow(type = SetType.WARMUP, weight = w, reps = work?.reps ?: prev?.reps ?: slot.reps)
        }
        val unit = if (slot.mode == LogMode.REPS && slot.perSide) split(row) else listOf(row)
        return units.toMutableList().apply { add(at, unit) }
    }

    /** The warm-up block re-aimed at the weight the work sets actually carry; a logged warm-up stays. */
    fun reramp(units: List<SetUnit>, ramp: Ramp, floor: Double): List<SetUnit> {
        val firstWork = units.indexOfFirst { !it.warmup }
        if (firstWork <= 0) return units
        val target = units[firstWork].weight
        if (target <= 0) return units
        var from = 0.0
        return units.mapIndexed { i, u ->
            if (i >= firstWork) return@mapIndexed u
            if (u.done) { from = u.weight; return@mapIndexed u }
            val w = if (target > from) min(target, max(max(0.0, floor), round1(ramp.down(from + (target - from) / 2)))) else target
            from = w
            u.map { it.copy(weight = w) }
        }
    }

    private fun withReps(u: SetUnit, reps: Int): SetUnit =
        if (u.size == 2) u.map { if (it.done) it else it.copy(reps = reps / 2) } else u.map { if (it.done) it else it.copy(reps = reps) }

    fun applyPrescription(units: List<SetUnit>, p: Prescription, ramp: Ramp, floor: Double): List<SetUnit> {
        if (p.kind == Prescription.Kind.OFF || (p.kind == Prescription.Kind.FIRST && p.rowReps == null)) return units
        var out = units.map { u ->
            if (u.done) return@map u
            if (u.warmup) {
                var x = u
                if (p.reps != null && u.first().reps != null) x = withReps(x, p.reps)
                if (p.sec != null && u.first().sec != null) x = x.map { it.copy(sec = p.sec) }
                return@map x
            }
            var x = u.map { r -> if (r.done) r else r.copy(weight = p.weightKg ?: r.weight, sec = p.sec ?: r.sec) }
            if (p.reps != null) x = withReps(x, p.reps)
            x
        }
        val work = out.filter { !it.warmup }
        val wanted = p.sets ?: 0
        if (wanted > work.size && work.isNotEmpty()) {
            val seed = work.last()
            val grown = out.toMutableList()
            while (grown.count { !it.warmup } < wanted) {
                var copy = seed.map { it.copy(done = false, drops = emptyList(), clusters = emptyList()) }
                if (p.weightKg != null) copy = copy.map { it.copy(weight = p.weightKg) }
                if (p.reps != null) copy = withReps(copy, p.reps)
                grown += copy
            }
            out = grown
        }
        p.rowReps?.let { rows ->
            var k = -1
            out = out.map { u ->
                if (u.warmup) return@map u
                k++
                val r = rows.getOrNull(k) ?: 0
                if (u.done || r <= 0) u else withReps(u, r)
            }
        }
        return reramp(out, ramp, floor)
    }

    fun applyBackoff(units: List<SetUnit>, step: Double): List<SetUnit> {
        if (step <= 0) return units
        val top = units.firstOrNull { !it.warmup }?.weight ?: return units
        if (top <= 0) return units
        var k = -1
        return units.map { u ->
            if (u.warmup) return@map u
            k++
            if (k == 0) u else u.map { if (it.done) it else it.copy(weight = Backoff.at(top, k, step)) }
        }
    }

    /** The next drop: about [pct]% lighter, on a weight you can load, never at or above the one it drops from. */
    fun nextDropWeight(prev: Double, pct: Int, grid: ((Double) -> Double)?, step: Double): Double {
        val p = pct.coerceIn(1, 90)
        val from = max(0.0, prev)
        val raw = from * (1 - p / 100.0)
        if (grid != null) {
            val w = grid(raw)
            if (w.isFinite() && w >= 0) return Equipment.round3(w)
        }
        if (step > 0) {
            var w = round(raw / step) * step
            if (from > 0 && w >= from) w = from - step
            return Equipment.round3(max(0.0, w))
        }
        return round(raw * 2) / 2
    }

    fun nextBurstReps(prev: Int): Int = max(1, round(prev / 2.0).toInt())

    /** A rest-pause total split into halving bursts that add back up to it: 12 → 6, 3, 2, 1. */
    fun splitBurstReps(total: Int): List<Int> {
        val out = mutableListOf<Int>()
        var remaining = max(0, total)
        while (remaining > 0) {
            val b = min(remaining, nextBurstReps(remaining))
            out += b
            remaining -= b
        }
        return out
    }

    private fun applyIntensifier(units: List<SetUnit>, slot: Slot, grid: ((Double) -> Double)?, step: Double): List<SetUnit> {
        val plan = slot.config.intensifier ?: return units
        if (slot.mode != LogMode.REPS || slot.pyramid != null) return units
        return when (plan.type) {
            Intensifier.Type.DROPSET -> {
                val count = max(1, plan.count)
                units.map { u ->
                    if (u.warmup) return@map u
                    u.map { row ->
                        var w = row.weight ?: 0.0
                        val drops = List(count) { w = nextDropWeight(w, plan.pct, grid, step); Drop(w, row.reps ?: 0) }
                        row.copy(type = SetType.DROP, drops = drops)
                    }
                }
            }
            Intensifier.Type.RESTPAUSE -> {
                val rest = max(5, plan.restSec)
                val total = max(1, plan.totalReps)
                val source = units.firstOrNull { !it.warmup }
                val w = source?.weight ?: 0.0
                val warm = PlanRow(type = SetType.WARMUP, weight = w, reps = max(1, slot.reps ?: 1))
                fun work(reps: Int, weight: Double?) = PlanRow(type = SetType.RESTPAUSE, weight = weight, reps = reps, clusters = splitBurstReps(reps).map { Burst(it, rest) })
                if (slot.perSide) {
                    listOf(split(warm), listOf(work(ceil(total / 2.0).toInt(), source?.getOrNull(0)?.weight ?: w).copy(side = Side.L), work(total / 2, source?.getOrNull(1)?.weight ?: w).copy(side = Side.R)))
                } else {
                    listOf(listOf(warm), listOf(work(total, w)))
                }
            }
        }
    }

    private fun applyFailure(units: List<SetUnit>, slot: Slot): List<SetUnit> {
        if (slot.mode == LogMode.CARDIO) return units
        if (slot.failureAll) return units.map { u -> if (u.warmup) u else u.map { if (it.done) it else it.copy(failure = true) } }
        if (!slot.config.lastToFailure) return units
        val last = units.indexOfLast { !it.warmup }
        if (last < 0) return units
        return units.mapIndexed { i, u -> if (i == last) u.map { if (it.done) it else it.copy(failure = true) } else u }
    }
}
