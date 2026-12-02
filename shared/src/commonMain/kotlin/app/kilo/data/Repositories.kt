package app.kilo.data

import app.kilo.data.db.BodyDao
import app.kilo.data.db.BodyMeasurementEntity
import app.kilo.data.db.DiaryDao
import app.kilo.data.db.FoodEntryEntity
import app.kilo.data.db.GoalEntity
import app.kilo.data.db.ImportTombstoneEntity
import app.kilo.data.db.MaintenanceDao
import app.kilo.data.db.ProfileDao
import app.kilo.data.db.UserProfileEntity
import app.kilo.data.db.WaterEntryEntity
import app.kilo.domain.ActivityLevel
import app.kilo.domain.GoalType
import app.kilo.domain.Sex
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.minus

class ProfileRepository(
    private val dao: ProfileDao,
    private val body: BodyRepository,
    private val clock: AppClock,
) {
    val profile: Flow<UserProfile?> = dao.observeProfile().map { it?.toModel() }
    val goal: Flow<Goal?> = dao.observeCurrentGoal().map { it?.toModel() }

    /**
     * Saves profile and goal; records [currentWeightKg] when [recordWeight], as the setup starting
     * point during first run ([firstRun]) and as a manual weigh-in after that.
     */
    suspend fun save(profile: UserProfile, goal: Goal, currentWeightKg: Double, recordWeight: Boolean, firstRun: Boolean = false) {
        val now = clock.now()
        dao.upsertProfile(
            UserProfileEntity(
                sex = profile.sex.name,
                birthYear = profile.birthYear,
                heightCm = profile.heightCm,
                activityLevel = profile.activity.name,
                updatedAt = now.toEpochMilliseconds(),
            ),
        )
        dao.insertGoal(
            GoalEntity(
                type = goal.type.name,
                startWeightKg = goal.startWeightKg,
                targetWeightKg = goal.targetWeightKg,
                ratePerWeekKg = goal.ratePerWeekKg,
                budgetKcal = goal.budgetKcal,
                proteinG = goal.proteinG,
                carbsG = goal.carbsG,
                fatG = goal.fatG,
                effectiveFromEpochDay = clock.today().toEpochDays(),
                createdAt = now.toEpochMilliseconds(),
            ),
        )
        if (recordWeight) body.addManual(currentWeightKg, source = if (firstRun) MeasurementSource.SETUP else MeasurementSource.MANUAL)
    }

    private fun UserProfileEntity.toModel() = UserProfile(
        sex = Sex.valueOf(sex),
        birthYear = birthYear,
        heightCm = heightCm,
        activity = ActivityLevel.valueOf(activityLevel),
    )

    private fun GoalEntity.toModel() = Goal(
        type = GoalType.valueOf(type),
        startWeightKg = startWeightKg,
        targetWeightKg = targetWeightKg,
        ratePerWeekKg = ratePerWeekKg,
        budgetKcal = budgetKcal,
        proteinG = proteinG,
        carbsG = carbsG,
        fatG = fatG,
    )
}

