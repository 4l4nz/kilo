package app.kilo.data

import app.kilo.sources.ScaleReadingProcessor
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class MeasurementMergeTest {
    private val t0 = Instant.parse("2026-11-22T07:30:00Z")
    private val priority = SourceSettings.DEFAULT_PRIORITY

    private fun incoming(source: MeasurementSource, kg: Double = 72.4, at: Instant = t0, composition: Composition = Composition.EMPTY) =
        ImportedMeasurement(at, kg, source, "x", composition)

    private fun stored(id: Long, source: MeasurementSource, kg: Double = 72.4, at: Instant = t0, composition: Composition = Composition.EMPTY) =
        MeasurementMerge.Stored(id, at, kg, source, composition)

    @Test
    fun insertsWhenNothingNearby() {
        val far = stored(1, MeasurementSource.MANUAL, at = t0 - 30.minutes)
        assertEquals(MergePlan.Insert(incoming(MeasurementSource.HEALTH_CONNECT), emptyList()), MeasurementMerge.plan(incoming(MeasurementSource.HEALTH_CONNECT), listOf(far), priority, 10))
    }

    @Test
    fun higherPriorityReplacesAndKeepsComposition() {
        val hc = stored(1, MeasurementSource.HEALTH_CONNECT, at = t0 - 3.minutes, composition = Composition(bmrKcal = 1600))
        val manual = stored(2, MeasurementSource.MANUAL, kg = 72.6, at = t0 + 2.minutes, composition = Composition(bodyFatPct = 20.0))
        val scale = incoming(MeasurementSource.BLUETOOTH, composition = Composition(bodyFatPct = 21.0, muscleKg = 54.0))
        val plan = assertIs<MergePlan.Insert>(MeasurementMerge.plan(scale, listOf(hc, manual), priority, 10))
        assertEquals(setOf(1L, 2L), plan.replaceIds.toSet())
        assertEquals(Composition(bodyFatPct = 21.0, muscleKg = 54.0, bmrKcal = 1600), plan.record.composition)
    }

    @Test
    fun lowerPrioritySkipsOrFillsGaps() {
        val scale = stored(1, MeasurementSource.BLUETOOTH, composition = Composition(bodyFatPct = 21.0))
        assertEquals(MergePlan.Skip, MeasurementMerge.plan(incoming(MeasurementSource.OPENSCALE), listOf(scale), priority, 10))
        val withBone = incoming(MeasurementSource.OPENSCALE, composition = Composition(bodyFatPct = 19.0, boneKg = 2.9))
        assertEquals(MergePlan.Enrich(1, Composition(bodyFatPct = 21.0, boneKg = 2.9)), MeasurementMerge.plan(withBone, listOf(scale), priority, 10))
    }

    @Test
    fun differentPersonIsNotADuplicate() {
        val partner = stored(1, MeasurementSource.OPENSCALE, kg = 55.0)
        assertIs<MergePlan.Insert>(MeasurementMerge.plan(incoming(MeasurementSource.BLUETOOTH), listOf(partner), priority, 10)).also {
            assertTrue(it.replaceIds.isEmpty())
        }
    }

    @Test
    fun customPriorityAndAiRanksAsManual() {
        val custom = listOf(MeasurementSource.MANUAL, MeasurementSource.HEALTH_CONNECT, MeasurementSource.OPENSCALE, MeasurementSource.BLUETOOTH)
        val ai = stored(1, MeasurementSource.AI)
        assertEquals(MergePlan.Skip, MeasurementMerge.plan(incoming(MeasurementSource.BLUETOOTH), listOf(ai), custom, 10))
        assertIs<MergePlan.Insert>(MeasurementMerge.plan(incoming(MeasurementSource.BLUETOOTH), listOf(ai), priority, 10))
    }

    @Test
    fun windowIsConfigurable() {
        val manual = stored(1, MeasurementSource.MANUAL, at = t0 - 12.minutes)
        assertTrue(assertIs<MergePlan.Insert>(MeasurementMerge.plan(incoming(MeasurementSource.BLUETOOTH), listOf(manual), priority, 10)).replaceIds.isEmpty())
        assertEquals(listOf(1L), assertIs<MergePlan.Insert>(MeasurementMerge.plan(incoming(MeasurementSource.BLUETOOTH), listOf(manual), priority, 15)).replaceIds)
    }

    @Test
    fun priorityParsingKeepsEverySource() {
        assertEquals(SourceSettings.DEFAULT_PRIORITY, SourceSettings.parsePriority(null))
        assertEquals(
            listOf(MeasurementSource.OPENSCALE, MeasurementSource.BLUETOOTH, MeasurementSource.HEALTH_CONNECT, MeasurementSource.MANUAL),
            SourceSettings.parsePriority("OPENSCALE,junk,BLUETOOTH,OPENSCALE"),
        )
    }

    @Test
    fun scaleUserMatching() {
        assertTrue(ScaleReadingProcessor.belongsToUser(73.9, 72.4))
        assertTrue(ScaleReadingProcessor.belongsToUser(105.0, 98.0))
        assertFalse(ScaleReadingProcessor.belongsToUser(55.3, 72.4))
    }
}
