package app.kilo.domain

import app.kilo.ai.FoodPrompt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DraftCorrectionTest {
    private val dumplings = DraftItem(
        key = 1, name = "水饺(猪肉白菜)", amountLabel = "1 盘(约 12 个)", grams = 280.0, baseGrams = 280.0,
        base = Nutrition(619.0, 25.0, 73.0, 25.0), confidence = 0.8, origin = DraftOrigin.LIBRARY, foodId = 7,
    )

    @Test
    fun handCorrectionSetsTheNewBaseAndUnlinksARenamedFood() {
        val fixed = dumplings.corrected("水饺(猪肉韭菜)", 300.0, Nutrition(660.0, 27.0, 78.0, 27.0))
        assertEquals("水饺(猪肉韭菜)", fixed.name)
        assertEquals(660.0, fixed.nutrition.kcal, 0.01)
        assertNull(fixed.foodId)
        assertNull(fixed.amountLabel)
        assertEquals(DraftOrigin.ESTIMATE, fixed.origin)
        // Further weight changes scale from what was typed.
        assertEquals(330.0, fixed.withGrams(150.0).nutrition.kcal, 0.01)
    }

    @Test
    fun keepingNameAndWeightKeepsLinkAndLabel() {
        val fixed = dumplings.corrected("水饺(猪肉白菜)", 280.0, Nutrition(600.0, 25.0, 70.0, 24.0))
        assertEquals(7L, fixed.foodId)
        assertEquals("1 盘(约 12 个)", fixed.amountLabel)
    }

    @Test
    fun revisionPromptCarriesTheListAndTheCorrection() {
        val text = FoodPrompt.revision(null, listOf(dumplings), "其实是猪肉韭菜馅，15 个")
        assertTrue("水饺(猪肉白菜)(1 盘(约 12 个)) 280 g,619 千卡" in text, text)
        assertTrue("我的更正:其实是猪肉韭菜馅，15 个" in text, text)
    }
}