class BodyRepository(
    private val dao: BodyDao,
    private val clock: AppClock,
) {
    val latest: Flow<BodyMeasurement?> = dao.observeLatest().map { it?.toModel() }
    val count: Flow<Int> = dao.observeCount()
    val latestBodyFat: Flow<BodyMeasurement?> = dao.observeLatestBodyFat().map { it?.toModel() }
    val latestComposition: Flow<BodyMeasurement?> = dao.observeLatestComposition().map { it?.toModel() }
    val firstAt: Flow<Instant?> = dao.observeFirstTimestamp().map { it?.let(Instant::fromEpochMilliseconds) }

    fun since(days: Int): Flow<List<BodyMeasurement>> {
        val from = clock.startOf(clock.today().minus(days, DateTimeUnit.DAY))
        return dao.observeSince(from.toEpochMilliseconds()).map { rows -> rows.map { it.toModel() } }
    }

    fun recent(limit: Int): Flow<List<BodyMeasurement>> = dao.observeRecent(limit).map { rows -> rows.map { it.toModel() } }

    /** The last weigh-in before [end]: what the weight was as of a past day. */
    fun latestBefore(end: Instant): Flow<BodyMeasurement?> = dao.observeLatestBefore(end.toEpochMilliseconds()).map { it?.toModel() }

    fun between(from: Instant, to: Instant): Flow<List<BodyMeasurement>> =
        dao.observeBetween(from.toEpochMilliseconds(), to.toEpochMilliseconds()).map { rows -> rows.map { it.toModel() } }

    fun lastAt(source: MeasurementSource): Flow<Instant?> = dao.observeLastAt(source.name).map { it?.let(Instant::fromEpochMilliseconds) }

    /** Typed in by the user (or confirmed from the AI chat): always kept, never merged away on entry. */
    suspend fun addManual(
        weightKg: Double,
        bodyFatPct: Double? = null,
        at: Instant = clock.now(),
        source: MeasurementSource = MeasurementSource.MANUAL,
    ): Long =
        dao.insert(
            BodyMeasurementEntity(
                timestamp = at.toEpochMilliseconds(),
                weightKg = weightKg,
                bodyFatPct = bodyFatPct,
                source = source.name,
            ),
        )

    /** An imported weigh-in, skipped when it is already here or was deleted after an earlier import. */
    suspend fun addImported(source: MeasurementSource, externalId: String, at: Instant, weightKg: Double, bodyFatPct: Double?): Boolean {
        if (dao.byExternal(source.name, externalId) != null || dao.isTombstoned(source.name, externalId)) return false
        dao.insert(BodyMeasurementEntity(timestamp = at.toEpochMilliseconds(), weightKg = weightKg, bodyFatPct = bodyFatPct, source = source.name, externalId = externalId))
        return true
    }

    suspend fun hasImported(source: MeasurementSource, externalId: String): Boolean =
        dao.byExternal(source.name, externalId) != null || dao.isTombstoned(source.name, externalId)

    /** Marks an imported record as handled (or deleted), so a later import skips it. */
    suspend fun markImported(source: String, externalId: String) = dao.insertTombstone(ImportTombstoneEntity(source, externalId, clock.now().toEpochMilliseconds()))

    suspend fun isMarked(source: String, externalId: String): Boolean = dao.isTombstoned(source, externalId)

    /** Deleting an imported record leaves a tombstone so the next sync does not bring it back. */
    suspend fun delete(id: Long) {
        val row = dao.byId(id) ?: return
        row.externalId?.let { dao.insertTombstone(ImportTombstoneEntity(row.source, it, clock.now().toEpochMilliseconds())) }
        dao.delete(id)
    }

    /** Deletes a record; the returned action puts it back as it was and lifts its tombstone. */
    suspend fun deleteUndoable(id: Long): (suspend () -> Unit)? {
        val row = dao.byId(id) ?: return null
        delete(id)
        return {
            dao.insert(row)
            row.externalId?.let { dao.deleteTombstone(row.source, it) }
        }
    }
}

internal fun BodyMeasurementEntity.toModel() = BodyMeasurement(
    id = id,
    at = Instant.fromEpochMilliseconds(timestamp),
    weightKg = weightKg,
    source = MeasurementSource.parse(source),
    composition = Composition(
        bodyFatPct = bodyFatPct,
        muscleKg = muscleKg,
        waterPct = waterPct,
        boneKg = boneKg,
        visceralFat = visceralFat,
        bmrKcal = bmrKcal,
    ),
)

