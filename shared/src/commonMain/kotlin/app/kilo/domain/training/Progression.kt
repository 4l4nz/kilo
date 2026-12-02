package app.kilo.domain.training

import app.kilo.i18n.tr
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** One past session read for progression (openGym readSession). */
data class SessionRead(
    val mode: LogMode,
    val routineId: Long?,
    val planned: PlanStamp?,
    /** The session's own target; null for a session logged before targets were stamped. */
    val target: EntryTarget?,
    val goal: Int,
    /** Reps of each planned set, 0 for a miss. */
    val reps: List<Int>,
    /** Seconds held of each planned set, 0 for a miss. */
    val held: List<Int>,
    val weight: Double,
    val ok: Boolean,
) {
    val low: Int get() = reps.minOrNull() ?: 0
    /** Greyskull's final set. */
    val amrap: Int get() = reps.lastOrNull() ?: 0
}

/** The next target and why (openGym nextPrescription). A null field keeps whatever the plan said. */
data class Prescription(
    val policy: ProgressionPolicy,
    val kind: Kind,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val sec: Int? = null,
    val sets: Int? = null,
    val rowReps: List<Int>? = null,
    val why: String = "",
) {
    @Serializable
    enum class Kind { FIRST, UP, HOLD, DELOAD, OFF }

    fun delta(previousKg: Double?): Double? =
        if (weightKg != null && previousKg != null && abs(weightKg - previousKg) >= 0.05) round1(weightKg - previousKg) else null
}

/**
 * Automatic progression, a port of openGym lib/progression.js. Everything is a pure function of
 * the history: nothing is stored, so a corrected set or a changed rule gives the right next target.
 * A set checked off short, a set never checked off, or fewer sets than planned is a miss.
 */
object Progression {
    const val DELOAD_FACTOR = 0.9
    const val MAX_BW_SETS = 6
    const val MAX_TRIPLE_SETS = 10
    private val DELOAD_AFTER = mapOf(
        ProgressionPolicy.LINEAR to 3, ProgressionPolicy.GREYSKULL to 1, ProgressionPolicy.DOUBLE to 3,
        ProgressionPolicy.TRIPLE to 3, ProgressionPolicy.TIME to 3,
    )

    fun deloadAfter(p: ProgressionPolicy) = DELOAD_AFTER[p] ?: 3

    // ----- Numbers -----

    fun epley1RM(weight: Double?, reps: Double): Double? {
        val w = weight ?: return null
        if (!w.isFinite() || w <= 0 || reps < 1) return null
        val r = w * (1 + reps / 30.0)
        return if (r.isFinite() && r > 0) round1(r) else null
    }

    fun deloadTarget1RM(weight: Double?, reps: Int, factor: Double, perSide: Boolean): Double? =
        epley1RM(weight, if (perSide) reps / 2.0 else reps.toDouble())?.let { round1(it * factor) }

    fun snap(v: Double, step: Double): Double = if (step > 0) round1(round(v / step) * step) else round1(v)

    /** A stepper tap: on the step's grid the sum is snapped to it, off the grid the step is just added. */
    fun addStep(w: Double, step: Double, inc: Double): Double {
        val onGrid = inc > 0 && abs(w - round(w / inc) * inc) <= 0.1
        return max(0.0, if (onGrid) snap(w + step, inc) else round1(w + step))
    }

    fun deloadTo(current: Double, step: Double, factor: Double = DELOAD_FACTOR): Double {
        var next = snap(current * factor, step)
        if (next >= current) next = snap(current - step, step)
        return max(step, next)
    }

    data class RepRange(val reps: Int, val repsMin: Int)

    /** A rep range as top and bottom, both on the stride, bottom below top (openGym rep-range.js). */
    fun normalizeRepRange(reps: Int?, repsMin: Int?, stride: Int = 1): RepRange {
        val step = if (stride > 0) stride else 1
        fun align(v: Int) = max(step, ceil(v.toDouble() / step).toInt() * step)
        val upper = align(reps?.takeIf { it > 0 } ?: 10)
        val lower = align(repsMin?.takeIf { it > 0 } ?: max(1, upper - 2))
        return if (lower >= upper) RepRange(lower + step, lower) else RepRange(upper, lower)
    }

