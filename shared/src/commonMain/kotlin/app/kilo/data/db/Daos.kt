package app.kilo.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun observeProfile(): Flow<UserProfileEntity?>

    @Upsert
    suspend fun upsertProfile(profile: UserProfileEntity)

    @Query("SELECT * FROM goal ORDER BY effectiveFromEpochDay DESC, id DESC LIMIT 1")
    fun observeCurrentGoal(): Flow<GoalEntity?>

    @Insert
    suspend fun insertGoal(goal: GoalEntity): Long
}

@Dao
interface BodyDao {
    @Insert
    suspend fun insert(measurement: BodyMeasurementEntity): Long

    @Query("SELECT * FROM body_measurement ORDER BY timestamp DESC LIMIT 1")
    fun observeLatest(): Flow<BodyMeasurementEntity?>

    @Query("SELECT * FROM body_measurement WHERE timestamp >= :fromMillis ORDER BY timestamp ASC")
    fun observeSince(fromMillis: Long): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurement WHERE timestamp < :beforeMillis ORDER BY timestamp DESC LIMIT 1")
    fun observeLatestBefore(beforeMillis: Long): Flow<BodyMeasurementEntity?>

    @Query("SELECT * FROM body_measurement WHERE timestamp >= :fromMillis AND timestamp < :toMillis ORDER BY timestamp ASC")
    fun observeBetween(fromMillis: Long, toMillis: Long): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurement ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT COUNT(*) FROM body_measurement")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM body_measurement WHERE bodyFatPct IS NOT NULL ORDER BY timestamp DESC LIMIT 1")
    fun observeLatestBodyFat(): Flow<BodyMeasurementEntity?>

    @Query("SELECT MIN(timestamp) FROM body_measurement")
    fun observeFirstTimestamp(): Flow<Long?>

    @Query("DELETE FROM body_measurement WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM body_measurement WHERE id IN (:ids)")
    suspend fun deleteAll(ids: List<Long>)

    @Update
    suspend fun update(measurement: BodyMeasurementEntity)

    @Query("SELECT * FROM body_measurement WHERE id = :id")
    suspend fun byId(id: Long): BodyMeasurementEntity?

    @Query("SELECT * FROM body_measurement WHERE source = :source AND externalId = :externalId LIMIT 1")
    suspend fun byExternal(source: String, externalId: String): BodyMeasurementEntity?

    @Query("SELECT * FROM body_measurement WHERE timestamp BETWEEN :fromMillis AND :toMillis ORDER BY timestamp ASC")
    suspend fun between(fromMillis: Long, toMillis: Long): List<BodyMeasurementEntity>

    @Query(
        """SELECT * FROM body_measurement
           WHERE muscleKg IS NOT NULL OR waterPct IS NOT NULL OR boneKg IS NOT NULL OR visceralFat IS NOT NULL OR bmrKcal IS NOT NULL
           ORDER BY timestamp DESC LIMIT 1""",
    )
    fun observeLatestComposition(): Flow<BodyMeasurementEntity?>

    @Query("SELECT MAX(timestamp) FROM body_measurement WHERE source = :source")
    fun observeLastAt(source: String): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTombstone(tombstone: ImportTombstoneEntity)

    @Query("SELECT COUNT(*) > 0 FROM import_tombstone WHERE source = :source AND externalId = :externalId")
    suspend fun isTombstoned(source: String, externalId: String): Boolean

    @Query("DELETE FROM import_tombstone WHERE source = :source AND externalId = :externalId")
    suspend fun deleteTombstone(source: String, externalId: String)
}

@Dao
interface ActivityDao {
    @Upsert
    suspend fun upsert(days: List<ActivityDayEntity>)

    @Query("SELECT * FROM activity_day WHERE epochDay = :day")
    fun observe(day: Int): Flow<ActivityDayEntity?>

    @Query("SELECT * FROM activity_day WHERE epochDay = :day")
    suspend fun get(day: Int): ActivityDayEntity?
}

