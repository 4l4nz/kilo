package app.kilo.domain

import app.kilo.i18n.tr

/** Chinese adult BMI classes (WGOC): < 18.5, 18.5–23.9, 24–27.9, ≥ 28. */
enum class BmiClass(val label: String) {
    UNDER(tr("偏瘦", "Underweight")),
    NORMAL(tr("正常", "Healthy")),
    OVER(tr("超重", "Overweight")),
    OBESE(tr("肥胖", "Obese")),
}

object BodyMetrics {
    const val BMI_NORMAL_MIN = 18.5
    const val BMI_OVER_MIN = 24.0
    const val BMI_OBESE_MIN = 28.0
    private const val BMI_NORMAL_MAX = 23.9

    fun bmi(weightKg: Double, heightCm: Double): Double {
        val m = heightCm / 100.0
        return weightKg / (m * m)
    }

    fun bmiClass(bmi: Double): BmiClass = when {
        bmi < BMI_NORMAL_MIN -> BmiClass.UNDER
        bmi < BMI_OVER_MIN -> BmiClass.NORMAL
        bmi < BMI_OBESE_MIN -> BmiClass.OVER
        else -> BmiClass.OBESE
    }

    /** Weights that keep BMI in the normal class for this height. */
    fun healthyRange(heightCm: Double): ClosedFloatingPointRange<Double> {
        val m2 = (heightCm / 100.0) * (heightCm / 100.0)
        return (BMI_NORMAL_MIN * m2)..(BMI_NORMAL_MAX * m2)
    }

    /**
     * kg per week over the last [weeks] weeks: the least-squares slope of the daily weights, which
     * neither lags like a moving average nor swings on a single noisy weigh-in. Needs readings
     * spanning at least 7 days.
     */
    fun weeklyRate(daily: List<DayWeight>, today: Int, weeks: Int = 4): Double? {
        val points = daily.filter { it.epochDay in (today - weeks * 7)..today }
        if (points.size < 2) return null
        if (points.maxOf { it.epochDay } - points.minOf { it.epochDay } < 7) return null
        val meanX = points.sumOf { it.epochDay.toDouble() } / points.size
        val meanY = points.sumOf { it.kg } / points.size
        val sxx = points.sumOf { (it.epochDay - meanX) * (it.epochDay - meanX) }
        val sxy = points.sumOf { (it.epochDay - meanX) * (it.kg - meanY) }
        return if (sxx == 0.0) null else sxy / sxx * 7.0
    }

    /** Weeks until [target] at [ratePerWeek] (signed kg/week); null when the rate does not move toward it. */
    fun weeksToTarget(current: Double, target: Double, ratePerWeek: Double): Double? {
        val gap = target - current
        if (kotlin.math.abs(gap) < 0.05) return 0.0
        if (ratePerWeek == 0.0 || (gap > 0) != (ratePerWeek > 0)) return null
        return gap / ratePerWeek
    }
}
