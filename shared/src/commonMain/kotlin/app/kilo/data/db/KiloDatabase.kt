package app.kilo.data.db

import androidx.room.AutoMigration
import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor

@Database(
    entities = [
        UserProfileEntity::class,
        GoalEntity::class,
        BodyMeasurementEntity::class,
        FoodEntryEntity::class,
        WaterEntryEntity::class,
        SettingEntity::class,
        FoodEntity::class,
        ChatMessageEntity::class,
        AiActionEntity::class,
        ActivityDayEntity::class,
        ImportTombstoneEntity::class,
        ExerciseEntity::class,
        ProgramEntity::class,
        RoutineEntity::class,
        RoutineExerciseEntity::class,
        ProgramDayEntity::class,
        WorkoutEntity::class,
        WorkoutExerciseEntity::class,
        WorkoutSetEntity::class,
        DayPlanEntity::class,
    ],
    version = 9,
    exportSchema = true,
    autoMigrations = [
        // v2 (M2): food table, food_entry.foodId
        AutoMigration(from = 1, to = 2),
        // v3 (M3): chat_message, ai_action
        AutoMigration(from = 2, to = 3),
        // v4 (M4): activity_day, import_tombstone, body_measurement(source, externalId) index
        AutoMigration(from = 3, to = 4),
        // v5 (M5): exercise, program, routine, routine_exercise, program_day, workout, workout_exercise, workout_set
        AutoMigration(from = 4, to = 5),
        // v6 (M5): openGym slot config, entry targets, per-side / drop / rest-pause sets, day_plan
        AutoMigration(from = 5, to = 6),
        // v7: bundled food library — aliases, category, popularity, image, note, servings, more nutrients
        AutoMigration(from = 6, to = 7),
        // v8: English exercise steps
        AutoMigration(from = 7, to = 8),
        // v9: English names and notes of library foods
        AutoMigration(from = 8, to = 9),
    ],
)
@ConstructedBy(KiloDatabaseConstructor::class)
abstract class KiloDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun bodyDao(): BodyDao
    abstract fun diaryDao(): DiaryDao
    abstract fun foodDao(): FoodDao
    abstract fun chatDao(): ChatDao
    abstract fun settingDao(): SettingDao
    abstract fun maintenanceDao(): MaintenanceDao
    abstract fun activityDao(): ActivityDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun programDao(): ProgramDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun backupDao(): BackupDao
}

// Room's KSP processor generates the actual implementation for each target.
@Suppress("NO_ACTUAL_FOR_EXPECT", "EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect object KiloDatabaseConstructor : RoomDatabaseConstructor<KiloDatabase> {
    override fun initialize(): KiloDatabase
}
