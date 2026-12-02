package app.kilo.data

import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalTime

/** The Xiaomi scale Kilo listens to; the bind key itself lives in [SecretStore]. */
data class BoundScale(val mac: String, val name: String)

/** Data sources, merge rules and the weigh reminder (PRD BD-07, BD-08, ST-03). */
class SourceSettings(
    private val dao: SettingDao,
    private val secrets: SecretStore,
) {
    val priority: Flow<List<MeasurementSource>> = dao.observe(KEY_PRIORITY).map(::parsePriority)
    val mergeWindowMinutes: Flow<Int> = dao.observe(KEY_MERGE_WINDOW).map { it?.toIntOrNull() ?: DEFAULT_MERGE_WINDOW_MIN }

    val openScaleEnabled: Flow<Boolean> = dao.observe(KEY_OS_ENABLED).map { it == "true" }
    val openScaleUserId: Flow<Long?> = dao.observe(KEY_OS_USER).map { it?.toLongOrNull() }
    val openScaleLastSync: Flow<Instant?> = dao.observe(KEY_OS_LAST_SYNC).map(::parseInstant)

    val healthConnectEnabled: Flow<Boolean> = dao.observe(KEY_HC_ENABLED).map { it == "true" }
    val healthConnectLastSync: Flow<Instant?> = dao.observe(KEY_HC_LAST_SYNC).map(::parseInstant)

    val scale: Flow<BoundScale?> = dao.observe(KEY_SCALE).map(::parseScale)
    val scaleIgnored: Flow<String?> = dao.observe(KEY_SCALE_IGNORED)

    val weighReminder: Flow<LocalTime?> = dao.observe(KEY_REMINDER).map { value -> value?.let { runCatching { LocalTime.parse(it) }.getOrNull() } }
    val stepGoal: Flow<Int> = dao.observe(KEY_STEP_GOAL).map { it?.toIntOrNull() ?: DEFAULT_STEP_GOAL }

    suspend fun priorityNow(): List<MeasurementSource> = parsePriority(dao.get(KEY_PRIORITY))
    suspend fun mergeWindowNow(): Int = dao.get(KEY_MERGE_WINDOW)?.toIntOrNull() ?: DEFAULT_MERGE_WINDOW_MIN
    suspend fun openScaleEnabledNow(): Boolean = dao.get(KEY_OS_ENABLED) == "true"
    suspend fun openScaleUserNow(): Long? = dao.get(KEY_OS_USER)?.toLongOrNull()
    suspend fun openScaleLastSyncNow(): Instant? = parseInstant(dao.get(KEY_OS_LAST_SYNC))
    suspend fun healthConnectEnabledNow(): Boolean = dao.get(KEY_HC_ENABLED) == "true"
    suspend fun healthConnectLastSyncNow(): Instant? = parseInstant(dao.get(KEY_HC_LAST_SYNC))
    suspend fun scaleNow(): BoundScale? = parseScale(dao.get(KEY_SCALE))
    suspend fun scaleKey(): String? = secrets.get(SECRET_SCALE_KEY)
    suspend fun scaleLastReadingNow(): String? = dao.get(KEY_SCALE_LAST_READING)
    suspend fun weighReminderNow(): LocalTime? = dao.get(KEY_REMINDER)?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    suspend fun setPriority(order: List<MeasurementSource>) = put(KEY_PRIORITY, order.joinToString(",") { it.name })
    suspend fun setMergeWindow(minutes: Int) = put(KEY_MERGE_WINDOW, minutes.toString())
    suspend fun setOpenScaleEnabled(enabled: Boolean) = put(KEY_OS_ENABLED, enabled.toString())
    suspend fun setOpenScaleUser(id: Long?) = if (id == null) dao.remove(KEY_OS_USER) else put(KEY_OS_USER, id.toString())
    suspend fun setOpenScaleLastSync(at: Instant?) = if (at == null) dao.remove(KEY_OS_LAST_SYNC) else put(KEY_OS_LAST_SYNC, at.toString())
    suspend fun setHealthConnectEnabled(enabled: Boolean) = put(KEY_HC_ENABLED, enabled.toString())
    suspend fun setHealthConnectLastSync(at: Instant?) = if (at == null) dao.remove(KEY_HC_LAST_SYNC) else put(KEY_HC_LAST_SYNC, at.toString())
    suspend fun setScaleIgnored(text: String?) = if (text == null) dao.remove(KEY_SCALE_IGNORED) else put(KEY_SCALE_IGNORED, text)
    suspend fun setScaleLastReading(signature: String) = put(KEY_SCALE_LAST_READING, signature)
    suspend fun setWeighReminder(time: LocalTime?) = if (time == null) dao.remove(KEY_REMINDER) else put(KEY_REMINDER, time.toString())
    suspend fun setStepGoal(steps: Int) = put(KEY_STEP_GOAL, steps.toString())

    suspend fun bindScale(scale: BoundScale, bindKey: String) {
        secrets.put(SECRET_SCALE_KEY, bindKey.lowercase())
        put(KEY_SCALE, "${scale.mac.uppercase()}|${scale.name}")
    }

    suspend fun unbindScale() {
        dao.remove(KEY_SCALE)
        dao.remove(KEY_SCALE_IGNORED)
        secrets.remove(SECRET_SCALE_KEY)
    }

    private suspend fun put(key: String, value: String) = dao.put(SettingEntity(key, value))

    companion object {
        const val SECRET_SCALE_KEY = "scale_bind_key"
        const val DEFAULT_MERGE_WINDOW_MIN = 10
        const val DEFAULT_STEP_GOAL = 8000
        val MERGE_WINDOW_CHOICES = listOf(5, 10, 15, 30)

        /** PRD BD-07 default order; AI-confirmed weights rank with manual ones. */
        val DEFAULT_PRIORITY = listOf(
            MeasurementSource.BLUETOOTH,
            MeasurementSource.OPENSCALE,
            MeasurementSource.HEALTH_CONNECT,
            MeasurementSource.MANUAL,
        )

        private const val KEY_PRIORITY = "src.priority"
        private const val KEY_MERGE_WINDOW = "src.mergeWindowMin"
        private const val KEY_OS_ENABLED = "src.openscale.enabled"
        private const val KEY_OS_USER = "src.openscale.userId"
        private const val KEY_OS_LAST_SYNC = "src.openscale.lastSync"
        private const val KEY_HC_ENABLED = "src.hc.enabled"
        private const val KEY_HC_LAST_SYNC = "src.hc.lastSync"
        private const val KEY_SCALE = "src.scale"
        private const val KEY_SCALE_IGNORED = "src.scale.ignored"
        private const val KEY_SCALE_LAST_READING = "src.scale.lastReading"
        private const val KEY_REMINDER = "reminder.weigh"
        private const val KEY_STEP_GOAL = "steps.goal"

        fun parsePriority(value: String?): List<MeasurementSource> {
            val parsed = value.orEmpty().split(',').mapNotNull { name -> DEFAULT_PRIORITY.firstOrNull { it.name == name.trim() } }.distinct()
            return parsed + DEFAULT_PRIORITY.filter { it !in parsed }
        }

        private fun parseInstant(value: String?): Instant? = value?.let { runCatching { Instant.parse(it) }.getOrNull() }

        private fun parseScale(value: String?): BoundScale? {
            val parts = value?.split('|', limit = 2) ?: return null
            if (parts.size != 2 || parts[0].isBlank()) return null
            return BoundScale(parts[0], parts[1])
        }
    }
}
