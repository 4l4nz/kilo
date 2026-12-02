package app.kilo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MealPlannerTest {
    private val daily = Nutrition(1800.0, 145.0, 192.0, 50.0)

    @Test
    fun emptyDaySplitsByShares() {
        val t = MealPlanner.targets(daily, emptyMap(), recommend = true)
        val breakfast = t.getValue(MealSlot.BREAKFAST)
        assertEquals(450.0, breakfast.planned.kcal, 1e-9)
        assertEquals(450.0, breakfast.recommended!!.kcal, 1e-9)
        assertEquals(36.25, breakfast.recommended!!.proteinG, 1e-9)
        assertEquals(12.5, breakfast.recommended!!.fatG, 1e-9)
        assertEquals(630.0, t.getValue(MealSlot.LUNCH).recommended!!.kcal, 1e-9)
    }

    @Test
    fun loggedMealMovesTheRestOfTheDay() {
        val t = MealPlanner.targets(daily, mapOf(MealSlot.BREAKFAST to Nutrition(413.0, 30.0, 35.0, 17.0)), recommend = true)
        assertNull(t.getValue(MealSlot.BREAKFAST).recommended)
        assertEquals(450.0, t.getValue(MealSlot.BREAKFAST).planned.kcal, 1e-9)
        // 1387 kcal left over lunch/dinner/snack = 0.35/0.30/0.10
        assertEquals(1387.0 * 0.35 / 0.75, t.getValue(MealSlot.LUNCH).recommended!!.kcal, 1e-9)
        assertEquals(33.0 * 0.30 / 0.75, t.getValue(MealSlot.DINNER).recommended!!.fatG, 1e-9)
    }

    @Test
    fun overBudgetRecommendsNothingMore() {
        val t = MealPlanner.targets(daily, mapOf(MealSlot.LUNCH to Nutrition(2000.0, 160.0, 200.0, 60.0)), recommend = true)
        val dinner = assertNotNull(t.getValue(MealSlot.DINNER).recommended)
        assertEquals(0.0, dinner.kcal, 1e-9)
        assertEquals(0.0, dinner.fatG, 1e-9)
    }

    @Test
    fun pastDaysOnlyShowThePlan() {
        val t = MealPlanner.targets(daily, emptyMap(), recommend = false)
        assertNull(t.getValue(MealSlot.DINNER).recommended)
        assertEquals(540.0, t.getValue(MealSlot.DINNER).planned.kcal, 1e-9)
    }

    @Test
    fun kcalRoundsToTens() {
        assertEquals(650, MealPlanner.roundKcal(647.3))
        assertEquals(180, MealPlanner.roundKcal(184.9))
    }
}
