package app.kilo.domain

import app.kilo.domain.training.Exercise
import app.kilo.domain.training.MuscleRegions
import app.kilo.domain.training.RecordType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MuscleRegionsTest {
    private fun ex(target: String, secondary: List<String>, bodyPart: String = "chest") =
        Exercise("x", "x", "x", "x", bodyPart, target, secondary, "barbell", "strength", RecordType.WEIGHT_REPS, false)

    @Test
    fun benchPressFillsChestWithHelpers() {
        val h = MuscleRegions.of(ex("pectorals", listOf("triceps", "shoulders")))
        assertEquals(setOf("chest"), h.primary)
        assertEquals(setOf("triceps", "deltoids"), h.secondary)
    }

    @Test
    fun helpersNeverRepeatTheTarget() {
        val h = MuscleRegions.of(ex("delts", listOf("shoulders", "trapezius"), "shoulders"))
        assertEquals(setOf("deltoids"), h.primary)
        assertEquals(setOf("trapezius"), h.secondary)
    }

    @Test
    fun customExercisesFallBackToTheBodyPart() {
        val h = MuscleRegions.of(ex("", emptyList(), "upper legs"))
        assertEquals(setOf("quadriceps", "hamstring", "gluteal"), h.primary)
        assertTrue(MuscleRegions.of(ex("cardiovascular system", emptyList(), "cardio")).isEmpty)
    }
}
