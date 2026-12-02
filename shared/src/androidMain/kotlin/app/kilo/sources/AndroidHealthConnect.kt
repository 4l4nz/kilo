package app.kilo.sources

import app.kilo.i18n.tr
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.kilo.data.Composition
import app.kilo.data.ImportedMeasurement
import app.kilo.data.MeasurementSource
import app.kilo.domain.ActivityEnergy
import app.kilo.domain.DayActivity
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaZoneId
import java.time.Period
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.reflect.KClass
import java.time.Instant as JInstant

class AndroidHealthConnect(context: Context) : HealthConnectGateway {
    private val app = context.applicationContext
    private val client by lazy { HealthConnectClient.getOrCreate(app) }

    override fun availability(): HealthConnectAvailability = when (HealthConnectClient.getSdkStatus(app)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.NEEDS_UPDATE
        else -> HealthConnectAvailability.UNAVAILABLE
    }

    override suspend fun requestedPermissions(): Set<String> {
        val extra = buildSet {
            if (feature(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)) add(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
            if (feature(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)) add(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
        }
        return DATA_PERMISSIONS.keys + extra
    }

    override suspend fun grantedPermissions(): Set<String> =
        if (availability() != HealthConnectAvailability.AVAILABLE) emptySet() else client.permissionController.getGrantedPermissions()

    override suspend fun grantedLabels(): List<String> {
        val granted = grantedPermissions()
        return DATA_PERMISSIONS.filterKeys { it in granted }.values.distinct()
    }

    override suspend fun canReadInBackground(): Boolean =
        HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in grantedPermissions()

    private fun feature(id: Int): Boolean =
        runCatching { client.features.getFeatureStatus(id) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE }.getOrDefault(false)

    override suspend fun readMeasurements(from: Instant, to: Instant): List<ImportedMeasurement> {
        val granted = grantedPermissions()
        if (perm(WeightRecord::class) !in granted) return emptyList()
        val range = TimeRangeFilter.between(JInstant.ofEpochMilli(from.toEpochMilliseconds()), JInstant.ofEpochMilli(to.toEpochMilliseconds()))
        val own = app.packageName
        val weights = readAll(WeightRecord::class, range).filter { it.metadata.dataOrigin.packageName != own }
        if (weights.isEmpty()) return emptyList()
        val fats = readIfGranted(BodyFatRecord::class, range, granted)
        val bones = readIfGranted(BoneMassRecord::class, range, granted)
        val waters = readIfGranted(BodyWaterMassRecord::class, range, granted)
        val bmrs = readIfGranted(BasalMetabolicRateRecord::class, range, granted)
        return weights.map { w ->
            val kg = w.weight.inKilograms
            val origin = w.metadata.dataOrigin.packageName
            fun <T : Record> List<T>.near(time: (T) -> JInstant): T? = firstOrNull {
                it.metadata.dataOrigin.packageName == origin && abs(time(it).toEpochMilli() - w.time.toEpochMilli()) <= PAIR_WINDOW_MS
            }
            ImportedMeasurement(
                at = Instant.fromEpochMilliseconds(w.time.toEpochMilli()),
                weightKg = kg,
                source = MeasurementSource.HEALTH_CONNECT,
                externalId = w.metadata.id,
                composition = Composition(
                    bodyFatPct = fats.near { it.time }?.percentage?.value,
                    boneKg = bones.near { it.time }?.mass?.inKilograms,
                    waterPct = waters.near { it.time }?.mass?.inKilograms?.let { it / kg * 100 },
                    bmrKcal = bmrs.near { it.time }?.basalMetabolicRate?.inKilocaloriesPerDay?.roundToInt(),
                ),
            )
        }
    }

    override suspend fun readActivity(days: List<LocalDate>, zone: TimeZone, weightKg: Double): List<DayActivity> {
        if (days.isEmpty()) return emptyList()
        val granted = grantedPermissions()
        val zoneId = zone.toJavaZoneId()
        val first = days.min().toJavaLocalDate().atStartOfDay()
        val end = days.max().toJavaLocalDate().plusDays(1).atStartOfDay()
        val dayRange = TimeRangeFilter.between(first, end)

        val steps = if (perm(StepsRecord::class) in granted) {
            perDay(dayRange) { it.result[StepsRecord.COUNT_TOTAL]?.toInt() }
        } else {
            emptyMap()
        }
        val active = if (perm(ActiveCaloriesBurnedRecord::class) in granted) {
            perDay(dayRange, setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)) { it.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories }
        } else {
            emptyMap()
        }
        val sessions = if (perm(ExerciseSessionRecord::class) in granted) {
            readAll(
                ExerciseSessionRecord::class,
                TimeRangeFilter.between(first.atZone(zoneId).toInstant(), end.atZone(zoneId).toInstant()),
            )
        } else {
            emptyList()
        }

        return days.map { day ->
            val today = sessions.filter { it.startTime.atZone(zoneId).toLocalDate() == day.toJavaLocalDate() }
            var trainingKcal = 0.0
            var activeInSessions = 0.0
            var minutes = 0
            for (s in today) {
                val mins = (s.endTime.toEpochMilli() - s.startTime.toEpochMilli()) / 60_000.0
                minutes += mins.roundToInt()
                val sessionRange = TimeRangeFilter.between(s.startTime, s.endTime)
                val activeKcal = if (perm(ActiveCaloriesBurnedRecord::class) in granted) {
                    aggregateKcal(sessionRange, ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL) { it.inKilocalories }
                } else {
                    null
                }
                val totalKcal = if (activeKcal == null && perm(TotalCaloriesBurnedRecord::class) in granted) {
                    aggregateKcal(sessionRange, TotalCaloriesBurnedRecord.ENERGY_TOTAL) { it.inKilocalories }
                        // total includes resting burn; keep the part above roughly 1 kcal/kg/h
                        ?.let { (it - weightKg * mins / 60.0).coerceAtLeast(0.0) }
                } else {
                    null
                }
                val kcal = activeKcal ?: totalKcal ?: ActivityEnergy.metKcal(met(s.exerciseType), weightKg, mins)
                trainingKcal += kcal
                if (activeKcal != null) activeInSessions += activeKcal
            }
            val dayActive = active[day]
            DayActivity(
                epochDay = day.toEpochDays(),
                steps = steps[day],
                activeKcal = dayActive?.let { (it - activeInSessions).coerceAtLeast(0.0) },
                trainingKcal = trainingKcal,
                trainingMinutes = minutes,
                sessions = today.size,
                sessionTitles = today.map { it.title?.takeIf(String::isNotBlank) ?: exerciseLabel(it.exerciseType) },
            )
        }
    }

    private suspend fun <T> perDay(
        range: TimeRangeFilter,
        metrics: Set<androidx.health.connect.client.aggregate.AggregateMetric<*>> = setOf(StepsRecord.COUNT_TOTAL),
        value: (androidx.health.connect.client.aggregate.AggregationResultGroupedByPeriod) -> T?,
    ): Map<LocalDate, T> = guarded(emptyMap()) {
        client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(metrics, range, Period.ofDays(1)))
            .mapNotNull { group ->
                val v = value(group) ?: return@mapNotNull null
                val d = group.startTime.toLocalDate()
                LocalDate(d.year, d.monthValue, d.dayOfMonth) to v
            }
            .toMap()
    }

