package app.kilo.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class Sex { MALE, FEMALE }

/** Daily-life activity, excluding planned training (PRD §4.1 OB-03). */
enum class ActivityLevel(val factor: Double) {
    SEDENTARY(1.2),
    LIGHT(1.375),
    MODERATE(1.55),
    HIGH(1.725),
}

enum class GoalType { LOSE, MAINTAIN, GAIN }

data class PlanInput(
    val sex: Sex,
    val ageYears: Int,
    val heightCm: Double,
    val weightKg: Double,
    val activity: ActivityLevel,
    val goal: GoalType,
    /** kg per week; ignored for [GoalType.MAINTAIN]. */
    val ratePerWeekKg: Double,
    val targetWeightKg: Double,
)

data class EnergyPlan(
    val bmr: Int,
    /** BMR × activity factor, without training. */
    val expenditure: Int,
    /** budget − expenditure: negative is a deficit. */
    val adjustment: Int,
    val budget: Int,
    val floor: Int,
    val belowFloor: Boolean,
    val macros: Macros,
    /** null when maintaining or already at the target. */
    val weeksToGoal: Double?,
)

data class Macros(val proteinG: Int, val carbsG: Int, val fatG: Int)

object Energy {
    const val KCAL_PER_KG = 7700.0
    private const val BUDGET_STEP = 50
    private const val FAT_SHARE = 0.25

    /** Mifflin-St Jeor. */
    fun bmr(sex: Sex, weightKg: Double, heightCm: Double, ageYears: Int): Double {
        val base = 10 * weightKg + 6.25 * heightCm - 5 * ageYears
        return if (sex == Sex.MALE) base + 5 else base - 161
    }

    fun floorFor(sex: Sex): Int = if (sex == Sex.MALE) 1500 else 1200

    /** Healthy weight for a height by the Chinese adult standard: BMI 18.5–23.9. */
    fun healthyRange(heightCm: Double): ClosedFloatingPointRange<Double> {
        val m = heightCm / 100
        return 18.5 * m * m..23.9 * m * m
    }

    /**
     * A target to start from: BMI 22 (the middle of the healthy range) when it lies the right way
     * from today's weight, otherwise a few kilos in the goal's direction, kept inside the range;
     * rounded to 0.5 kg. Null when maintaining.
     */
    fun suggestedTarget(heightCm: Double, weightKg: Double, goal: GoalType): Double? {
        val m = heightCm / 100
        val range = healthyRange(heightCm)
        val mid = 22.0 * m * m
        val raw = when (goal) {
            GoalType.MAINTAIN -> return null
            GoalType.LOSE -> if (mid < weightKg - 1) mid else (weightKg - 3).coerceAtLeast(range.start)
            GoalType.GAIN -> if (mid > weightKg + 1) mid else (weightKg + 3).coerceAtMost(25.0 * m * m)
        }
        return kotlin.math.round(raw * 2) / 2
    }

    fun proteinPerKg(goal: GoalType): Double = when (goal) {
        GoalType.LOSE -> 2.0
        GoalType.MAINTAIN -> 1.6
        GoalType.GAIN -> 1.8
    }

    fun macrosFor(budget: Int, weightKg: Double, goal: GoalType): Macros {
        val protein = (weightKg * proteinPerKg(goal)).roundToInt()
        val fat = (budget * FAT_SHARE / 9).roundToInt()
        val carbs = ((budget - protein * 4 - fat * 9) / 4).coerceAtLeast(0)
        return Macros(proteinG = protein, carbsG = carbs, fatG = fat)
    }

    fun plan(input: PlanInput): EnergyPlan {
        val bmr = bmr(input.sex, input.weightKg, input.heightCm, input.ageYears)
        val expenditure = bmr * input.activity.factor
        val dailyDelta = when (input.goal) {
            GoalType.LOSE -> -input.ratePerWeekKg * KCAL_PER_KG / 7
            GoalType.GAIN -> input.ratePerWeekKg * KCAL_PER_KG / 7
            GoalType.MAINTAIN -> 0.0
        }
        val budget = roundToStep(expenditure + dailyDelta, BUDGET_STEP)
        val floor = floorFor(input.sex)
        val expenditureRounded = expenditure.roundToInt()
        val weeks = if (input.goal == GoalType.MAINTAIN || input.ratePerWeekKg <= 0.0) {
            null
        } else {
            val gap = abs(input.weightKg - input.targetWeightKg)
            if (gap < 0.05) null else gap / input.ratePerWeekKg
        }
        return EnergyPlan(
            bmr = bmr.roundToInt(),
            expenditure = expenditureRounded,
            adjustment = budget - expenditureRounded,
            budget = budget,
            floor = floor,
            belowFloor = budget < floor,
            macros = macrosFor(budget, input.weightKg, input.goal),
            weeksToGoal = weeks,
        )
    }

    private fun roundToStep(value: Double, step: Int): Int = (value / step).roundToInt() * step
}

data class DayEnergyInput(
    val budget: Int,
    val intakeKcal: Int,
    /** Training plus activity above the daily-life baseline (PRD §4.2 caliber); added to the budget. */
    val exerciseKcal: Int,
    val bmr: Double,
    /** BMR × activity factor: the whole day's burn the plan assumes, before training. */
    val expenditure: Double,
    val trainingKcal: Int,
)

/**
 * The day's energy as it stands. Everything moves together as steps and workouts come in: the
 * budget grows by what was earned, so does the day's burn, and the gap between burn and food is
 * what the plan's deficit is measured against.
 */
data class DayEnergy(
    /** [budgetNow] − intake; negative is over. */
    val remaining: Int,
    /** The plan's budget plus training and movement above the baseline. */
    val budgetNow: Int,
    /** intake / [budgetNow], not clamped: above 1 means over budget. */
    val intakeRatio: Float,
    /** The whole day's resting burn, counted from the morning. */
    val bmrDay: Int,
    /** Daily life on top of it: the plan's typical day, or more when more was measured. */
    val activityKcal: Int,
    val trainingKcal: Int,
    /** The whole day's burn: [bmrDay] + [activityKcal] + [trainingKcal]. */
    val projectedDay: Int,
    /** [projectedDay] − intake: positive is a deficit, negative a surplus. */
    val gap: Int,
    /** The deficit the plan aims for (negative when gaining). */
    val targetGap: Int,
)

object DayEnergyCalculator {
    fun compute(input: DayEnergyInput): DayEnergy {
        val exercise = max(input.exerciseKcal, 0)
        val budgetNow = input.budget + exercise
        val projected = (input.expenditure + exercise).roundToInt()
        val bmrDay = input.bmr.roundToInt()
        val training = max(input.trainingKcal, 0)
        return DayEnergy(
            remaining = budgetNow - input.intakeKcal,
            budgetNow = budgetNow,
            intakeRatio = if (budgetNow > 0) input.intakeKcal.toFloat() / budgetNow else 0f,
            bmrDay = bmrDay,
            activityKcal = max(0, projected - bmrDay - training),
            trainingKcal = training,
            projectedDay = projected,
            gap = projected - input.intakeKcal,
            targetGap = (input.expenditure - input.budget).roundToInt(),
        )
    }
}