    private fun positiveGridAround(ideal: Double, step: Double, maxWeight: Double, strictLower: Boolean): List<Double> {
        if (ideal <= 0 || step <= 0 || maxWeight <= 0) return emptyList()
        val values = listOf(floor(ideal / step) * step, ceil(ideal / step) * step).map { snap(it, step) }.distinct()
        return values.filter { it > 0 && it <= maxWeight + 1e-9 && (!strictLower || it < maxWeight - 1e-9) }.sorted()
    }

    data class DeloadCandidate(val weight: Double, val reps: Int, val target1RM: Double)

    /** A load / reps pair for an Epley target: closest estimate, fewest rep changes, then the heavier load. */
    fun selectDeloadCandidate(
        currentWeight: Double,
        targetWeight: Double?,
        targetReps: Int,
        step: Double,
        factor: Double,
        repsMin: Int?,
        perSide: Boolean,
        owned: List<Double>?,
    ): DeloadCandidate? {
        val stride = if (perSide) 2 else 1
        val upper = max(stride, ceil(targetReps.toDouble() / stride).toInt() * stride)
        val range = repsMin?.let { normalizeRepRange(targetReps, it, stride) }
        val top = range?.let { min(it.reps, max(it.repsMin, upper)) } ?: upper
        val bottom = range?.repsMin ?: top
        val repValues = generateSequence(top) { it - stride }.takeWhile { it >= bottom }.toList()
        val target1RM = deloadTarget1RM(targetWeight, upper, factor, perSide)
        if (currentWeight <= 0 || target1RM == null || repValues.isEmpty() || step <= 0) return null
        data class C(val weight: Double, val reps: Int, val error: Double, val repChange: Int)
        fun est(w: Double, r: Int) = epley1RM(w, if (perSide) r / 2.0 else r.toDouble()) ?: 0.0
        val candidates = mutableListOf<C>()
        repValues.forEach { r ->
            val ideal = target1RM / (1 + (if (perSide) r / 2.0 else r.toDouble()) / 30)
            val allowCurrent = repsMin != null && r < upper
            val grid = (if (owned != null) Equipment.ownedAround(ideal, owned, currentWeight, !allowCurrent) else positiveGridAround(ideal, step, currentWeight, !allowCurrent)).toMutableList()
            if (allowCurrent && currentWeight !in grid) grid += currentWeight
            grid.forEach { w -> candidates += C(w, r, abs(est(w, r) - target1RM), abs(r - upper)) }
        }
        if (candidates.isEmpty()) repValues.forEach { r -> candidates += C(currentWeight, r, abs(est(currentWeight, r) - target1RM), abs(r - upper)) }
        val best = candidates.sortedWith(compareBy<C> { it.error }.thenBy { it.repChange }.thenByDescending { it.weight }.thenByDescending { it.reps }).firstOrNull() ?: return null
        return DeloadCandidate(best.weight, best.reps, target1RM)
    }

    // ----- Reading history -----

    /** Reduce one past session to what a rule needs; a session without its own target is judged by [fallback]. */
    fun read(entry: PastEntry, fallback: Slot): SessionRead {
        val own = entry.target
        val mode = own?.mode ?: fallback.mode
        val logged = entry.workUnits()
        val rowGoals = if (mode == LogMode.REPS && own?.rowReps?.isNotEmpty() == true) own.rowReps.map { max(0, it) } else null
        val plannedRows = rowGoals?.size ?: own?.sets ?: logged.size
        val enough = logged.size >= plannedRows
        val sets = if (own != null) logged.take(max(1, plannedRows)) else logged
        val assisted = own?.assisted ?: fallback.assisted
        val doneW = sets.filter { it.done }.map { it.weight }
        val weight = if (assisted) doneW.filter { it > 0 }.minOrNull() ?: 0.0 else max(0.0, doneW.maxOrNull() ?: 0.0)
        val routineId = own?.routineId ?: entry.routineId
        if (mode == LogMode.TIME) {
            val goal = own?.sec ?: fallback.sec ?: 0
            val held = sets.map { if (it.done) it.sec else 0 }
            return SessionRead(mode, routineId, own?.planned, own, goal, emptyList(), held, weight, goal > 0 && enough && held.isNotEmpty() && held.all { it >= goal })
        }
        val goal = rowGoals?.maxOrNull() ?: own?.reps ?: (if (own == null) fallback.reps else null) ?: 0
        val step = own?.backoffStep ?: 0.0
        val top = if (step > 0 && sets.isNotEmpty()) sets[0].weight else 0.0
        fun heavyEnough(s: WorkUnit, k: Int) = top <= 0 || k == 0 || s.weight >= Backoff.at(top, k, step) - 0.05
        val reps = sets.mapIndexed { k, s -> if (s.done && heavyEnough(s, k)) s.reps else 0 }
        val ok = goal > 0 && enough && reps.isNotEmpty() && reps.withIndex().all { (k, r) -> r >= (rowGoals?.getOrNull(k) ?: goal) }
        return SessionRead(mode, routineId, own?.planned, own, goal, reps, emptyList(), weight, ok)
    }