@Dao
interface DiaryDao {
    @Query("SELECT * FROM food_entry WHERE epochDay = :day ORDER BY createdAt ASC")
    fun observeFood(day: Int): Flow<List<FoodEntryEntity>>

    @Insert
    suspend fun insertFood(entry: FoodEntryEntity): Long

    @Insert
    suspend fun insertFoods(entries: List<FoodEntryEntity>): List<Long>

    @Query("SELECT * FROM food_entry WHERE id = :id")
    suspend fun foodEntry(id: Long): FoodEntryEntity?

    @Update
    suspend fun updateFood(entry: FoodEntryEntity)

    @Query("DELETE FROM food_entry WHERE id = :id")
    suspend fun deleteFood(id: Long)

    @Query("SELECT epochDay, SUM(kcal) AS kcal FROM food_entry WHERE epochDay BETWEEN :from AND :to GROUP BY epochDay")
    fun observeDayTotals(from: Int, to: Int): Flow<List<DayTotalRow>>

    /** Latest entry of each distinct food name. */
    @Query("SELECT * FROM food_entry WHERE id IN (SELECT MAX(id) FROM food_entry GROUP BY name) ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentDistinct(limit: Int): Flow<List<FoodEntryEntity>>

    /** Foods logged at least twice, most logged first, represented by their latest entry. */
    @Query(
        """SELECT f.* FROM food_entry f
           JOIN (SELECT name, COUNT(*) AS c, MAX(id) AS mid FROM food_entry GROUP BY name HAVING COUNT(*) >= 2) g ON f.id = g.mid
           ORDER BY g.c DESC, f.createdAt DESC LIMIT :limit""",
    )
    fun observeFrequent(limit: Int): Flow<List<FoodEntryEntity>>

    @Query("SELECT COALESCE(SUM(ml), 0) FROM water_entry WHERE epochDay = :day")
    fun observeWaterMl(day: Int): Flow<Int>

    @Insert
    suspend fun insertWater(entry: WaterEntryEntity): Long

    @Query("DELETE FROM water_entry WHERE id = (SELECT id FROM water_entry WHERE epochDay = :day ORDER BY timestamp DESC LIMIT 1)")
    suspend fun deleteLastWater(day: Int)

    @Query("DELETE FROM water_entry WHERE id = :id")
    suspend fun deleteWater(id: Long)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_message ORDER BY createdAt ASC, id ASC")
    fun observeMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_message WHERE status = 'DONE' ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun recentDone(limit: Int): List<ChatMessageEntity>

    @Insert
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("UPDATE chat_message SET text = :text, status = :status WHERE id = :id")
    suspend fun updateMessage(id: Long, text: String, status: String)

    @Query("SELECT * FROM ai_action ORDER BY createdAt ASC, id ASC")
    fun observeActions(): Flow<List<AiActionEntity>>

    @Query("SELECT * FROM ai_action WHERE messageId = :messageId ORDER BY id ASC")
    suspend fun actionsFor(messageId: Long): List<AiActionEntity>

    @Query("SELECT * FROM ai_action WHERE id = :id")
    suspend fun action(id: Long): AiActionEntity?

    @Insert
    suspend fun insertAction(action: AiActionEntity): Long

    @Update
    suspend fun updateAction(action: AiActionEntity)

    @Query("DELETE FROM ai_action")
    suspend fun clearActions()

    @Query("DELETE FROM chat_message")
    suspend fun clearMessages()
}

@Dao
interface FoodDao {
    /**
     * Name, alias, full pinyin or initials. [q] is the trimmed query, [like] the same text with
     * LIKE wildcards escaped (names such as "黑巧克力(70%)" contain them).
     */
    @Query(
        """SELECT * FROM food
           WHERE name LIKE '%' || :like || '%' ESCAPE '\'
              OR aliases LIKE '%' || :like || '%' ESCAPE '\'
              OR pinyin LIKE :like || '%' ESCAPE '\'
              OR initials LIKE :like || '%' ESCAPE '\'
           ORDER BY CASE
                      WHEN name = :q THEN 0
                      WHEN aliases LIKE '%|' || :like || '|%' ESCAPE '\' THEN 1
                      WHEN name LIKE :like || '%' ESCAPE '\' THEN 2
                      WHEN aliases LIKE '%|' || :like || '%' ESCAPE '\' THEN 3
                      WHEN pinyin LIKE :like || '%' ESCAPE '\' OR initials LIKE :like || '%' ESCAPE '\' THEN 4
                      ELSE 5
                    END,
                    CASE WHEN source = 'CUSTOM' THEN 0 ELSE 1 END, popularity DESC, length(name)
           LIMIT 40""",
    )
    fun search(q: String, like: String): Flow<List<FoodEntity>>

