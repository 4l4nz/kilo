package app.kilo.domain.training

import app.kilo.i18n.tr
import kotlin.math.round

/** RIR / RPE per set (openGym lib/effort.js). Stored on its own scale, coloured by the same bands. */
object Effort {
    enum class Band(val rir: Double, val max: Double, val feel: String) {
        FAILURE(0.0, 0.25, tr("一点不剩，做到力竭", "Nothing left, to failure")),
        HALF(0.5, 0.75, tr("也许还能再做半次", "Maybe half a rep left")),
        ONE(1.0, 1.5, tr("还能再做一次", "One more rep in the tank")),
        TWO(2.0, 2.5, tr("还能再做两次", "Two more reps")),
        THREE(3.0, 3.5, tr("还能再做三次", "Three more reps")),
        EASY(4.0, Double.POSITIVE_INFINITY, tr("轻松，热身区间", "Easy, warm-up range")),
    }

    /** A set's effort in RIR; a set taken to failure is RIR 0 when nothing was rated. */
    fun rirOf(rir: Double?, rpe: Double?, failure: Boolean): Double? = rir ?: rpe?.let { 10 - it } ?: if (failure) 0.0 else null

    fun toScale(scale: EffortScale, rir: Double): Double = round((if (scale == EffortScale.RPE) 10 - rir else rir) * 10) / 10

    fun band(rir: Double?): Band? = rir?.let { r -> Band.entries.firstOrNull { r <= it.max } ?: Band.EASY }

    fun label(scale: EffortScale, rir: Double, tail: Boolean = false): String =
        app.kilo.domain.NumberText.oneDecimalTrim(toScale(scale, rir)) + if (tail) "+" else ""

    fun header(scale: EffortScale) = if (scale == EffortScale.RPE) "RPE" else "RIR"

    fun range(scale: EffortScale): ClosedFloatingPointRange<Double> = if (scale == EffortScale.RPE) 6.0..10.0 else 0.0..10.0
}

/**
 * Supersets: adjacent exercises sharing a group run round by round, resting once after each
 * round (openGym lib/supersetFlow.js).
 */
object Supersets {
    /** Units of consecutive indices sharing a group id; a plain exercise is a unit of one. */
    fun units(groups: List<String?>): List<List<Int>> {
        val out = mutableListOf<MutableList<Int>>()
        groups.forEachIndexed { i, g ->
            val prev = out.lastOrNull()
            if (g != null && i > 0 && groups[i - 1] == g && prev != null) prev += i else out += mutableListOf(i)
        }
        return out
    }

    data class Step(val unitDone: Boolean, val roundDone: Boolean, val nextIdx: Int?)

    /** Where a superset goes after a set of [fromIdx]: the next member with work, and whether the round is over. */
    fun step(hasWork: (Int) -> Boolean, unit: List<Int>, fromIdx: Int): Step? {
        if (unit.size <= 1) return null
        val pos = unit.indexOf(fromIdx)
        if (pos < 0) return null
        if (unit.none(hasWork)) return Step(unitDone = true, roundDone = false, nextIdx = null)
        val wrapped = unit.drop(pos + 1) + unit.take(pos + 1)
        val next = wrapped.firstOrNull(hasWork)
        val roundDone = unit.drop(pos + 1).none(hasWork)
        return Step(false, roundDone, next)
    }

    /** A group rests once after the round: its own rest, else the longest any member asks for. */
    fun restFor(unitRest: Int?, memberRests: List<Int>, fallback: Int): Int {
        if (memberRests.size > 1 && (unitRest ?: 0) > 0) return unitRest!!
        return memberRests.maxOfOrNull { if (it > 0) it else fallback } ?: fallback
    }
}