    /** The routine's own sessions of this exercise, or the whole history when it has none yet (openGym #216). */
    fun sessionsFor(history: List<PastEntry>, slot: Slot): List<SessionRead> {
        val counted = history.filter { e -> !e.excluded && e.sets.any { it.done && !it.warmup } }
        val own = slot.routineId?.let { rid -> counted.filter { (it.target?.routineId ?: it.routineId) == rid } }.orEmpty()
        return (own.ifEmpty { counted }).map { read(it, slot) }
    }

    private fun tripleActive(s: SessionRead): Int {
        val rows = s.target?.rowReps
        if (rows.isNullOrEmpty()) return s.low
        if (rows.all { it == rows[0] }) return rows.indices.minOf { s.reps.getOrElse(it) { 0 } }
        return s.reps.getOrElse(rows.size - 1) { 0 }
    }

    private fun sameRows(a: SessionRead, b: SessionRead) = a.target?.rowReps == b.target?.rowReps

    /**
     * Misses in a row, counting back from the latest. A change of weight or of plan ends the streak;
     * under double / triple progression, beating the best at this weight is progress, not a stall.
     */
    fun stallCount(sessions: List<SessionRead>, policy: ProgressionPolicy): Int {
        var n = 0
        for (i in sessions.indices.reversed()) {
            val s = sessions[i]
            if (s.ok) break
            if (i < sessions.lastIndex && s.weight != sessions[i + 1].weight) break
            val p = s.planned
            val q = sessions.getOrNull(i + 1)?.planned
            if (i < sessions.lastIndex && p != null && q != null && !p.samePlan(q)) break
            if (policy == ProgressionPolicy.DOUBLE) {
                val run = (i - 1 downTo 0).asSequence().map { sessions[it] }.takeWhile { it.weight == s.weight }.map { it.low }.toList()
                if (run.isNotEmpty() && s.low > run.max()) break
            }
            if (policy == ProgressionPolicy.TRIPLE) {
                val run = (i - 1 downTo 0).asSequence().map { sessions[it] }.takeWhile { it.weight == s.weight && sameRows(it, s) }.map(::tripleActive).toList()
                if (run.isNotEmpty() && tripleActive(s) > run.max()) break
            }
            n++
        }
        return n
    }

    // ----- The next prescription -----

