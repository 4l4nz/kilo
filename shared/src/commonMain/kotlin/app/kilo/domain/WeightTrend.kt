package app.kilo.domain

/** One weight per calendar day (the last reading of that day). */
data class DayWeight(val epochDay: Int, val kg: Double)

object WeightTrend {
    const val WINDOW_DAYS = 7

    /** Last reading per day, ascending by day. Input may be in any order: (epochDay, timestampMillis, kg). */
    fun dailyLast(readings: List<Triple<Int, Long, Double>>): List<DayWeight> =
        readings.groupBy { it.first }
            .map { (day, rows) -> DayWeight(day, rows.maxBy { it.second }.third) }
            .sortedBy { it.epochDay }

    /** Trailing moving average over [WINDOW_DAYS] calendar days, evaluated on each day that has a reading. */
    fun movingAverage(daily: List<DayWeight>): List<DayWeight> {
        val sorted = daily.sortedBy { it.epochDay }
        return sorted.map { point ->
            val window = sorted.filter { it.epochDay in (point.epochDay - WINDOW_DAYS + 1)..point.epochDay }
            DayWeight(point.epochDay, window.sumOf { it.kg } / window.size)
        }
    }

    /** Trend value at [day]: the moving average of the latest day at or before it. */
    fun trendAt(daily: List<DayWeight>, day: Int): Double? =
        movingAverage(daily.filter { it.epochDay <= day }).lastOrNull()?.kg

    /** Change of the trend over the last 7 days ending at [today]; null without a reading in each half. */
    fun weeklyChange(daily: List<DayWeight>, today: Int): Double? {
        val now = trendAt(daily, today) ?: return null
        val before = trendAt(daily, today - WINDOW_DAYS) ?: return null
        return now - before
    }
}
