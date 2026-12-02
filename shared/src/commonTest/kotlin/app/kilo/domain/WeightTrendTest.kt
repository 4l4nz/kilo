package app.kilo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WeightTrendTest {
    @Test
    fun dailyLastKeepsTheLatestReadingOfEachDay() {
        val daily = WeightTrend.dailyLast(
            listOf(
                Triple(10, 2_000L, 72.9),
                Triple(10, 1_000L, 73.4),
                Triple(11, 5_000L, 72.7),
            ),
        )
        assertEquals(listOf(DayWeight(10, 72.9), DayWeight(11, 72.7)), daily)
    }

    @Test
    fun movingAverageUsesTrailingSevenCalendarDays() {
        val daily = (0..9).map { DayWeight(it, 70.0 + it) }
        val avg = WeightTrend.movingAverage(daily)
        assertEquals(70.0, avg[0].kg, 1e-9)
        // day 9 averages days 3..9 = 73..79
        assertEquals(76.0, avg[9].kg, 1e-9)
    }

    @Test
    fun weeklyChangeComparesTrendSevenDaysApart() {
        val daily = (0..14).map { DayWeight(it, 74.0 - it * 0.1) }
        val change = WeightTrend.weeklyChange(daily, today = 14)!!
        assertEquals(-0.7, change, 1e-9)
    }

    @Test
    fun weeklyChangeNeedsHistory() {
        assertNull(WeightTrend.weeklyChange(listOf(DayWeight(20, 72.0)), today = 20))
    }
}
