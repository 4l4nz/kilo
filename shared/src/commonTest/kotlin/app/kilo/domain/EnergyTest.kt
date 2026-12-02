package app.kilo.domain

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnergyTest {
    // The reference profile used throughout the PRD and the UI mockups.
    private val reference = PlanInput(
        sex = Sex.MALE,
        ageYears = 28,
        heightCm = 178.0,
        weightKg = 72.4,
        activity = ActivityLevel.LIGHT,
        goal = GoalType.LOSE,
        ratePerWeekKg = 0.5,
        targetWeightKg = 68.0,
    )

    @Test
    fun bmrMatchesMifflinStJeor() {
        assertEquals(1701.5, Energy.bmr(Sex.MALE, 72.4, 178.0, 28), 1e-9)
        assertEquals(1535.5, Energy.bmr(Sex.FEMALE, 72.4, 178.0, 28), 1e-9)
    }

    @Test
    fun referencePlanMatchesMockup() {
        val plan = Energy.plan(reference)
        assertEquals(1702, plan.bmr)
        assertEquals(2340, plan.expenditure)
        assertEquals(1800, plan.budget)
        assertEquals(-540, plan.adjustment)
        assertEquals(Macros(proteinG = 145, carbsG = 192, fatG = 50), plan.macros)
        assertFalse(plan.belowFloor)
        assertEquals(8.8, plan.weeksToGoal!!, 1e-9)
    }

    @Test
    fun macrosNeverExceedBudget() {
        for (budget in listOf(1200, 1500, 1800, 2600, 3400)) {
            val m = Energy.macrosFor(budget, 80.0, GoalType.GAIN)
            assertTrue(m.proteinG * 4 + m.carbsG * 4 + m.fatG * 9 <= budget + 4, "budget $budget gave $m")
        }
    }

    @Test
    fun maintainHasNoDeficitAndNoGoalDate() {
        val plan = Energy.plan(reference.copy(goal = GoalType.MAINTAIN))
        assertEquals(2350, plan.budget) // 2339.6 rounded to the nearest 50
        assertNull(plan.weeksToGoal)
    }

    @Test
    fun floorIsFlaggedNotClamped() {
        val plan = Energy.plan(
            reference.copy(sex = Sex.FEMALE, weightKg = 52.0, heightCm = 158.0, activity = ActivityLevel.SEDENTARY, ratePerWeekKg = 0.75),
        )
        assertTrue(plan.belowFloor)
        assertEquals(1200, plan.floor)
        assertTrue(plan.budget < 1200)
    }

    @Test
    fun dayEnergyCountsTheWholeDayFromTheMorning() {
        val day = DayEnergyCalculator.compute(
            DayEnergyInput(budget = 1800, intakeKcal = 1099, exerciseKcal = 0, bmr = 1701.5, expenditure = 1701.5 * 1.375, trainingKcal = 0),
        )
        assertEquals(701, day.remaining)
        assertEquals(1800, day.budgetNow)
        assertTrue(abs(day.intakeRatio - 0.6106f) < 0.001f)
        // The plan's whole day: resting 1702 + daily life 638, before any training.
        assertEquals(1702, day.bmrDay)
        assertEquals(638, day.activityKcal)
        assertEquals(2340, day.projectedDay)
        assertEquals(1241, day.gap)
        assertEquals(540, day.targetGap)
    }

    @Test
    fun trainingRaisesBudgetBurnAndGapTogether() {
        val day = DayEnergyCalculator.compute(DayEnergyInput(1800, 1099, 312, 1701.5, 2339.6, 312))
        assertEquals(1013, day.remaining)
        assertEquals(2112, day.budgetNow)
        assertEquals(2652, day.projectedDay)
        assertEquals(312, day.trainingKcal)
        assertEquals(638, day.activityKcal)
        // Still eating 540 under the day's burn on top of the earned 312: the plan's deficit holds.
        assertEquals(day.remaining + day.targetGap, day.gap)
    }

    @Test
    fun overBudgetGoesPastOneLap() {
        val day = DayEnergyCalculator.compute(DayEnergyInput(1650, 1908, 0, 1675.0, 1675.0 * 1.2, 0))
        assertEquals(-258, day.remaining)
        assertTrue(day.intakeRatio > 1f)
        assertEquals(102, day.gap)
    }
}
