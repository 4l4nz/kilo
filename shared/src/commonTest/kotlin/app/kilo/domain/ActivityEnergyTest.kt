package app.kilo.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class ActivityEnergyTest {
    private fun day(steps: Int? = null, active: Double? = null, training: Double = 0.0) =
        DayActivity(20_414, steps, active, training, 0, if (training > 0) 1 else 0, emptyList())

    @Test
    fun noDataMeansNothingAddedBack() {
        assertEquals(ActivityKcal.ZERO, ActivityEnergy.compute(null, 72.0, 1650.0, ActivityLevel.LIGHT, 2000))
    }

    @Test
    fun onlyStepsAboveBaselineEarnFood() {
        // 72 kg → 0.0288 kcal per step; LIGHT assumes 6,000 steps
        val r = ActivityEnergy.compute(day(steps = 10_000), 72.0, 1650.0, ActivityLevel.LIGHT, 2000)
        assertEquals(288, r.activityKcal)
        assertEquals(115, r.exerciseKcal)
        assertEquals(0, ActivityEnergy.compute(day(steps = 5_000), 72.0, 1650.0, ActivityLevel.LIGHT, 2000).exerciseKcal)
    }

    @Test
    fun measuredActiveCaloriesWin() {
        // SEDENTARY baseline: 1650 × 0.2 − 10 % of 2000 = 130 kcal
        val r = ActivityEnergy.compute(day(steps = 3_000, active = 400.0), 72.0, 1650.0, ActivityLevel.SEDENTARY, 2000)
        assertEquals(400, r.activityKcal)
        assertEquals(270, r.exerciseKcal)
    }

    @Test
    fun trainingIsAlwaysAddedBack() {
        val r = ActivityEnergy.compute(day(steps = 2_000, training = 320.0), 72.0, 1650.0, ActivityLevel.MODERATE, 2000)
        assertEquals(320, r.trainingKcal)
        assertEquals(320, r.exerciseKcal)
        assertEquals(360.0, ActivityEnergy.metKcal(5.0, 72.0, 60.0), 1e-9)
    }
}
