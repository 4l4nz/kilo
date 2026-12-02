package app.kilo.sources

import app.kilo.data.ActivityRepository
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.ImportResult
import app.kilo.data.MeasurementImporter
import app.kilo.data.SourceSettings
import app.kilo.data.today
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.minus
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

data class SyncState(
    val running: Boolean = false,
    val openScaleError: String? = null,
    val healthConnectError: String? = null,
)

/** Pulls weigh-ins and activity from openScale and Health Connect into the local database. */
class SyncService(
    private val healthConnect: HealthConnectGateway,
    private val openScale: OpenScaleGateway,
    private val importer: MeasurementImporter,
    private val activity: ActivityRepository,
    private val settings: SourceSettings,
    private val body: BodyRepository,
    private val clock: AppClock,
) {
    private val mutex = Mutex()
    private var lastRun: Instant? = null
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** Skips the run when the last one finished less than [minInterval] ago. */
    suspend fun syncIfStale(minInterval: Duration = 2.minutes, background: Boolean = false) {
        val last = lastRun
        if (last != null && clock.now() - last < minInterval) return
        syncAll(background)
    }

    suspend fun syncAll(background: Boolean = false): ImportResult = mutex.withLock {
        _state.update { it.copy(running = true) }
        try {
            val os = runSource({ e -> _state.update { it.copy(openScaleError = e) } }) { syncOpenScale() }
            val hc = runSource({ e -> _state.update { it.copy(healthConnectError = e) } }) { syncHealthConnect(background) }
            lastRun = clock.now()
            os + hc
        } finally {
            _state.update { it.copy(running = false) }
        }
    }

    private suspend fun runSource(onError: (String?) -> Unit, block: suspend () -> ImportResult): ImportResult =
        try {
            block().also { onError(null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e.message ?: e::class.simpleName ?: "error")
            ImportResult.NONE
        }

    private suspend fun syncOpenScale(): ImportResult {
        if (!settings.openScaleEnabledNow() || openScale.state() != OpenScaleState.READY) return ImportResult.NONE
        val userId = settings.openScaleUserNow() ?: openScale.users().singleOrNull()?.id?.also { settings.setOpenScaleUser(it) } ?: return ImportResult.NONE
        val since = settings.openScaleLastSyncNow()?.minus(OVERLAP)
        val records = openScale.measurements(userId).filter { since == null || it.at >= since }
        val result = importer.import(records)
        settings.setOpenScaleLastSync(clock.now())
        return result
    }

    private suspend fun syncHealthConnect(background: Boolean): ImportResult {
        if (!settings.healthConnectEnabledNow() || healthConnect.availability() != HealthConnectAvailability.AVAILABLE) return ImportResult.NONE
        if (healthConnect.grantedPermissions().isEmpty()) return ImportResult.NONE
        if (background && !healthConnect.canReadInBackground()) return ImportResult.NONE
        val now = clock.now()
        val from = settings.healthConnectLastSyncNow()?.minus(OVERLAP) ?: (now - FIRST_SYNC)
        val result = importer.import(healthConnect.readMeasurements(from, now))

        val today = clock.today()
        val days = (ACTIVITY_DAYS - 1 downTo 0).map { today.minus(it, DateTimeUnit.DAY) }
        val weight = body.latest.first()?.weightKg ?: DEFAULT_WEIGHT_KG
        activity.save(healthConnect.readActivity(days, clock.zone, weight))
        settings.setHealthConnectLastSync(now)
        return result
    }

    private companion object {
        val OVERLAP = 2.days
        val FIRST_SYNC = 365.days
        const val ACTIVITY_DAYS = 7
        const val DEFAULT_WEIGHT_KG = 70.0
    }
}