    /**
     * English search ([like] lowercased, wildcards escaped). English names put the head noun last,
     * so it ranks: the whole name or an alias; the name before any "(…)"; that name ending in the
     * word ("Kung pao chicken" for "chicken"); the word anywhere, then as a prefix; the same in the
     * aliases; pinyin; anything containing it. Foods without an English name use their own.
     */
    @Query(
        """SELECT * FROM food
           WHERE nameEn LIKE '%' || :like || '%' ESCAPE '\'
              OR name LIKE '%' || :like || '%' ESCAPE '\'
              OR aliases LIKE '%' || :like || '%' ESCAPE '\'
              OR pinyin LIKE :like || '%' ESCAPE '\'
              OR initials LIKE :like || '%' ESCAPE '\'
           ORDER BY CASE
                      WHEN lower((CASE WHEN nameEn = '' THEN name ELSE nameEn END)) = :like OR aliases LIKE '%|' || :like || '|%' ESCAPE '\' THEN 0
                      WHEN lower(CASE WHEN instr((CASE WHEN nameEn = '' THEN name ELSE nameEn END), ' (') > 0 THEN substr((CASE WHEN nameEn = '' THEN name ELSE nameEn END), 1, instr((CASE WHEN nameEn = '' THEN name ELSE nameEn END), ' (') - 1) ELSE (CASE WHEN nameEn = '' THEN name ELSE nameEn END) END) = :like THEN 1
                      WHEN lower(CASE WHEN instr((CASE WHEN nameEn = '' THEN name ELSE nameEn END), ' (') > 0 THEN substr((CASE WHEN nameEn = '' THEN name ELSE nameEn END), 1, instr((CASE WHEN nameEn = '' THEN name ELSE nameEn END), ' (') - 1) ELSE (CASE WHEN nameEn = '' THEN name ELSE nameEn END) END) LIKE '% ' || :like ESCAPE '\' THEN 2
                      WHEN (' ' || replace(replace(replace(replace(lower((CASE WHEN nameEn = '' THEN name ELSE nameEn END)), '(', ' '), ')', ' '), ',', ' '), '-', ' ') || ' ') LIKE '% ' || :like || ' %' ESCAPE '\' THEN 3
                      WHEN (' ' || replace(replace(replace(replace(lower((CASE WHEN nameEn = '' THEN name ELSE nameEn END)), '(', ' '), ')', ' '), ',', ' '), '-', ' ') || ' ') LIKE '% ' || :like || '%' ESCAPE '\' THEN 4
                      WHEN replace(replace(replace(lower(aliases), '(', ' '), ')', ' '), '|', ' | ') LIKE '% ' || :like || ' %' ESCAPE '\' THEN 5
                      WHEN replace(replace(replace(lower(aliases), '(', ' '), ')', ' '), '|', ' | ') LIKE '% ' || :like || '%' ESCAPE '\' THEN 6
                      WHEN pinyin LIKE :like || '%' ESCAPE '\' OR initials LIKE :like || '%' ESCAPE '\' THEN 7
                      ELSE 8
                    END,
                    CASE WHEN source = 'CUSTOM' THEN 0 ELSE 1 END, popularity DESC, length((CASE WHEN nameEn = '' THEN name ELSE nameEn END))
           LIMIT 40""",
    )
    fun searchEnglish(like: String): Flow<List<FoodEntity>>

