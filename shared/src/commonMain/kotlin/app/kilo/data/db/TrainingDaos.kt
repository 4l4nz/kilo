package app.kilo.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** The list columns of an exercise, without the long instructions. */
data class ExerciseRow(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val pinyin: String,
    val bodyPart: String,
    val target: String,
    val secondary: String,
    val equipment: String,
    val category: String,
    val recordType: String,
    val custom: Boolean,
)

@Dao
interface ExerciseDao {
    @Query("SELECT COUNT(*) FROM exercise WHERE custom = 0")
    suspend fun presetCount(): Int

    @Upsert
    suspend fun upsertAll(exercises: List<ExerciseEntity>)

    @Upsert
    suspend fun upsert(exercise: ExerciseEntity)

    @Query("SELECT id, nameZh, nameEn, pinyin, bodyPart, target, secondary, equipment, category, recordType, custom FROM exercise")
    fun observeRows(): Flow<List<ExerciseRow>>

    @Query("SELECT id, nameZh, nameEn, pinyin, bodyPart, target, secondary, equipment, category, recordType, custom FROM exercise")
    suspend fun rows(): List<ExerciseRow>

    @Query("SELECT * FROM exercise WHERE id = :id")
    suspend fun get(id: String): ExerciseEntity?

    @Query("DELETE FROM exercise WHERE id = :id AND custom = 1")
    suspend fun deleteCustom(id: String)
}

@Dao
interface ProgramDao {
    @Query("SELECT * FROM program WHERE active = 1 ORDER BY id DESC LIMIT 1")
    fun observeActive(): Flow<ProgramEntity?>

    @Query("SELECT * FROM program WHERE active = 1 ORDER BY id DESC LIMIT 1")
    suspend fun active(): ProgramEntity?

    @Query("SELECT * FROM program WHERE id = :id")
    suspend fun get(id: Long): ProgramEntity?

    @Insert
    suspend fun insert(program: ProgramEntity): Long

    @Update
    suspend fun update(program: ProgramEntity)

    @Query("UPDATE program SET active = 0")
    suspend fun deactivateAll()

    @Query("SELECT * FROM routine WHERE programId = :programId ORDER BY position")
    fun observeRoutines(programId: Long): Flow<List<RoutineEntity>>

    @Query("SELECT * FROM routine WHERE programId = :programId ORDER BY position")
    suspend fun routines(programId: Long): List<RoutineEntity>

    @Query("SELECT * FROM routine WHERE id = :id")
    suspend fun routine(id: Long): RoutineEntity?

    @Query("SELECT * FROM routine WHERE id = :id")
    fun observeRoutine(id: Long): Flow<RoutineEntity?>

    @Insert
    suspend fun insertRoutine(routine: RoutineEntity): Long

    @Update
    suspend fun updateRoutine(routine: RoutineEntity)

    @Update
    suspend fun updateRoutines(routines: List<RoutineEntity>)

    @Query(
        "SELECT re.* FROM routine_exercise re JOIN routine r ON re.routineId = r.id " +
            "WHERE r.programId = :programId ORDER BY r.position, re.position",
    )
    fun observeProgramExercises(programId: Long): Flow<List<RoutineExerciseEntity>>

    @Query("SELECT * FROM routine_exercise WHERE routineId = :routineId ORDER BY position")
    suspend fun routineExercises(routineId: Long): List<RoutineExerciseEntity>

    @Query("SELECT * FROM routine_exercise WHERE routineId = :routineId ORDER BY position")
    fun observeRoutineExercises(routineId: Long): Flow<List<RoutineExerciseEntity>>

    @Query("SELECT * FROM routine_exercise WHERE id = :id")
    suspend fun routineExercise(id: Long): RoutineExerciseEntity?

    @Insert
    suspend fun insertRoutineExercise(item: RoutineExerciseEntity): Long

    @Insert
    suspend fun insertRoutineExercises(items: List<RoutineExerciseEntity>)

    @Update
    suspend fun updateRoutineExercise(item: RoutineExerciseEntity)

    @Update
    suspend fun updateRoutineExercises(items: List<RoutineExerciseEntity>)

    @Query("DELETE FROM routine_exercise WHERE id = :id")
    suspend fun deleteRoutineExercise(id: Long)

    @Query("SELECT * FROM program_day WHERE programId = :programId ORDER BY weekday")
    fun observeDays(programId: Long): Flow<List<ProgramDayEntity>>

    @Query("SELECT * FROM program_day WHERE programId = :programId ORDER BY weekday")
    suspend fun days(programId: Long): List<ProgramDayEntity>

    @Upsert
    suspend fun upsertDay(day: ProgramDayEntity)

