package app.kilo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChartAxisTest {
    private fun assertAxis(lo: Double, hi: Double, step: Double, axis: ChartAxis) {
        assertEquals(lo, axis.lo, 1e-9)
        assertEquals(hi, axis.hi, 1e-9)
        assertEquals(step, axis.step, 1e-9)
    }

    @Test
    fun smallChangeGetsATightAxis() {
        // 72.0..72.8 used to sit on 71..74; now it fills half the height.
        assertAxis(71.5, 73.0, 0.5, ChartAxis.hugging(72.0, 72.8))
    }

    @Test
    fun widerChangeUsesWholeSteps() {
        assertAxis(78.0, 86.0, 2.0, ChartAxis.hugging(80.0, 85.0))
    }

    @Test
    fun flatReadingsKeepAMinimumSpread() {
        val axis = ChartAxis.hugging(72.4, 72.4)
        assertTrue(axis.hi - axis.lo >= 0.5)
        assertTrue(72.4 > axis.lo && 72.4 < axis.hi)
        assertEquals(0.2, axis.step, 1e-9)
    }

    @Test
    fun nearbyGoalJoinsTheAxis() {
        assertAxis(71.0, 73.0, 0.5, ChartAxis.hugging(72.0, 72.8, goal = 71.2))
    }

    @Test
    fun distantGoalStaysOff() {
        assertAxis(71.5, 73.0, 0.5, ChartAxis.hugging(72.0, 72.8, goal = 65.0))
    }

    @Test
    fun gridLineCountIsWhole() {
        assertEquals(3, ChartAxis.hugging(72.0, 72.8).lines)
        assertEquals(4, ChartAxis.hugging(80.0, 85.0).lines)
    }
}