class DiaryRepository(
    private val dao: DiaryDao,
    private val clock: AppClock,
) {
    fun food(epochDay: Int): Flow<List<FoodEntry>> = dao.observeFood(epochDay).map { rows -> rows.map { it.toModel() } }

    /** kcal per day for days in [fromDay]..[toDay]; days without entries are absent. */
    fun dayTotals(fromDay: Int, toDay: Int): Flow<Map<Int, Double>> =
        dao.observeDayTotals(fromDay, toDay).map { rows -> rows.associate { it.epochDay to it.kcal } }

    /** Returns the new row IDs in item order. */
    suspend fun addEntries(epochDay: Int, meal: Meal, items: List<NewFoodEntry>, source: EntrySource, photoPath: String?): List<Long> {
        val now = clock.now().toEpochMilliseconds()
        return dao.insertFoods(
            items.mapIndexed { index, item ->
                FoodEntryEntity(
                    epochDay = epochDay,
                    meal = meal.name,
                    name = item.name,
                    grams = item.grams,
                    amountLabel = item.amountLabel,
                    kcal = item.nutrition.kcal,
                    proteinG = item.nutrition.proteinG,
                    carbsG = item.nutrition.carbsG,
                    fatG = item.nutrition.fatG,
                    source = source.name,
                    confidence = item.confidence,
                    photoPath = photoPath,
                    createdAt = now + index, // keeps the confirm-page order
                    foodId = item.foodId,
                )
            },
        )
    }

    /** Rescales an entry to [grams]; entries without a weight keep their nutrition and only change meal. */
    suspend fun updateEntry(id: Long, grams: Double?, meal: Meal) {
        val row = dao.foodEntry(id) ?: return
        val old = row.grams
        val scaled = if (grams != null && old != null && old > 0 && grams > 0) {
            val f = grams / old
            row.copy(
                grams = grams,
                amountLabel = if (kotlin.math.abs(grams - old) < 0.5) row.amountLabel else null,
                kcal = row.kcal * f,
                proteinG = row.proteinG * f,
                carbsG = row.carbsG * f,
                fatG = row.fatG * f,
            )
        } else {
            row
        }
        dao.updateFood(scaled.copy(meal = meal.name))
    }

    suspend fun deleteEntry(id: Long) = dao.deleteFood(id)

    /** Deletes an entry; the returned action puts it back as it was, with the same ID and time. */
    suspend fun deleteEntryUndoable(id: Long): (suspend () -> Unit)? {
        val row = dao.foodEntry(id) ?: return null
        dao.deleteFood(id)
        return { dao.insertFood(row) }
    }

    fun waterMl(epochDay: Int): Flow<Int> = dao.observeWaterMl(epochDay)

    suspend fun addWater(ml: Int, epochDay: Int? = null): Long {
        val now = clock.now()
        return dao.insertWater(WaterEntryEntity(epochDay = epochDay ?: clock.localDateOf(now).toEpochDays(), ml = ml, timestamp = now.toEpochMilliseconds()))
    }

    suspend fun deleteWater(id: Long) = dao.deleteWater(id)

    /** Removes the latest water entry of [epochDay] (today when null). */
    suspend fun undoLastWater(epochDay: Int? = null) = dao.deleteLastWater(epochDay ?: clock.today().toEpochDays())

    private fun FoodEntryEntity.toModel() = FoodEntry(
        id = id,
        epochDay = epochDay,
        meal = Meal.parse(meal),
        name = name,
        grams = grams,
        amountLabel = amountLabel,
        kcal = kcal,
        proteinG = proteinG,
        carbsG = carbsG,
        fatG = fatG,
        source = EntrySource.parse(source),
        confidence = confidence,
        photoPath = photoPath,
        foodId = foodId,
        createdAt = Instant.fromEpochMilliseconds(createdAt),
    )
}

class DataResetter(
    private val maintenance: MaintenanceDao,
    private val secrets: SecretStore,
) {
    suspend fun clearAll() {
        maintenance.clearAiActions()
        maintenance.clearChat()
        maintenance.clearCustomFoods()
        maintenance.clearFood()
        maintenance.clearWater()
        maintenance.clearBody()
        maintenance.clearActivity()
        maintenance.clearTombstones()
        maintenance.clearWorkoutSets()
        maintenance.clearWorkoutExercises()
        maintenance.clearWorkouts()
        maintenance.clearProgramDays()
        maintenance.clearRoutineExercises()
        maintenance.clearRoutines()
        maintenance.clearPrograms()
        maintenance.clearCustomExercises()
        maintenance.clearDayPlans()
        maintenance.clearGoals()
        maintenance.clearSettings()
        maintenance.clearProfile()
        secrets.remove(SettingsRepository.SECRET_API_KEY)
        app.kilo.ai.AiPresets.all.forEach { secrets.remove(SettingsRepository.slotKey(it.id)) }
        secrets.remove(SourceSettings.SECRET_SCALE_KEY)
    }
}