    @Query("DELETE FROM program_day WHERE programId = :programId AND weekday = :weekday")
    suspend fun deleteDay(programId: Long, weekday: Int)

    @Query("DELETE FROM program_day WHERE routineId = :routineId")
    suspend fun deleteDaysOf(routineId: Long)

    @Query("DELETE FROM routine_exercise WHERE routineId = :routineId")
    suspend fun deleteExercisesOf(routineId: Long)

    @Query("DELETE FROM routine WHERE id = :id")
    suspend fun deleteRoutineRow(id: Long)

    @Transaction
    suspend fun deleteRoutine(id: Long) {
        deleteExercisesOf(id)
        deleteDaysOf(id)
        deleteRoutineRow(id)
    }

    @Query("SELECT * FROM day_plan WHERE epochDay >= :from AND epochDay < :to")
    fun observeDayPlans(from: Int, to: Int): Flow<List<DayPlanEntity>>

    @Query("SELECT * FROM day_plan WHERE epochDay = :day")
    suspend fun dayPlan(day: Int): DayPlanEntity?

    @Upsert
    suspend fun upsertDayPlan(plan: DayPlanEntity)

    @Query("DELETE FROM day_plan WHERE epochDay = :day")
    suspend fun deleteDayPlan(day: Int)

    @Query("DELETE FROM program_day WHERE programId = :programId")
    suspend fun deleteDaysOfProgram(programId: Long)

    @Query("DELETE FROM program WHERE id = :id")
    suspend fun deleteProgramRow(id: Long)

    @Transaction
    suspend fun deleteProgram(id: Long) {
        routines(id).forEach { deleteRoutine(it.id) }
        deleteDaysOfProgram(id)
        deleteProgramRow(id)
    }
}

@Dao
interface WorkoutDao {
    @Query("SELECT * FROM workout WHERE state = 'ACTIVE' ORDER BY id DESC LIMIT 1")
    fun observeActive(): Flow<WorkoutEntity?>

    @Query("SELECT * FROM workout WHERE state = 'ACTIVE' ORDER BY id DESC LIMIT 1")
    suspend fun active(): WorkoutEntity?

    @Query("SELECT * FROM workout WHERE id = :id")
    suspend fun get(id: Long): WorkoutEntity?

    @Query("SELECT * FROM workout WHERE id = :id")
    fun observe(id: Long): Flow<WorkoutEntity?>

    @Insert
    suspend fun insert(workout: WorkoutEntity): Long

    @Update
    suspend fun update(workout: WorkoutEntity)

    @Query("SELECT * FROM workout WHERE state = 'DONE' AND startedAt >= :from AND startedAt < :to ORDER BY startedAt")
    fun observeDone(from: Long, to: Long): Flow<List<WorkoutEntity>>

    @Query("SELECT * FROM workout WHERE state = 'DONE' AND startedAt >= :from AND startedAt < :to ORDER BY startedAt")
    suspend fun done(from: Long, to: Long): List<WorkoutEntity>

