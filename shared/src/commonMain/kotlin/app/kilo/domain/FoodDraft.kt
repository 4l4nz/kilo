package app.kilo.domain

import kotlin.math.roundToInt

data class Nutrition(
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
) {
    operator fun plus(other: Nutrition) = Nutrition(kcal + other.kcal, proteinG + other.proteinG, carbsG + other.carbsG, fatG + other.fatG)

    fun scaled(factor: Double) = Nutrition(kcal * factor, proteinG * factor, carbsG * factor, fatG * factor)

    companion object {
        val ZERO = Nutrition(0.0, 0.0, 0.0, 0.0)

        fun per100(kcal: Double, protein: Double, carbs: Double, fat: Double) = Nutrition(kcal, protein, carbs, fat)
    }
}

/** Where a draft item's nutrition came from: the local food library, or the model's own estimate. */
enum class DraftOrigin { LIBRARY, ESTIMATE }

/**
 * One food on the confirm page. Nutrition scales linearly from [base] (measured at [baseGrams])
 * to the current [grams], so editing the portion never needs another model call.
 */
data class DraftItem(
    val key: Int,
    val name: String,
    val amountLabel: String?,
    val grams: Double,
    val baseGrams: Double,
    val base: Nutrition,
    val confidence: Double?,
    val origin: DraftOrigin,
    val foodId: Long? = null,
    val liquid: Boolean = false,
    /** The library picture when the item matched a library food. */
    val image: String? = null,
) {
    val nutrition: Nutrition
        get() = if (baseGrams > 0.0) base.scaled(grams / baseGrams) else base

    val lowConfidence: Boolean get() = (confidence ?: 1.0) < LOW_CONFIDENCE

    /**
     * Corrected by hand: the typed nutrition is for the typed weight, so later weight changes scale
     * from there. A new name unlinks the library food; a changed weight drops the natural label.
     */
    fun corrected(name: String, grams: Double, nutrition: Nutrition): DraftItem {
        val renamed = name.trim().ifEmpty { this.name }
        return copy(
            name = renamed,
            grams = grams,
            baseGrams = grams,
            base = nutrition,
            amountLabel = amountLabel.takeIf { kotlin.math.abs(grams - this.grams) < 0.5 },
            confidence = null,
            origin = DraftOrigin.ESTIMATE,
            foodId = foodId.takeIf { renamed == this.name },
            image = image.takeIf { renamed == this.name },
        )
    }

    /** Changing the weight drops the natural label ("1 碗") because it no longer describes the amount. */
    fun withGrams(value: Double): DraftItem {
        val g = value.coerceIn(0.0, MAX_GRAMS)
        return if (g.roundToInt() == grams.roundToInt()) this else copy(grams = g, amountLabel = null, confidence = null)
    }

    fun step(up: Boolean): DraftItem {
        val step = when {
            grams < 50 -> 5.0
            grams < 300 -> 10.0
            else -> 25.0
        }
        return withGrams(if (up) grams + step else (grams - step).coerceAtLeast(step))
    }

    companion object {
        const val LOW_CONFIDENCE = 0.6
        const val MAX_GRAMS = 3000.0
    }
}

object FoodMath {
    fun total(items: List<DraftItem>): Nutrition = items.fold(Nutrition.ZERO) { acc, item -> acc + item.nutrition }

    /** Nutrition for [grams] of a food described per 100 g. */
    fun forGrams(per100: Nutrition, grams: Double): Nutrition = per100.scaled(grams / 100.0)

    /** Default meal for the time of day (PRD FD-01). */
    fun mealForHour(hour: Int): MealSlot = when (hour) {
        in 4..9 -> MealSlot.BREAKFAST
        in 10..14 -> MealSlot.LUNCH
        in 17..20 -> MealSlot.DINNER
        else -> MealSlot.SNACK
    }
}

/** Domain mirror of the stored meal, kept here so domain code does not depend on the data package. */
enum class MealSlot { BREAKFAST, LUNCH, DINNER, SNACK }
