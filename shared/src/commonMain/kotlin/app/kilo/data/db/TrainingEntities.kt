package app.kilo.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Preset (openGym catalogue) and custom exercises in one table. */
@kotlinx.serialization.Serializable
@Entity(tableName = "exercise", indices = [Index("bodyPart"), Index("custom")])
data class ExerciseEntity(
    @PrimaryKey val id: String,
    val nameZh: String,
    val nameEn: String,
    /** Pinyin initials of [nameZh], for search. */
    val pinyin: String,
    val bodyPart: String,
    val target: String,
    /** Comma-separated English terms. */
    val secondary: String,
    val equipment: String,
    val category: String,
    /** Steps joined by newlines. */
    val instructions: String,
    val recordType: String,
    val custom: Boolean,
    val createdAt: Long,
    /** English steps for preset exercises, joined by newlines (v8). */
    @androidx.room.ColumnInfo(defaultValue = "") val instructionsEn: String = "",
)

/** A plan: its training days and how they are scheduled. Only one is active. */
@kotlinx.serialization.Serializable
@Entity(tableName = "program")
data class ProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** WEEK or ROTATION. */
    val mode: String,
    /** Rotation only: planned sessions per week, for the week view and stats. */
    val perWeek: Int,
    val active: Boolean,
    val createdAt: Long,
)

/** One training day of a plan (推 / 拉 / 腿). */
@kotlinx.serialization.Serializable
@Entity(tableName = "routine", indices = [Index("programId")])
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val programId: Long,
    val name: String,
    /** Muscles it trains, e.g. 胸 肩 三头. */
    val focus: String,
    val position: Int,
    /** The rule slots following their training day use. */
    @ColumnInfo(defaultValue = "LINEAR") val progression: String = "LINEAR",
    /** A planned deload day: routine weights, left out of progression. */
    @ColumnInfo(defaultValue = "0") val deload: Boolean = false,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "routine_exercise", indices = [Index("routineId")])
data class RoutineExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineId: Long,
    val position: Int,
    val exerciseId: String,
    val sets: Int,
    val warmups: Int,
    val repsMin: Int?,
    val repsMax: Int?,
    /** Sets taken to failure instead of a rep target. */
    val failure: Boolean,
    val weightKg: Double?,
    val restSec: Int,
    /** A [app.kilo.domain.training.ProgressionPolicy] name. */
    val progression: String,
    /** [app.kilo.domain.training.ExerciseConfig] as JSON. */
    @ColumnInfo(defaultValue = "{}") val config: String = "{}",
)

/** Week mode: which routine falls on which weekday (1 = Monday). */
@kotlinx.serialization.Serializable
@Entity(tableName = "program_day", primaryKeys = ["programId", "weekday"])
data class ProgramDayEntity(
    val programId: Long,
    val weekday: Int,
    val routineId: Long,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "workout", indices = [Index("startedAt"), Index("state")])
data class WorkoutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineId: Long?,
    val programId: Long?,
    val name: String,
    val focus: String,
    val startedAt: Long,
    val endedAt: Long?,
    val kcal: Double?,
    /** EASY, OK or HARD. */
    val feel: String?,
    val note: String?,
    /** ACTIVE or DONE. */
    val state: String,
    /** Left out of progression (a deload or an off day). */
    @ColumnInfo(defaultValue = "0") val noProg: Boolean = false,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "workout_exercise", indices = [Index("workoutId"), Index("exerciseId")])
data class WorkoutExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutId: Long,
    val position: Int,
    val exerciseId: String,
    val routineExerciseId: Long?,
    val restSec: Int,
    val note: String?,
    /** [app.kilo.domain.training.EntryTarget] as JSON: what this session was built with. */
    @ColumnInfo(defaultValue = "{}") val target: String = "{}",
    @ColumnInfo(defaultValue = "0") val noProg: Boolean = false,
    /** The note is for next time: shown again when the exercise comes up. */
    @ColumnInfo(defaultValue = "0") val notePin: Boolean = false,
    val supersetGroup: String? = null,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "workout_set", indices = [Index("workoutExerciseId")])
data class WorkoutSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutExerciseId: Long,
    val position: Int,
    /** A [app.kilo.domain.training.SetType] name. */
    val type: String,
    val weightKg: Double?,
    val reps: Int?,
    val durationSec: Int?,
    val distanceM: Double?,
    val rpe: Double?,
    val done: Boolean,
    val doneAt: Long?,
    val targetWeightKg: Double?,
    val targetReps: Int?,
    /** L or R for one side of a per-side set. */
    val side: String? = null,
    val rir: Double? = null,
    @ColumnInfo(defaultValue = "0") val failure: Boolean = false,
    /** A pyramid's Max set. */
    @ColumnInfo(defaultValue = "0") val isMax: Boolean = false,
    /** The weight was typed here, so a change above does not cascade into it. */
    @ColumnInfo(defaultValue = "0") val manualWeight: Boolean = false,
    /** [app.kilo.domain.training.SetExtra] as JSON: drops or bursts. */
    val extra: String? = null,
    val note: String? = null,
    val speedKmh: Double? = null,
    val incline: Double? = null,
    val targetSec: Int? = null,
)

/** One date's change to the plan: another routine, a rest day, and / or a note (openGym dayPlan, day notes). */
@kotlinx.serialization.Serializable
@Entity(tableName = "day_plan")
data class DayPlanEntity(
    @PrimaryKey val epochDay: Int,
    val routineId: Long?,
    @ColumnInfo(defaultValue = "0") val rest: Boolean = false,
    val note: String? = null,
)

/** A logged set joined with its workout, for history, records and progression. */
data class SetHistoryRow(
    val workoutId: Long,
    val routineId: Long?,
    val startedAt: Long,
    val workoutExerciseId: Long,
    val routineExerciseId: Long?,
    val exerciseId: String,
    val setId: Long,
    val position: Int,
    val type: String,
    val weightKg: Double?,
    val reps: Int?,
    val durationSec: Int?,
    val distanceM: Double?,
    val done: Boolean,
    val targetWeightKg: Double?,
    val targetReps: Int?,
    val side: String?,
    val failure: Boolean,
    val isMax: Boolean,
    val extra: String?,
    val speedKmh: Double?,
    val incline: Double?,
    val rir: Double?,
    val rpe: Double?,
    val target: String,
    val noProg: Boolean,
)
