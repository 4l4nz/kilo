package app.kilo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BodyMetricsTest {
    @Test
    fun bmiAndClass() {
        val bmi = BodyMetrics.bmi(74.1, 178.0)
        assertEquals(23.39, bmi, 0.01)
        assertEquals(BmiClass.NORMAL, BodyMetrics.bmiClass(bmi))
        assertEquals(BmiClass.UNDER, BodyMetrics.bmiClass(18.4))
        assertEquals(BmiClass.OVER, BodyMetrics.bmiClass(24.0))
        assertEquals(BmiClass.OBESE, BodyMetrics.bmiClass(28.0))
    }

    @Test
    fun healthyRangeForHeight() {
        val r = BodyMetrics.healthyRange(178.0)
        assertEquals(58.6, r.start, 0.05)
        assertEquals(75.7, r.endInclusive, 0.05)
    }

    @Test
    fun weeklyRateUsesTrendOverFourWeeks() {
        val daily = (0..28).map { DayWeight(it, 76.0 - it * (0.5 / 7)) }
        assertEquals(-0.5, BodyMetrics.weeklyRate(daily, today = 28)!!, 0.01)
    }

    @Test
    fun weeklyRateNeedsAWeekOfHistory() {
        val daily = listOf(DayWeight(10, 75.0), DayWeight(14, 74.6))
        assertNull(BodyMetrics.weeklyRate(daily, today = 14))
    }

    @Test
    fun weeksToTargetOnlyWhenMovingTowardIt() {
        assertEquals(12.2, BodyMetrics.weeksToTarget(74.1, 68.0, -0.5)!!, 1e-9)
        assertNull(BodyMetrics.weeksToTarget(74.1, 68.0, 0.2))
        assertEquals(0.0, BodyMetrics.weeksToTarget(68.0, 68.0, -0.5))
    }
}
