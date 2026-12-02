package app.kilo.ai

import app.kilo.data.Food
import app.kilo.data.FoodSource
import app.kilo.domain.DraftOrigin
import app.kilo.domain.MealSlot
import app.kilo.domain.Nutrition
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FoodPromptTest {
    @Test
    fun parsesToolArguments() {
        val parsed = FoodPrompt.parse(
            """{"items":[
                {"name":"米饭","amount":"1 碗","grams":200,"kcal":232,"protein_g":5.2,"carbs_g":51.8,"fat_g":0.6,"confidence":0.9},
                {"name":"宫保鸡丁","grams":"180g","kcal":"356","protein_g":28.8,"carbs_g":14.4,"fat_g":20.5,"confidence":0.55}
              ],"meal":"lunch"}""",
        )!!
        assertEquals(2, parsed.items.size)
        assertEquals(MealSlot.LUNCH, parsed.meal)
        assertEquals("1 碗", parsed.items[0].amountLabel)
        assertEquals(180.0, parsed.items[1].grams, 1e-9)
        assertEquals(356.0, parsed.items[1].nutrition.kcal, 1e-9)
        assertNull(parsed.items[1].amountLabel)
    }

    @Test
    fun parsesFencedJsonInText() {
        val parsed = FoodPrompt.parse("```json\n[{\"name\":\"燕麦拿铁\",\"grams\":360,\"kcal\":168,\"protein_g\":5,\"carbs_g\":24,\"fat_g\":6}]\n```")!!
        assertEquals("燕麦拿铁", parsed.items.single().name)
        assertNull(parsed.meal)
    }

    @Test
    fun rejectsProse() {
        assertNull(FoodPrompt.parse("抱歉,我看不清这张图片。"))
    }

    @Test
    fun libraryMatchUsesLibraryNumbersAndKeepsEstimateOtherwise() = runTest {
        val rice = Food(7, "米饭", Nutrition(116.0, 2.6, 25.9, 0.3), "1 碗", 150.0, false, FoodSource.BUILTIN)
        val guesses = listOf(
            FoodGuess("米饭", "1 碗", 200.0, Nutrition(260.0, 5.0, 56.0, 0.5), 0.9),
            FoodGuess("宫保鸡丁", null, 180.0, Nutrition(356.0, 28.8, 14.4, 20.5), 0.5),
        )
        val drafts = FoodAi.toDrafts(guesses) { name -> if (name == "米饭") rice else null }
        assertEquals(DraftOrigin.LIBRARY, drafts[0].origin)
        assertEquals(232.0, drafts[0].nutrition.kcal, 1e-9)
        assertEquals(7L, drafts[0].foodId)
        assertEquals(DraftOrigin.ESTIMATE, drafts[1].origin)
        assertEquals(356.0, drafts[1].nutrition.kcal, 1e-9)
        assertTrue(drafts[1].lowConfidence)
    }

    @Test
    fun requestCarriesToolAndImage() {
        val body = FoodPrompt.request("m", kotlinx.serialization.json.JsonPrimitive("早餐两个鸡蛋")).toString()
        assertTrue(body.contains("\"record_foods\""))
        assertTrue(body.contains("早餐两个鸡蛋"))
        assertTrue(body.contains("\"system\""))
    }
}
