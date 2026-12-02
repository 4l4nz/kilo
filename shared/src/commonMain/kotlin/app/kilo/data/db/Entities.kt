package app.kilo.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@kotlinx.serialization.Serializable
@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val sex: String,
    val birthYear: Int,
    val heightCm: Double,
    val activityLevel: String,
    val updatedAt: Long,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "goal")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val startWeightKg: Double,
    val targetWeightKg: Double,
    val ratePerWeekKg: Double,
    val budgetKcal: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
    val effectiveFromEpochDay: Int,
    val createdAt: Long,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "body_measurement", indices = [Index("timestamp"), Index("source", "externalId")])
data class BodyMeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val weightKg: Double,
    val bodyFatPct: Double? = null,
    val muscleKg: Double? = null,
    val waterPct: Double? = null,
    val boneKg: Double? = null,
    val visceralFat: Double? = null,
    val bmrKcal: Int? = null,
    val source: String,
    val externalId: String? = null,
    val note: String? = null,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "food_entry", indices = [Index("epochDay")])
data class FoodEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Int,
    val meal: String,
    val name: String,
    val grams: Double?,
    val amountLabel: String?,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val source: String,
    val confidence: Double?,
    val photoPath: String?,
    val createdAt: Long,
    val foodId: Long? = null,
)

/** Built-in reference foods and the user's own foods; nutrition is per 100 g (or 100 ml). */
@kotlinx.serialization.Serializable
@Entity(tableName = "food", indices = [Index("name"), Index("builtinKey"), Index("category")])
data class FoodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Full pinyin without tones for library foods ("mifan"); v1 stored initials here. */
    val pinyin: String?,
    val kcalPer100: Double,
    val proteinPer100: Double,
    val carbsPer100: Double,
    val fatPer100: Double,
    /** The default serving, kept alongside [units] for custom foods and older code paths. */
    val unitLabel: String?,
    val unitGrams: Double?,
    val liquid: Boolean,
    val source: String,
    val builtinKey: String?,
    val createdAt: Long,
    // v7: the bundled library (food-lib/foods.json)
    @ColumnInfo(defaultValue = "NULL") val initials: String? = null,
    /** Other names, stored as "|白米饭|大米饭|" so one alias can be matched exactly with LIKE. */
    @ColumnInfo(defaultValue = "") val aliases: String = "",
    @ColumnInfo(defaultValue = "NULL") val category: String? = null,
    /** 1–5, how often people eat it; ranks search results and breaks ties. */
    @ColumnInfo(defaultValue = "0") val popularity: Int = 0,
    /** File name under files/food_images/. */
    @ColumnInfo(defaultValue = "NULL") val image: String? = null,
    @ColumnInfo(defaultValue = "NULL") val note: String? = null,
    /** All servings as JSON [{"label":"1 碗","grams":150,"en":"1 bowl"},…], the first being the default. */
    @ColumnInfo(defaultValue = "NULL") val units: String? = null,
    @ColumnInfo(defaultValue = "NULL") val fiberPer100: Double? = null,
    @ColumnInfo(defaultValue = "NULL") val sugarPer100: Double? = null,
    @ColumnInfo(defaultValue = "NULL") val sodiumMgPer100: Double? = null,
    @ColumnInfo(defaultValue = "NULL") val alcoholPer100: Double? = null,
    // v9: English for library foods (their English aliases go into [aliases])
    @ColumnInfo(defaultValue = "") val nameEn: String = "",
    @ColumnInfo(defaultValue = "NULL") val noteEn: String? = null,
)

data class DayTotalRow(val epochDay: Int, val kcal: Double)

data class FoodImageRow(val id: Long, val image: String?)

/** One bubble in the AI chat (PRD §7 ChatMessage). */
@kotlinx.serialization.Serializable
@Entity(tableName = "chat_message", indices = [Index("createdAt")])
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** USER / ASSISTANT */
    val role: String,
    val text: String,
    val imagePath: String?,
    /** PENDING while the model is working, DONE, or ERROR. */
    val status: String,
    val createdAt: Long,
)

/** A record the AI proposed (PRD AI-03, AI-12): shown as a card, applied only when confirmed, undoable. */
@kotlinx.serialization.Serializable
@Entity(tableName = "ai_action", indices = [Index("messageId")])
data class AiActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: Long,
    /** FOOD / WATER / WEIGHT */
    val type: String,
    /** JSON payload of the proposed record. */
    val payload: String,
    /** PENDING / CONFIRMED / UNDONE / CANCELLED */
    val status: String,
    /** IDs of the rows written on confirm, "food:1,2" / "water:3" / "body:4". */
    val recordRefs: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "water_entry", indices = [Index("epochDay")])
data class WaterEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Int,
    val ml: Int,
    val timestamp: Long,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "setting")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)

/** One day of activity read from Health Connect (PRD TD-02). */
@kotlinx.serialization.Serializable
@Entity(tableName = "activity_day")
data class ActivityDayEntity(
    @PrimaryKey val epochDay: Int,
    val steps: Int?,
    /** Active kcal outside the training sessions below. */
    val activeKcal: Double?,
    val trainingKcal: Double,
    val trainingMinutes: Int,
    val sessions: Int,
    /** Session titles joined with "\n". */
    val sessionTitles: String?,
    val updatedAt: Long,
)

/** An imported record the user deleted, so later syncs do not bring it back. */
@kotlinx.serialization.Serializable
@Entity(tableName = "import_tombstone", primaryKeys = ["source", "externalId"])
data class ImportTombstoneEntity(
    val source: String,
    val externalId: String,
    val createdAt: Long,
)
