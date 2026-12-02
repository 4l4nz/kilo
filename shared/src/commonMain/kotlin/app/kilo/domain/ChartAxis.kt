package app.kilo.domain

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A value axis: grid lines every [step] from [lo] to [hi]. */
data class ChartAxis(val lo: Double, val hi: Double, val step: Double) {
    val lines: Int get() = ((hi - lo) / step + 0.5).toInt()

    companion object {
        private val STEPS = listOf(0.2, 0.5, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0)

        /**
         * An axis that hugs [min]..[max] so small changes in weight stay visible. It spans at least
         * [minSpread] and lands on round steps. A [goal] joins only when it widens the axis by half
         * at most; a distant goal is left outside for the chart to point at.
         */
        fun hugging(min: Double, max: Double, goal: Double? = null, minSpread: Double = 0.5): ChartAxis {
            val base = fit(min, max, minSpread)
            if (goal == null || goal in base.lo..base.hi) return base
            val withGoal = base.copy(
                lo = min(base.lo, floor(goal / base.step + 1e-9) * base.step),
                hi = max(base.hi, ceil(goal / base.step - 1e-9) * base.step),
            )
            return if (withGoal.hi - withGoal.lo <= (base.hi - base.lo) * 1.5 + 1e-9) withGoal else base
        }

        private fun fit(a: Double, b: Double, minSpread: Double): ChartAxis {
            val spread = max(b - a, minSpread)
            val mid = (a + b) / 2
            val pad = spread * 0.18
            val lo0 = mid - spread / 2 - pad
            val hi0 = mid + spread / 2 + pad
            val raw = (hi0 - lo0) / 4
            val step = STEPS.firstOrNull { it >= raw - 1e-9 } ?: (ceil(raw / 100) * 100)
            return ChartAxis(floor(lo0 / step + 1e-9) * step, ceil(hi0 / step - 1e-9) * step, step)
        }
    }
}