    @Query("SELECT * FROM workout WHERE state = 'DONE' ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<WorkoutEntity>>

    @Query("SELECT * FROM workout WHERE state = 'DONE' AND programId = :programId ORDER BY startedAt DESC LIMIT 1")
    suspend fun lastOfProgram(programId: Long): WorkoutEntity?

    @Query("SELECT * FROM workout_exercise WHERE workoutId = :workoutId ORDER BY position")
    fun observeExercises(workoutId: Long): Flow<List<WorkoutExerciseEntity>>

    @Query("SELECT * FROM workout_exercise WHERE workoutId = :workoutId ORDER BY position")
    suspend fun exercises(workoutId: Long): List<WorkoutExerciseEntity>

    @Query("SELECT * FROM workout_exercise WHERE id = :id")
    suspend fun exercise(id: Long): WorkoutExerciseEntity?

    @Insert
    suspend fun insertExercise(item: WorkoutExerciseEntity): Long

    @Update
    suspend fun updateExercise(item: WorkoutExerciseEntity)

    @Update
    suspend fun updateExercises(items: List<WorkoutExerciseEntity>)

    @Query("DELETE FROM workout_set WHERE workoutExerciseId = :workoutExerciseId")
    suspend fun deleteSetsOf(workoutExerciseId: Long)

    @Query("DELETE FROM workout_exercise WHERE id = :id")
    suspend fun deleteExerciseRow(id: Long)

    @Transaction
    suspend fun deleteExercise(id: Long) {
        deleteSetsOf(id)
        deleteExerciseRow(id)
    }

    @Query(
        "SELECT s.* FROM workout_set s JOIN workout_exercise e ON s.workoutExerciseId = e.id " +
            "WHERE e.workoutId = :workoutId ORDER BY e.position, s.position",
    )
    fun observeSets(workoutId: Long): Flow<List<WorkoutSetEntity>>

    @Query(
        "SELECT s.* FROM workout_set s JOIN workout_exercise e ON s.workoutExerciseId = e.id " +
            "WHERE e.workoutId = :workoutId ORDER BY e.position, s.position",
    )
    suspend fun sets(workoutId: Long): List<WorkoutSetEntity>

    @Query("SELECT * FROM workout_set WHERE id = :id")
    suspend fun set(id: Long): WorkoutSetEntity?

    @Insert
    suspend fun insertSet(set: WorkoutSetEntity): Long

    @Insert
    suspend fun insertSets(sets: List<WorkoutSetEntity>)

    @Update
    suspend fun updateSet(set: WorkoutSetEntity)

    @Update
    suspend fun updateSets(sets: List<WorkoutSetEntity>)

    @Query("DELETE FROM workout_set WHERE id = :id")
    suspend fun deleteSet(id: Long)

    @Query("DELETE FROM workout WHERE id = :id")
    suspend fun deleteWorkoutRow(id: Long)

    @Transaction
    suspend fun deleteWorkout(id: Long) {
        exercises(id).forEach { deleteExercise(it.id) }
        deleteWorkoutRow(id)
    }

    @Query(
        "SELECT w.id AS workoutId, w.routineId AS routineId, w.startedAt AS startedAt, e.id AS workoutExerciseId, " +
            "e.routineExerciseId AS routineExerciseId, e.exerciseId AS exerciseId, s.id AS setId, s.position AS position, " +
            "s.type AS type, s.weightKg AS weightKg, s.reps AS reps, s.durationSec AS durationSec, s.distanceM AS distanceM, " +
            "s.done AS done, s.targetWeightKg AS targetWeightKg, s.targetReps AS targetReps, s.side AS side, s.failure AS failure, " +
            "s.isMax AS isMax, s.extra AS extra, s.speedKmh AS speedKmh, s.incline AS incline, s.rir AS rir, s.rpe AS rpe, " +
            "e.target AS target, (w.noProg OR e.noProg) AS noProg " +
            "FROM workout_set s JOIN workout_exercise e ON s.workoutExerciseId = e.id JOIN workout w ON e.workoutId = w.id " +
            "WHERE w.state = 'DONE' AND e.exerciseId IN (:exerciseIds) ORDER BY w.startedAt, e.position, s.position",
    )
    suspend fun history(exerciseIds: List<String>): List<SetHistoryRow>

    @Query(
        "SELECT w.id AS workoutId, w.routineId AS routineId, w.startedAt AS startedAt, e.id AS workoutExerciseId, " +
            "e.routineExerciseId AS routineExerciseId, e.exerciseId AS exerciseId, s.id AS setId, s.position AS position, " +
            "s.type AS type, s.weightKg AS weightKg, s.reps AS reps, s.durationSec AS durationSec, s.distanceM AS distanceM, " +
            "s.done AS done, s.targetWeightKg AS targetWeightKg, s.targetReps AS targetReps, s.side AS side, s.failure AS failure, " +
            "s.isMax AS isMax, s.extra AS extra, s.speedKmh AS speedKmh, s.incline AS incline, s.rir AS rir, s.rpe AS rpe, " +
            "e.target AS target, (w.noProg OR e.noProg) AS noProg " +
            "FROM workout_set s JOIN workout_exercise e ON s.workoutExerciseId = e.id JOIN workout w ON e.workoutId = w.id " +
            "WHERE w.state = 'DONE' AND w.startedAt >= :from AND w.startedAt < :to ORDER BY w.startedAt, e.position, s.position",
    )
    fun observeHistoryBetween(from: Long, to: Long): Flow<List<SetHistoryRow>>

    @Query("SELECT exerciseId FROM workout_exercise e JOIN workout w ON e.workoutId = w.id WHERE w.state = 'DONE' ORDER BY w.startedAt DESC LIMIT 200")
    suspend fun recentExerciseIds(): List<String>

    /** The newest pinned note for an exercise, the message to your next self (openGym pinnedNoteFor). */
    @Query(
        "SELECT e.note FROM workout_exercise e JOIN workout w ON e.workoutId = w.id " +
            "WHERE e.exerciseId = :exerciseId AND e.notePin = 1 AND e.note IS NOT NULL AND w.id != :excludeWorkout " +
            "ORDER BY w.startedAt DESC LIMIT 1",
    )
    suspend fun pinnedNote(exerciseId: String, excludeWorkout: Long): String?

    @Query("SELECT * FROM workout WHERE state = 'DONE' ORDER BY startedAt DESC")
    fun observeAllDone(): Flow<List<WorkoutEntity>>
}