    private suspend fun <U : Any> aggregateKcal(
        range: TimeRangeFilter,
        metric: androidx.health.connect.client.aggregate.AggregateMetric<U>,
        kcal: (U) -> Double,
    ): Double? = guarded(null) {
        client.aggregate(AggregateRequest(setOf(metric), range))[metric]?.let(kcal)?.takeIf { it > 0 }
    }

    private suspend fun <T : Record> readIfGranted(type: KClass<T>, range: TimeRangeFilter, granted: Set<String>): List<T> =
        if (perm(type) in granted) guarded(emptyList()) { readAll(type, range) } else emptyList()

    private suspend fun <T : Record> readAll(type: KClass<T>, range: TimeRangeFilter): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        var pages = 0
        do {
            val response = client.readRecords(ReadRecordsRequest(type, range, pageSize = 1000, pageToken = token))
            out += response.records
            token = response.pageToken
            pages++
        } while (token != null && pages < MAX_PAGES)
        return out
    }

    private suspend fun <T> guarded(fallback: T, block: suspend () -> T): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            fallback
        }

    override fun openPermissionSettings() {
        val intent = Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS")
            .putExtra(Intent.EXTRA_PACKAGE_NAME, app.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallback = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }.recoverCatching { app.startActivity(fallback) }
    }

    override fun openInstall() {
        val uri = Uri.parse("market://details?id=$PROVIDER_PACKAGE&url=healthconnect%3A%2F%2Fonboarding")
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage("com.android.vending").putExtra("overlay", true)
            .putExtra("callerId", app.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }
    }

    private companion object {
        const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"
        const val PAIR_WINDOW_MS = 2 * 60_000L
        const val MAX_PAGES = 20

        fun perm(type: KClass<out Record>) = HealthPermission.getReadPermission(type)

        /** Read permissions with the label shown on the data sources page. */
        val DATA_PERMISSIONS: Map<String, String> = linkedMapOf(
            perm(WeightRecord::class) to tr("体重", "Weight"),
            perm(BodyFatRecord::class) to tr("体脂", "Body fat"),
            perm(BoneMassRecord::class) to tr("骨量", "Bone mass"),
            perm(BodyWaterMassRecord::class) to tr("水分", "Body water"),
            perm(BasalMetabolicRateRecord::class) to tr("基础代谢", "BMR"),
            perm(StepsRecord::class) to tr("步数", "Steps"),
            perm(ActiveCaloriesBurnedRecord::class) to tr("活动热量", "Active calories"),
            perm(TotalCaloriesBurnedRecord::class) to tr("活动热量", "Active calories"),
            perm(ExerciseSessionRecord::class) to tr("训练", "Workouts"),
        )

        fun met(type: Int): Double = when (type) {
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> 9.0
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> 7.0
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> 7.0
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> 8.0
            ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE, ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> 6.0
            ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> 6.0
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
            ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> 5.0
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> 3.5
            ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> 2.5
            else -> 5.0
        }

        fun exerciseLabel(type: Int): String = when (type) {
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> tr("跑步", "Running")
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> tr("骑行", "Cycling")
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> tr("游泳", "Swimming")
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "HIIT"
            ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> tr("划船机", "Rowing machine")
            ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> tr("椭圆机", "Elliptical")
            ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> tr("徒步", "Hiking")
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> tr("力量训练", "Strength training")
            ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> tr("自重训练", "Calisthenics")
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> tr("步行", "Walking")
            ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> tr("瑜伽", "Yoga")
            else -> tr("运动", "Exercise")
        }
    }
}