    @Query("SELECT * FROM food WHERE name = :name ORDER BY CASE WHEN source = 'CUSTOM' THEN 0 ELSE 1 END LIMIT 1")
    suspend fun byName(name: String): FoodEntity?

    @Query("SELECT * FROM food WHERE id = :id")
    suspend fun byId(id: Long): FoodEntity?

    /** One alias, matched whole; [like] is the alias with LIKE wildcards escaped. */
    @Query(
        """SELECT * FROM food WHERE aliases LIKE '%|' || :like || '|%' ESCAPE '\'
           ORDER BY CASE WHEN source = 'CUSTOM' THEN 0 ELSE 1 END, popularity DESC LIMIT 1""",
    )
    suspend fun byAlias(like: String): FoodEntity?

    /** "鸡蛋" → "鸡蛋(水煮)", "鸡蛋(煎)"…: the user's own first, then the most eaten. */
    @Query(
        """SELECT * FROM food WHERE name LIKE :like || '(%' ESCAPE '\'
           ORDER BY CASE WHEN source = 'CUSTOM' THEN 0 ELSE 1 END, popularity DESC, length(name) LIMIT 1""",
    )
    suspend fun byBaseName(like: String): FoodEntity?

    @Query("SELECT * FROM food WHERE category = :category ORDER BY popularity DESC, pinyin")
    fun observeCategory(category: String): Flow<List<FoodEntity>>

    @Insert
    suspend fun insert(food: FoodEntity): Long

    @Upsert
    suspend fun upsertAll(foods: List<FoodEntity>)

    @Query("SELECT * FROM food WHERE builtinKey IS NOT NULL")
    suspend fun builtins(): List<FoodEntity>

    @Query("SELECT COUNT(*) FROM food WHERE builtinKey IS NOT NULL")
    suspend fun builtinCount(): Int

    @Query("SELECT id, image FROM food WHERE id IN (:ids) AND image IS NOT NULL")
    suspend fun images(ids: List<Long>): List<FoodImageRow>

    @Query("SELECT * FROM food WHERE source = 'CUSTOM' ORDER BY createdAt DESC")
    fun observeCustom(): Flow<List<FoodEntity>>
}

@Dao
interface SettingDao {
    @Query("SELECT value FROM setting WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Query("SELECT value FROM setting WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(setting: SettingEntity)

    @Query("DELETE FROM setting WHERE `key` = :key")
    suspend fun remove(key: String)
}

@Dao
interface MaintenanceDao {
    @Query("DELETE FROM user_profile")
    suspend fun clearProfile()

    @Query("DELETE FROM goal")
    suspend fun clearGoals()

    @Query("DELETE FROM body_measurement")
    suspend fun clearBody()

    @Query("DELETE FROM food_entry")
    suspend fun clearFood()

    @Query("DELETE FROM water_entry")
    suspend fun clearWater()

    @Query("DELETE FROM setting")
    suspend fun clearSettings()

    @Query("DELETE FROM food WHERE source = 'CUSTOM'")
    suspend fun clearCustomFoods()

    @Query("DELETE FROM ai_action")
    suspend fun clearAiActions()

    @Query("DELETE FROM chat_message")
    suspend fun clearChat()

    @Query("DELETE FROM activity_day")
    suspend fun clearActivity()

    @Query("DELETE FROM workout_set")
    suspend fun clearWorkoutSets()

    @Query("DELETE FROM workout_exercise")
    suspend fun clearWorkoutExercises()

    @Query("DELETE FROM workout")
    suspend fun clearWorkouts()

    @Query("DELETE FROM program_day")
    suspend fun clearProgramDays()

    @Query("DELETE FROM routine_exercise")
    suspend fun clearRoutineExercises()

    @Query("DELETE FROM routine")
    suspend fun clearRoutines()

    @Query("DELETE FROM program")
    suspend fun clearPrograms()

    @Query("DELETE FROM exercise WHERE custom = 1")
    suspend fun clearCustomExercises()

    @Query("DELETE FROM day_plan")
    suspend fun clearDayPlans()

    @Query("DELETE FROM import_tombstone")
    suspend fun clearTombstones()
}
