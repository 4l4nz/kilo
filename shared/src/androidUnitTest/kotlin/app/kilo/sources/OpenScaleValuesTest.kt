package app.kilo.sources

import app.kilo.data.Composition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OpenScaleValuesTest {
    @Test
    fun parsesProviderApi3Json() {
        val json = """[
            {"identity":"builtin.weight","unit":"kg","value":72.4},
            {"identity":"builtin.body_fat","unit":"%","value":20.9},
            {"identity":"builtin.water","unit":"%","value":54.2},
            {"identity":"builtin.muscle","unit":"%","value":40.0},
            {"identity":"builtin.bone","unit":"kg","value":2.9},
            {"identity":"builtin.visceral_fat","unit":"","value":9.0},
            {"identity":"builtin.bmr","unit":"kcal","value":1612.4},
            {"identity":"builtin.comment","unit":"","text":"note"},
            {"identity":"ble.ecw","unit":"%","value":21.0}
        ]"""
        val v = OpenScaleValues.parse(json)!!
        assertEquals(72.4, v.weightKg)
        assertEquals(Composition(bodyFatPct = 20.9, muscleKg = 28.96, waterPct = 54.2, boneKg = 2.9, visceralFat = 9.0, bmrKcal = 1612), v.composition().let { it.copy(muscleKg = it.muscleKg?.let { m -> Math.round(m * 100) / 100.0 }) })
    }

    @Test
    fun convertsPoundsAndAbsoluteMuscle() {
        val v = OpenScaleValues.parse("""[{"identity":"builtin.weight","unit":"lb","value":160.0},{"identity":"builtin.muscle","unit":"kg","value":55.0}]""")!!
        assertEquals(72.57, Math.round(v.weightKg!! * 100) / 100.0)
        assertEquals(55.0, v.composition().muscleKg)
    }

    @Test
    fun legacyKeysAndColumns() {
        val v = OpenScaleValues.parse("""[{"key":"WEIGHT","unit":"kg","value":70.1},{"key":"BODY_FAT","unit":"%","value":18.0}]""")!!
        assertEquals(70.1, v.weightKg)
        assertEquals(18.0, v.composition().bodyFatPct)
        val c = OpenScaleValues.fromColumns(70.0, 0.0, null, null).composition()
        assertNull(c.bodyFatPct)
        assertNull(OpenScaleValues.parse("not json"))
    }
}
