package app.kilo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FoodDraftTest {
    private val rice = DraftItem(
        key = 1,
        name = "米饭",
        amountLabel = "1 碗",
        grams = 200.0,
        baseGrams = 100.0,
        base = Nutrition(116.0, 2.6, 25.9, 0.3),
        confidence = 0.9,
        origin = DraftOrigin.LIBRARY,
    )

    @Test
    fun nutritionScalesWithGrams() {
        assertEquals(232.0, rice.nutrition.kcal, 1e-9)
        assertEquals(51.8, rice.nutrition.carbsG, 1e-9)
        val smaller = rice.withGrams(150.0)
        assertEquals(174.0, smaller.nutrition.kcal, 1e-9)
    }

    @Test
    fun editingWeightDropsLabelAndConfidence() {
        val edited = rice.withGrams(180.0)
        assertNull(edited.amountLabel)
        assertNull(edited.confidence)
        assertEquals(rice, rice.withGrams(200.2))
    }

    @Test
    fun stepSizeFollowsPortion() {
        assertEquals(210.0, rice.step(up = true).grams, 1e-9)
        assertEquals(190.0, rice.step(up = false).grams, 1e-9)
        val small = rice.copy(grams = 20.0)
        assertEquals(15.0, small.step(up = false).grams, 1e-9)
        assertEquals(5.0, small.copy(grams = 5.0).step(up = false).grams, 1e-9)
    }

    @Test
    fun totalAddsItems() {
        val dish = DraftItem(2, "宫保鸡丁", null, 180.0, 180.0, Nutrition(356.0, 28.8, 14.4, 20.5), 0.5, DraftOrigin.ESTIMATE)
        val total = FoodMath.total(listOf(rice, dish))
        assertEquals(588.0, total.kcal, 1e-9)
        assertTrue(dish.lowConfidence)
        assertFalse(rice.lowConfidence)
    }

    @Test
    fun mealFollowsTimeOfDay() {
        assertEquals(MealSlot.BREAKFAST, FoodMath.mealForHour(7))
        assertEquals(MealSlot.LUNCH, FoodMath.mealForHour(12))
        assertEquals(MealSlot.SNACK, FoodMath.mealForHour(15))
        assertEquals(MealSlot.DINNER, FoodMath.mealForHour(19))
        assertEquals(MealSlot.SNACK, FoodMath.mealForHour(23))
    }
}