    fun next(slot: Slot, history: List<PastEntry>, owned: List<Double>?): Prescription {
        val mode = slot.mode
        val policy = slot.policy
        if (policy == ProgressionPolicy.OFF) return Prescription(policy, Prescription.Kind.OFF)
        val inc = slot.inc
        val assisted = slot.assisted
        val bells = if (mode == LogMode.REPS && !assisted) owned?.takeIf { it.isNotEmpty() } else null
        fun harder(w: Double, step: Double): Double = when {
            assisted -> max(0.0, addStep(w, -step, inc))
            bells != null -> Equipment.ownedUp(bells, w, if (step > inc) 2 else 1) ?: w
            else -> addStep(w, step, inc)
        }
        fun easier(w: Double): Double = when {
            assisted -> addStep(w, inc, inc)
            bells != null -> Equipment.ownedDeload(bells, w, DELOAD_FACTOR)
            else -> deloadTo(w, inc)
        }
        fun topped(w: Double) = bells != null && Equipment.ownedUp(bells, w) == null
        fun toppedOut(w: Double, reps: Int? = null) =
            Prescription(policy, Prescription.Kind.HOLD, weightKg = w, reps = reps, why = tr("架子已经不够用了：你最重的哑铃是 ${n(w)} kg，所以重量不变。", "You've outgrown the rack: your heaviest dumbbell is ${n(w)} kg, so the weight stays."))

        val sessions = sessionsFor(history, slot).filter { it.mode == mode }
        val last = sessions.lastOrNull()
        val triple = policy == ProgressionPolicy.TRIPLE && mode == LogMode.REPS
        val range3 = normalizeRepRange(slot.reps ?: 10, slot.repsMin, slot.repStep)
        val setsMin = max(1, slot.sets)
        val setsMax = max(setsMin, min(MAX_TRIPLE_SETS, slot.config.setsMax ?: setsMin))
        fun startRows(reps: Int) = List(setsMin) { reps }

        if (last == null) {
            val why = tr("还没有记录，这次训练就是基准。", "No history yet, so this workout sets the baseline.")
            return if (triple) {
                Prescription(policy, Prescription.Kind.FIRST, reps = range3.repsMin, sets = setsMin, rowReps = startRows(range3.repsMin), why = why)
            } else {
                Prescription(policy, Prescription.Kind.FIRST, why = why)
            }
        }

        // Start again from the plan when the last session was built from a different one.
        val borrowed = slot.routineId != null && last.routineId != slot.routineId
        val changed = last.planned?.let { !it.samePlan(slot.planned()) } ?: borrowed
        if (changed) {
            val why = if (borrowed) tr("第一次练这个训练日，所以从它自己的目标开始。", "First time on this training day, so it starts from its own targets.") else tr("计划已更改，所以从你的新目标开始。", "The plan changed, so it starts from your new targets.")
            val set = slot.weight?.takeIf { it > 0 && last.planned != null && last.planned.weight != it }
            if (mode == LogMode.TIME) return Prescription(policy, Prescription.Kind.HOLD, weightKg = set, sec = slot.sec ?: last.goal.takeIf { it > 0 }, why = why)
            if (set == null && last.weight <= 0 && slot.climbsReps) return Prescription(policy, Prescription.Kind.HOLD, weightKg = 0.0, reps = slot.reps, why = why)
            val held = set ?: last.weight.takeIf { it > 0 } ?: slot.weight?.takeIf { it > 0 }
            if (triple) {
                val aim = if (set != null) range3.repsMin else min(range3.reps, max(range3.repsMin, last.low + slot.repStep))
                return Prescription(policy, Prescription.Kind.HOLD, weightKg = held, reps = aim, sets = setsMin, rowReps = startRows(aim), why = why)
            }
            if (policy == ProgressionPolicy.DOUBLE) {
                val range = normalizeRepRange(slot.reps ?: last.goal.takeIf { it > 0 } ?: 10, slot.repsMin, slot.repStep)
                val aim = if (set != null) range.repsMin else min(range.reps, max(range.repsMin, last.low + slot.repStep))
                return Prescription(policy, Prescription.Kind.HOLD, weightKg = held, reps = aim, why = why)
            }
            return Prescription(policy, Prescription.Kind.HOLD, weightKg = held, reps = slot.reps, why = why)
        }

        val stalls = stallCount(sessions, policy)
        val deloadAt = deloadAfter(policy)

        if (mode == LogMode.TIME) {
            val goal = last.goal.takeIf { it > 0 } ?: slot.sec ?: 0
            if (last.ok) {
                val sec = goal + inc.toInt()
                return Prescription(policy, Prescription.Kind.UP, sec = sec, why = tr("每组都撑满了时长。目标增加 ${inc.toInt()} 秒。", "You held the full time on every set. Target up ${inc.toInt()} s."))
            }
            if (stalls >= deloadAt) {
                val sec = deloadTo(goal.toDouble(), 5.0).toInt()
                return Prescription(policy, Prescription.Kind.DELOAD, sec = sec, why = tr("连续 $stalls 次没撑满。回到 $sec 秒，重新积累。", "Missed the time $stalls times in a row. Back to $sec s to build up again."))
            }
            return Prescription(policy, Prescription.Kind.HOLD, sec = goal, why = tr("上次差了一点。再来一次同样的目标。", "Just short last time. Same target again."))
        }

        val w = last.weight
        // Bodyweight work progresses in reps, then sets.
        if (w <= 0 && slot.climbsReps) {
            val goal = last.goal.takeIf { it > 0 } ?: slot.reps ?: 0
            val planSets = max(1, slot.sets)
            val reached = if (last.planned != null) max(planSets, last.target?.sets ?: 0) else planSets
            val keep = if (reached > planSets) reached else null
            if (!last.ok || goal <= 0) {
                return Prescription(policy, Prescription.Kind.HOLD, weightKg = 0.0, reps = goal.takeIf { it > 0 }, sets = keep, why = tr("徒手动作：保持同样的目标，直到每组都做干净。", "Bodyweight exercise: same target until every set is clean."))
            }
            val top = slot.config.repsCeiling ?: 0
            if (top > 0 && goal >= top) {
                val sets = reached + 1
                val bottom = max(1, min(slot.reps ?: top, top))
                if (sets <= MAX_BW_SETS) return Prescription(policy, Prescription.Kind.UP, weightKg = 0.0, reps = bottom, sets = sets, why = tr("每组都做到 $goal 次！加一组，次数回到 $bottom。", "Hit $goal reps on every set! Add a set, reps back to $bottom."))
                return Prescription(policy, Prescription.Kind.HOLD, weightKg = 0.0, reps = goal, sets = keep, why = tr("${sets - 1} 组 × $goal 次。该加重量或换个更难的变式了。", "${sets - 1} sets × $goal reps. Time to add weight or move to a harder variation."))
            }
            val next = goal + slot.repStep
            return Prescription(policy, Prescription.Kind.UP, weightKg = 0.0, reps = next, sets = keep, why = tr("徒手动作：上次每次都完成了，这次冲 $next 次。", "Bodyweight exercise: you got every rep last time, so go for $next."))
        }
        if (w <= 0) {
            return Prescription(policy, Prescription.Kind.HOLD, weightKg = slot.weight?.takeIf { it > 0 }, why = tr("上次没有记录重量。填上你实际举的重量，渐进就从那里接手。", "No weight was logged last time. Enter what you actually lifted and progression picks up from there."))
        }

        fun epleyDeload(): Prescription? {
            if (assisted || (policy != ProgressionPolicy.LINEAR && policy != ProgressionPolicy.DOUBLE)) return null
            if (slot.bodyweight || slot.config.intensifier?.type == Intensifier.Type.RESTPAUSE) return null
            val prev = last.target
            val targetReps = prev?.reps ?: slot.reps ?: return null
            val c = selectDeloadCandidate(
                currentWeight = w,
                targetWeight = prev?.weight ?: slot.weight ?: w,
                targetReps = targetReps,
                step = inc,
                factor = slot.deloadFactor,
                repsMin = if (policy == ProgressionPolicy.DOUBLE) prev?.repsMin ?: slot.repsMin else null,
                perSide = slot.perSide,
                owned = bells,
            ) ?: return null
            val why = if (c.weight >= w) {
                tr("已停滞 $stalls 次训练。保持 ${n(c.weight)} kg，改做 ${c.reps} 次。", "Stalled for $stalls workouts. Stay at ${n(c.weight)} kg and do ${c.reps} reps.")
            } else {
                tr("已停滞 $stalls 次训练。按估算 1RM 减载到 ${n(c.weight)} kg × ${c.reps} 次。", "Stalled for $stalls workouts. Deload by estimated 1RM to ${n(c.weight)} kg × ${c.reps}.")
            }
            return Prescription(policy, Prescription.Kind.DELOAD, weightKg = c.weight, reps = c.reps, sets = slot.sets, why = why)
        }

        if (triple) {
            val top = range3.reps
            val bottom = range3.repsMin
            val step = slot.repStep
            val rows = last.target?.rowReps?.takeIf { it.isNotEmpty() }?.map { max(0, it) }
                ?: List(min(setsMax, max(setsMin, last.target?.sets ?: setsMin))) { min(top, max(bottom, last.target?.reps ?: last.goal.takeIf { g -> g > 0 } ?: bottom)) }
            fun out(kind: Prescription.Kind, weight: Double, next: List<Int>, why: String) =
                Prescription(policy, kind, weightKg = weight, reps = next[0], sets = next.size, rowReps = next, why = why)
            if (stalls >= deloadAt) {
                var dw: Double? = null
                if (!assisted) {
                    val target1RM = deloadTarget1RM(w, rows.max(), slot.deloadFactor, slot.perSide)
                    val ideal = target1RM?.let { it / (1 + (if (slot.perSide) bottom / 2.0 else bottom.toDouble()) / 30) }
                    val grid = ideal?.let { positiveGridAround(it, inc, w, true) }.orEmpty()
                    if (grid.isNotEmpty() && ideal != null) dw = grid.minBy { abs(it - ideal) }
                }
                val d = dw ?: easier(w)
                return out(
                    Prescription.Kind.DELOAD, d, startRows(bottom),
                    if (assisted) tr("已停滞 $stalls 次训练。回到 ${n(d)} kg 助力，从 $setsMin 组 × $bottom 次重新开始。", "Stalled for $stalls workouts. Back to ${n(d)} kg of assistance, restarting at $setsMin sets × $bottom.")
                    else tr("已停滞 $stalls 次训练。减载到 ${n(d)} kg，从 $setsMin 组 × $bottom 次重新开始。", "Stalled for $stalls workouts. Deload to ${n(d)} kg, restarting at $setsMin sets × $bottom."),
                )
            }
            if (!last.ok) {
                return out(
                    Prescription.Kind.HOLD, w, rows,
                    if (stalls == 0) tr("没完全达标，但次数比之前多。同样的组数和次数再来一次。", "Not quite there, but more reps than before. Same sets and reps again.")
                    else tr("上次次数没做够。同样的组数和次数再来一次（还剩 ${deloadAt - stalls}/$deloadAt 次）。", "Came up short on reps last time. Same sets and reps again (${deloadAt - stalls}/$deloadAt tries left)."),
                )
            }
            val got = rows.mapIndexed { k, r -> min(top, max(r, last.reps.getOrElse(k) { 0 })) }
            fun climb(v: Int) = min(top, max(bottom, v + step))
            val count = got.size
            val baseLow = got.take(min(count, setsMin)).min()
            if (count <= setsMin && baseLow < top) {
                val aim = climb(baseLow)
                return out(Prescription.Kind.HOLD, w, List(max(count, setsMin)) { aim }, tr("同样的重量，每组目标 $aim 次。", "Same weight, aim for $aim reps a set."))
            }
            val active = got[count - 1]
            if (count > setsMin && active < top) {
                val aim = climb(active)
                return out(Prescription.Kind.HOLD, w, got.dropLast(1).map { top } + aim, tr("同样的重量，最后一组目标 $aim 次。", "Same weight, aim for $aim reps on the last set."))
            }
            if (count < setsMax) return out(Prescription.Kind.UP, w, got.map { top } + bottom, tr("每组都做到 $top 次！加一组，做 $bottom 次。", "Hit $top reps on every set! Add a set of $bottom."))
            val up = harder(w, inc)
            return out(
                Prescription.Kind.UP, up, startRows(bottom),
                if (assisted) tr("全部 $count 组都到了区间上限。少 ${n(inc)} kg 助力，回到 $setsMin 组 × $bottom 次。", "All $count sets reached the top of the range. ${n(inc)} kg less assistance, back to $setsMin sets × $bottom.")
                else tr("全部 $count 组都到了区间上限。加 ${n(round2(up - w))} kg，回到 $setsMin 组 × $bottom 次。", "All $count sets reached the top of the range. Add ${n(round2(up - w))} kg, back to $setsMin sets × $bottom."),
            )
        }

        if (policy == ProgressionPolicy.DOUBLE) {
            val range = normalizeRepRange(slot.reps ?: last.goal.takeIf { it > 0 } ?: 10, slot.repsMin, slot.repStep)
            val top = range.reps
            val bottom = range.repsMin
            if (last.ok && last.low >= top) {
                if (topped(w)) return toppedOut(w, top)
                val up = harder(w, inc)
                return Prescription(
                    policy, Prescription.Kind.UP, weightKg = up, reps = bottom,
                    why = if (assisted) tr("每组都做到次数上限。助力减少 ${n(inc)} kg，次数回到 $bottom。", "Hit the top of the range on every set. ${n(inc)} kg less assistance, reps back to $bottom.") else tr("每组都做到次数上限。加 ${n(round2(up - w))} kg，次数回到 $bottom。", "Hit the top of the range on every set. Add ${n(round2(up - w))} kg, reps back to $bottom."),
                )
            }
            if (stalls >= deloadAt) {
                epleyDeload()?.let { return it }
                val dw = easier(w)
                return Prescription(
                    policy, Prescription.Kind.DELOAD, weightKg = dw, reps = bottom,
                    why = if (assisted) tr("已停滞 $stalls 次。回到 ${n(dw)} kg 助力，再重新往上加。", "Stalled $stalls times. Back to ${n(dw)} kg of assistance to build up again.") else tr("已停滞 $stalls 次训练。减载到 ${n(dw)} kg。", "Stalled for $stalls workouts. Deload to ${n(dw)} kg."),
                )
            }
            val aim = min(top, max(bottom, last.low + slot.repStep))
            return Prescription(policy, Prescription.Kind.HOLD, weightKg = w, reps = aim, why = tr("同样的重量，这次目标 $aim 次。", "Same weight, aim for $aim reps this time."))
        }

        // Linear and Greyskull.
        if (last.ok) {
            val dbl = policy == ProgressionPolicy.GREYSKULL && last.goal > 0 && last.amrap >= last.goal * 2
            if (topped(w)) return toppedOut(w)
            val up = harder(w, if (dbl) inc * 2 else inc)
            val by = round2(up - w)
            return Prescription(
                policy, Prescription.Kind.UP, weightKg = up,
                why = when {
                    dbl -> tr("最后一组做了 ${last.amrap} 次，是目标的两倍！加倍上调 ${n(abs(by))} kg。", "${last.amrap} reps on the last set, double the target! Up ${n(abs(by))} kg, twice the usual jump.")
                    assisted -> tr("上次每次都完成了。助力减少 ${n(abs(by))} kg。", "You got every rep last time. ${n(abs(by))} kg less assistance.")
                    else -> tr("上次每次都完成了。加 ${n(by)} kg。", "You got every rep last time. Add ${n(by)} kg.")
                },
            )
        }
        if (stalls >= deloadAt) {
            epleyDeload()?.let { return it }
            val dw = easier(w)
            return Prescription(
                policy, Prescription.Kind.DELOAD, weightKg = dw,
                why = when {
                    assisted -> tr("次数没做够。先用 ${n(dw)} kg 助力，慢慢练回来。", "Came up short on reps. Use ${n(dw)} kg of assistance for now and work back up.")
                    stalls > 1 -> tr("连续 $stalls 次没做够次数。回到 ${n(dw)} kg，重新往上练。", "Came up short $stalls times in a row. Back to ${n(dw)} kg to work up again.")
                    else -> tr("次数没做够。回到 ${n(dw)} kg，重新往上练。", "Came up short on reps. Back to ${n(dw)} kg to work up again.")
                },
            )
        }
        return Prescription(policy, Prescription.Kind.HOLD, weightKg = w, why = tr("上次次数没做够。再用同样的重量（还剩 ${deloadAt - stalls}/$deloadAt 次）。", "Came up short on reps last time. Same weight again (${deloadAt - stalls}/$deloadAt tries left)."))
    }

    private fun round2(v: Double) = round(v * 100) / 100

    private fun n(v: Double): String = app.kilo.domain.NumberText.oneDecimalTrim(v)
}

/** Back-off sets: each work set one step lighter than the one before (openGym lib/backoff.js). */
object Backoff {
    fun at(top: Double, k: Int, step: Double): Double {
        if (top <= 0 || step <= 0 || k <= 0) return top
        val raw = top - k * step
        val onGrid = abs(top - round(top / step) * step) <= 0.1
        val v = if (onGrid) round1(round(raw / step) * step) else round1(raw)
        return max(min(top, step), v)
    }

    fun weights(top: Double, n: Int, step: Double): List<Double> = List(max(0, n)) { at(top, it, step) }
}
