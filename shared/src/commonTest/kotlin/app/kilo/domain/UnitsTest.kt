package app.kilo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.math.abs

class UnitsTest {
    private val metric = Units()
    private val imperial = Units(WeightUnit.LB, EnergyUnit.KJ)

    @Test
    fun metricIsUnchanged() {
        assertEquals("83.0", metric.weightText(83.0))
        assertEquals("1,600", metric.energyText(1600))
        assertEquals("1,600 千卡", metric.energyWithUnit(1600))
    }

    @Test
    fun poundsAndKilojoules() {
        assertEquals("183.0", imperial.weightText(83.0))
        assertEquals("6,694", imperial.energyText(1600))
        assertEquals("6,694 千焦", imperial.energyWithUnit(1600))
        assertEquals("−1.1", imperial.weightChange(-0.5))
    }

    @Test
    fun typedValuesComeBackInKgAndKcal() {
        assertTrue(abs(imperial.kg(183.0) - 83.007) < 0.001)
        assertTrue(abs(imperial.kcal(4184.0) - 1000.0) < 1e-9)
        assertEquals(70.0, metric.kg(70.0))
    }
}
