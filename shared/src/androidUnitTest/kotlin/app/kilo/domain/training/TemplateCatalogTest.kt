package app.kilo.domain.training

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class TemplateCatalogTest {
    private val catalog = File("src/commonMain/composeResources/files/exercises.json")

    @Test
    fun everyTemplateExerciseIsInTheBundledCatalogue() {
        val root = Json.parseToJsonElement(catalog.readText()).jsonObject
        val ids = root.getValue("exercises").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }.toSet()
        val missing = Templates.all.flatMap { t -> t.routines.flatMap { r -> r.exercises.map { it.exerciseId } } }.filter { it !in ids }
        assertTrue(missing.isEmpty(), "missing: $missing")
        assertTrue(ids.size > 5_000)
    }

    @Test
    fun weekTemplatesPointAtTheirRoutines() {
        Templates.all.filter { it.mode == ScheduleMode.WEEK }.forEach { t ->
            assertTrue(t.days.values.all { it in t.routines.indices }, t.key)
            assertTrue(t.days.size == t.perWeek, t.key)
        }
    }
}
