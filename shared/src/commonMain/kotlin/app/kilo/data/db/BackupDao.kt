package app.kilo.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.serialization.Serializable

/** Everything Kilo keeps, as one file (PRD ST-05, ST-06). The catalogue is not in it: the app ships it. */
@Serializable
data class KiloBackup(
    val app: String = "Kilo",
    val version: Int = 1,
    val schema: Int,
    val exportedAt: Long,
    val profiles: List<UserProfileEntity> = emptyList(),
    val goals: List<GoalEntity> = emptyList(),
    val body: List<BodyMeasurementEntity> = emptyList(),
    val food: List<FoodEntryEntity> = emptyList(),
    val foods: List<FoodEntity> = emptyList(),
    val water: List<WaterEntryEntity> = emptyList(),
    val settings: List<SettingEntity> = emptyList(),
    val chat: List<ChatMessageEntity> = emptyList(),
    val actions: List<AiActionEntity> = emptyList(),
    val activity: List<ActivityDayEntity> = emptyList(),
    val tombstones: List<ImportTombstoneEntity> = emptyList(),
    val customExercises: List<ExerciseEntity> = emptyList(),
    val programs: List<ProgramEntity> = emptyList(),
    val routines: List<RoutineEntity> = emptyList(),
    val routineExercises: List<RoutineExerciseEntity> = emptyList(),
    val programDays: List<ProgramDayEntity> = emptyList(),
    val workouts: List<WorkoutEntity> = emptyList(),
    val workoutExercises: List<WorkoutExerciseEntity> = emptyList(),
    val workoutSets: List<WorkoutSetEntity> = emptyList(),
    val dayPlans: List<DayPlanEntity> = emptyList(),
)

@Dao
interface BackupDao {
    @Query("SELECT * FROM user_profile") suspend fun profiles(): List<UserProfileEntity>
    @Query("SELECT * FROM goal") suspend fun goals(): List<GoalEntity>
    @Query("SELECT * FROM body_measurement ORDER BY timestamp") suspend fun body(): List<BodyMeasurementEntity>
    @Query("SELECT * FROM food_entry ORDER BY epochDay, createdAt") suspend fun food(): List<FoodEntryEntity>
    @Query("SELECT * FROM food") suspend fun foods(): List<FoodEntity>
    @Query("SELECT * FROM water_entry") suspend fun water(): List<WaterEntryEntity>
    @Query("SELECT * FROM setting") suspend fun settings(): List<SettingEntity>
    @Query("SELECT * FROM chat_message") suspend fun chat(): List<ChatMessageEntity>
    @Query("SELECT * FROM ai_action") suspend fun actions(): List<AiActionEntity>
    @Query("SELECT * FROM activity_day") suspend fun activity(): List<ActivityDayEntity>
    @Query("SELECT * FROM import_tombstone") suspend fun tombstones(): List<ImportTombstoneEntity>
    @Query("SELECT * FROM exercise WHERE custom = 1") suspend fun customExercises(): List<ExerciseEntity>
    @Query("SELECT * FROM program") suspend fun programs(): List<ProgramEntity>
    @Query("SELECT * FROM routine") suspend fun routines(): List<RoutineEntity>
    @Query("SELECT * FROM routine_exercise") suspend fun routineExercises(): List<RoutineExerciseEntity>
    @Query("SELECT * FROM program_day") suspend fun programDays(): List<ProgramDayEntity>
    @Query("SELECT * FROM workout ORDER BY startedAt") suspend fun workouts(): List<WorkoutEntity>
    @Query("SELECT * FROM workout_exercise") suspend fun workoutExercises(): List<WorkoutExerciseEntity>
    @Query("SELECT * FROM workout_set") suspend fun workoutSets(): List<WorkoutSetEntity>
    @Query("SELECT * FROM day_plan") suspend fun dayPlans(): List<DayPlanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putProfiles(v: List<UserProfileEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putGoals(v: List<GoalEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putBody(v: List<BodyMeasurementEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFood(v: List<FoodEntryEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFoods(v: List<FoodEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWater(v: List<WaterEntryEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSettings(v: List<SettingEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putChat(v: List<ChatMessageEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putActions(v: List<AiActionEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putActivity(v: List<ActivityDayEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTombstones(v: List<ImportTombstoneEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putExercises(v: List<ExerciseEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPrograms(v: List<ProgramEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRoutines(v: List<RoutineEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRoutineExercises(v: List<RoutineExerciseEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putProgramDays(v: List<ProgramDayEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWorkouts(v: List<WorkoutEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWorkoutExercises(v: List<WorkoutExerciseEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWorkoutSets(v: List<WorkoutSetEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDayPlans(v: List<DayPlanEntity>)

    @Query("DELETE FROM user_profile") suspend fun clearProfiles()
    @Query("DELETE FROM goal") suspend fun clearGoals()
    @Query("DELETE FROM body_measurement") suspend fun clearBody()
    @Query("DELETE FROM food_entry") suspend fun clearFood()
    @Query("DELETE FROM food") suspend fun clearFoods()
    @Query("DELETE FROM water_entry") suspend fun clearWater()
    @Query("DELETE FROM setting") suspend fun clearSettings()
    @Query("DELETE FROM chat_message") suspend fun clearChat()
    @Query("DELETE FROM ai_action") suspend fun clearActions()
    @Query("DELETE FROM activity_day") suspend fun clearActivity()
    @Query("DELETE FROM import_tombstone") suspend fun clearTombstones()
    @Query("DELETE FROM exercise WHERE custom = 1") suspend fun clearCustomExercises()
    @Query("DELETE FROM program") suspend fun clearPrograms()
    @Query("DELETE FROM routine") suspend fun clearRoutines()
    @Query("DELETE FROM routine_exercise") suspend fun clearRoutineExercises()
    @Query("DELETE FROM program_day") suspend fun clearProgramDays()
    @Query("DELETE FROM workout") suspend fun clearWorkouts()
    @Query("DELETE FROM workout_exercise") suspend fun clearWorkoutExercises()
    @Query("DELETE FROM workout_set") suspend fun clearWorkoutSets()
    @Query("DELETE FROM day_plan") suspend fun clearDayPlans()

    /** Replaces every table with the backup's rows in one transaction. */
    @Transaction
    suspend fun replaceAll(b: KiloBackup) {
        clearWorkoutSets(); clearWorkoutExercises(); clearWorkouts(); clearDayPlans()
        clearProgramDays(); clearRoutineExercises(); clearRoutines(); clearPrograms(); clearCustomExercises()
        clearActions(); clearChat(); clearActivity(); clearTombstones()
        clearFood(); clearFoods(); clearWater(); clearBody(); clearGoals(); clearProfiles(); clearSettings()
        putProfiles(b.profiles); putGoals(b.goals); putBody(b.body); putFoods(b.foods); putFood(b.food); putWater(b.water)
        putSettings(b.settings); putChat(b.chat); putActions(b.actions); putActivity(b.activity); putTombstones(b.tombstones)
        putExercises(b.customExercises); putPrograms(b.programs); putRoutines(b.routines); putRoutineExercises(b.routineExercises)
        putProgramDays(b.programDays); putWorkouts(b.workouts); putWorkoutExercises(b.workoutExercises); putWorkoutSets(b.workoutSets)
        putDayPlans(b.dayPlans)
    }
}
