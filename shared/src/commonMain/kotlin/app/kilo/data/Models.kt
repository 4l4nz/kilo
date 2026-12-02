package app.kilo.data

import app.kilo.i18n.tr
import app.kilo.domain.ActivityLevel
import app.kilo.domain.GoalType
import app.kilo.domain.Sex
import kotlinx.datetime.Instant

data class UserProfile(
    val sex: Sex,
    val birthYear: Int,
    val heightCm: Double,
    val activity: ActivityLevel,
)

data class Goal(
    val type: GoalType,
    val startWeightKg: Double,
    val targetWeightKg: Double,
    val ratePerWeekKg: Double,
    val budgetKcal: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
)

enum class MeasurementSource(val label: String) {
    MANUAL(tr("手动", "Manual")),
    OPENSCALE("openScale"),
    HEALTH_CONNECT("Health Connect"),
    BLUETOOTH(tr("蓝牙", "Bluetooth")),
    AI("AI"),
    OPENGYM("openGym"),
    /** The weight typed during first-run setup: the starting point, not a weigh-in. */
    SETUP(tr("首次设置", "Setup")),
    ;

    companion object {
        fun parse(value: String): MeasurementSource = entries.firstOrNull { it.name == value } ?: MANUAL
    }
}

/** Body composition a scale or another app may provide; every field is optional (PRD BD-06). */
data class Composition(
    val bodyFatPct: Double? = null,
    val muscleKg: Double? = null,
    val waterPct: Double? = null,
    val boneKg: Double? = null,
    val visceralFat: Double? = null,
    val bmrKcal: Int? = null,
) {
    val isEmpty: Boolean
        get() = bodyFatPct == null && muscleKg == null && waterPct == null && boneKg == null && visceralFat == null && bmrKcal == null

    /** This composition with gaps filled from [other]. */
    fun orElse(other: Composition): Composition = Composition(
        bodyFatPct = bodyFatPct ?: other.bodyFatPct,
        muscleKg = muscleKg ?: other.muscleKg,
        waterPct = waterPct ?: other.waterPct,
        boneKg = boneKg ?: other.boneKg,
        visceralFat = visceralFat ?: other.visceralFat,
        bmrKcal = bmrKcal ?: other.bmrKcal,
    )

    companion object {
        val EMPTY = Composition()
    }
}

data class BodyMeasurement(
    val id: Long,
    val at: Instant,
    val weightKg: Double,
    val source: MeasurementSource,
    val composition: Composition = Composition.EMPTY,
) {
    val bodyFatPct: Double? get() = composition.bodyFatPct
}

enum class Meal(val label: String) {
    BREAKFAST(tr("早餐", "Breakfast")),
    LUNCH(tr("午餐", "Lunch")),
    DINNER(tr("晚餐", "Dinner")),
    SNACK(tr("加餐", "Snacks")),
    ;

    companion object {
        fun parse(value: String): Meal = entries.firstOrNull { it.name == value } ?: SNACK
    }
}

enum class EntrySource(val label: String) {
    PHOTO(tr("拍照识别", "Photo")),
    TEXT(tr("文字描述", "Description")),
    SEARCH(tr("搜索", "Search")),
    QUICK(tr("快速记录", "Quick entry")),
    AI_CHAT(tr("AI 对话", "AI chat")),
    ;

    companion object {
        fun parse(value: String): EntrySource = entries.firstOrNull { it.name == value } ?: SEARCH
    }
}

data class FoodEntry(
    val id: Long,
    val epochDay: Int,
    val meal: Meal,
    val name: String,
    val grams: Double?,
    val amountLabel: String?,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val source: EntrySource,
    val confidence: Double?,
    val photoPath: String?,
    val foodId: Long?,
    val createdAt: Instant,
)

/** What gets written for one food when the user confirms. */
data class NewFoodEntry(
    val name: String,
    val grams: Double?,
    val amountLabel: String?,
    val nutrition: app.kilo.domain.Nutrition,
    val confidence: Double?,
    val foodId: Long?,
)

fun Meal.toSlot(): app.kilo.domain.MealSlot = app.kilo.domain.MealSlot.valueOf(name)

fun app.kilo.domain.MealSlot.toMeal(): Meal = Meal.valueOf(name)
