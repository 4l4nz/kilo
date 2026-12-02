package app.kilo.sources

import app.kilo.data.SourceSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Process-wide scope for work that outlives a screen (scale sessions, receivers). */
class AppScope : CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** System screens the data sources page links to. */
interface SystemActions {
    fun openAppSettings()
    fun openBluetoothSettings()
}

/** Work that runs while Kilo is on screen: periodic sync, openScale change events, listening for the scale. */
class ForegroundSession(
    private val sync: SyncService,
    private val openScale: OpenScaleGateway,
    private val scanner: ScaleScanner,
    private val processor: ScaleReadingProcessor,
    private val settings: SourceSettings,
) {
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    suspend fun run() {
        coroutineScope {
            launch {
                while (true) {
                    sync.syncIfStale()
                    delay(5.minutes)
                }
            }
            launch {
                combine(settings.openScaleEnabled, settings.openScaleUserId) { enabled, user -> user.takeIf { enabled } }
                    .collectLatest { user ->
                        if (user != null && openScale.state() == OpenScaleState.READY) {
                            openScale.changes(user).debounce(3.seconds).collect { sync.syncAll() }
                        }
                    }
            }
            launch {
                settings.scale.collectLatest { scale ->
                    if (scale == null) return@collectLatest
                    while (true) {
                        if (scanner.state() == BluetoothState.READY) {
                            scanner.listen(scale.mac).collect { processor.onAdvert(it) }
                        }
                        delay(5.seconds)
                    }
                }
            }
        }
    }
}

/** Re-arms what the OS forgets after a reboot or update: the periodic sync. */
class BackgroundSetup(
    private val reminders: Reminders,
    private val scanner: ScaleScanner,
) {
    fun ensure() {
        reminders.schedulePeriodicSync()
        scanner.cancelBackgroundScan()
    }
}
