package app.kilo.domain

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Splits the daily target across meals (PRD FD-16).
 *
 * Each meal has a planned share of the day. Meals not logged yet also get a recommendation that
 * re-divides what is left of the day among the open meals by their shares, so an over- or
 * under-sized breakfast moves lunch and dinner instead of being ignored.
 */
object MealPlanner {
    /** Breakfast 25 %, lunch 35 %, dinner 30 %, snacks 10 % — close to the 3:4:3 split of the Chinese dietary guidelines. */
    val DEFAULT_SHARES: Map<MealSlot, Double> = linkedMapOf(
        MealSlot.BREAKFAST to 0.25,
        MealSlot.LUNCH to 0.35,
        MealSlot.DINNER to 0.30,
        MealSlot.SNACK to 0.10,
    )

    data class MealTarget(
        /** This meal's share of the whole day. */
        val planned: Nutrition,
        /** For a meal with nothing logged: its share of what is left today; null otherwise. */
        val recommended: Nutrition?,
    )

    fun targets(
        daily: Nutrition,
        eaten: Map<MealSlot, Nutrition>,
        recommend: Boolean,
        shares: Map<MealSlot, Double> = DEFAULT_SHARES,
    ): Map<MealSlot, MealTarget> {
        val totalShare = shares.values.sum().takeIf { it > 0 } ?: 1.0
        val open = MealSlot.entries.filter { (eaten[it]?.kcal ?: 0.0) <= 0.0 }
        val openShare = open.sumOf { shares[it] ?: 0.0 }
        val eatenSum = eaten.values.fold(Nutrition.ZERO) { acc, n -> acc + n }
        val left = Nutrition(
            kcal = max(0.0, daily.kcal - eatenSum.kcal),
            proteinG = max(0.0, daily.proteinG - eatenSum.proteinG),
            carbsG = max(0.0, daily.carbsG - eatenSum.carbsG),
            fatG = max(0.0, daily.fatG - eatenSum.fatG),
        )
        return MealSlot.entries.associateWith { slot ->
            val share = shares[slot] ?: 0.0
            MealTarget(
                planned = daily.scaled(share / totalShare),
                recommended = if (recommend && slot in open && openShare > 0) left.scaled(share / openShare) else null,
            )
        }
    }

    /** Calories shown to the nearest 10. */
    fun roundKcal(kcal: Double): Int = (kcal / 10).roundToInt() * 10
}
