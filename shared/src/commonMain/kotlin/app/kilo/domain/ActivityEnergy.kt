package app.kilo.domain

import kotlin.math.max
import kotlin.math.roundToInt

/** One day of movement from Health Connect. */
data class DayActivity(
    val epochDay: Int,
    val steps: Int?,
    /** Active kcal outside the training sessions counted in [trainingKcal]. */
    val activeKcal: Double?,
    val trainingKcal: Double,
    val trainingMinutes: Int,
    val sessions: Int,
    val sessionTitles: List<String>,
)

/** A workout logged in Kilo, reduced to what the day's energy needs. */
data class LoggedWorkout(val title: String, val kcal: Double, val minutes: Int)

data class ActivityKcal(
    /** Daily-life movement measured so far today. */
    val activityKcal: Int,
    val trainingKcal: Int,
    /** Added back to the budget: training plus movement above the daily-life baseline (PRD §4.2, Q6). */
    val exerciseKcal: Int,
) {
    companion object {
        val ZERO = ActivityKcal(0, 0, 0)
    }
}

object ActivityEnergy {
    private const val KCAL_PER_STEP_PER_KG = 0.0004
    private const val FOOD_THERMIC_SHARE = 0.10

    /** Net walking cost: about 28 kcal per 1,000 steps at 70 kg. */
    fun kcalPerStep(weightKg: Double): Double = weightKg * KCAL_PER_STEP_PER_KG

    /** Steps the activity level already assumes. */
    fun baselineSteps(level: ActivityLevel): Int = when (level) {
        ActivityLevel.SEDENTARY -> 4_000
        ActivityLevel.LIGHT -> 6_000
        ActivityLevel.MODERATE -> 8_000
        ActivityLevel.HIGH -> 10_000
    }

    /** Non-BMR movement the activity factor already assumes, net of the thermic effect of the budget's food. */
    fun baselineActiveKcal(bmr: Double, level: ActivityLevel, budget: Int): Double =
        max(0.0, bmr * (level.factor - 1) - FOOD_THERMIC_SHARE * budget)

    /**
     * Measured active calories win when a phone or watch provides them; otherwise steps are converted.
     * Only movement above the baseline earns food back, so a normal day does not inflate the budget.
     */
    fun compute(activity: DayActivity?, weightKg: Double, bmr: Double, level: ActivityLevel, budget: Int): ActivityKcal {
        if (activity == null) return ActivityKcal.ZERO
        val training = activity.trainingKcal.coerceAtLeast(0.0)
        val active = activity.activeKcal?.takeIf { it > 0 }
        val moved: Double
        val extra: Double
        if (active != null) {
            moved = active
            extra = max(0.0, active - baselineActiveKcal(bmr, level, budget))
        } else {
            val steps = activity.steps ?: 0
            moved = steps * kcalPerStep(weightKg)
            extra = max(0, steps - baselineSteps(level)) * kcalPerStep(weightKg)
        }
        return ActivityKcal(moved.roundToInt(), training.roundToInt(), (training + extra).roundToInt())
    }

    /**
     * Kilo's own workouts win over Health Connect's training for a day that has any, so a session
     * also written to Health Connect by openGym during the switch-over is not counted twice.
     */
    fun withWorkouts(activity: DayActivity?, epochDay: Int, workouts: List<LoggedWorkout>): DayActivity? {
        if (workouts.isEmpty()) return activity
        val base = activity ?: DayActivity(epochDay, null, null, 0.0, 0, 0, emptyList())
        return base.copy(
            trainingKcal = workouts.sumOf { it.kcal },
            trainingMinutes = workouts.sumOf { it.minutes },
            sessions = workouts.size,
            sessionTitles = workouts.map { it.title },
        )
    }

    /** MET × kg × hours, for a session that carries no calorie data. */
    fun metKcal(met: Double, weightKg: Double, minutes: Double): Double = met * weightKg * minutes / 60.0
}
