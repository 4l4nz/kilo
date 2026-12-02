package app.kilo.ui.sources

import app.kilo.i18n.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.BodyRepository
import app.kilo.data.BoundScale
import app.kilo.data.MeasurementSource
import app.kilo.data.SourceSettings
import app.kilo.domain.scale.S400Decoder
import app.kilo.sources.BluetoothState
import app.kilo.sources.HealthConnectAvailability
import app.kilo.sources.HealthConnectGateway
import app.kilo.sources.OpenScaleGateway
import app.kilo.sources.OpenScaleState
import app.kilo.sources.OpenScaleUnreachableException
import app.kilo.sources.OpenScaleUser
import app.kilo.sources.Reminders
import app.kilo.sources.ScaleAdvert
import app.kilo.sources.ScaleEvent
import app.kilo.sources.ScaleReadingProcessor
import app.kilo.sources.ScaleScanner
import app.kilo.sources.SyncService
import app.kilo.sources.SyncState
import app.kilo.sources.SystemActions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalTime

/** What the platform reports right now; refreshed while the page is open. */
data class PlatformSnapshot(
    val openScale: OpenScaleState = OpenScaleState.NOT_INSTALLED,
    val openScalePermission: String? = null,
    val openScaleUsers: List<OpenScaleUser> = emptyList(),
    val openScaleReachable: Boolean = true,
    val health: HealthConnectAvailability = HealthConnectAvailability.UNAVAILABLE,
    val healthRequested: Set<String> = emptySet(),
    val healthLabels: List<String> = emptyList(),
    val healthBackground: Boolean = false,
    val bluetooth: BluetoothState = BluetoothState.UNSUPPORTED,
    val scanPermissions: List<String> = emptyList(),
    val notificationPermission: String? = null,
    val canNotify: Boolean = false,
)

data class SourceToggles(
    val openScaleEnabled: Boolean = false,
    val openScaleUserId: Long? = null,
    val openScaleLastSync: Instant? = null,
    val healthEnabled: Boolean = false,
    val healthLastSync: Instant? = null,
)

data class ScaleSettingsUi(
    val bound: BoundScale? = null,
    val ignored: String? = null,
    val lastAt: Instant? = null,
)

data class RulesUi(
    val priority: List<MeasurementSource> = SourceSettings.DEFAULT_PRIORITY,
    val mergeWindow: Int = SourceSettings.DEFAULT_MERGE_WINDOW_MIN,
    val reminder: LocalTime? = null,
)

data class DiscoveryUi(val running: Boolean = false, val found: List<ScaleAdvert> = emptyList())

data class DataSourcesUiState(
    val platform: PlatformSnapshot = PlatformSnapshot(),
    val toggles: SourceToggles = SourceToggles(),
    val scale: ScaleSettingsUi = ScaleSettingsUi(),
    val rules: RulesUi = RulesUi(),
    val discovery: DiscoveryUi = DiscoveryUi(),
    val sync: SyncState = SyncState(),
    val scaleEvent: ScaleEvent? = null,
)

class DataSourcesViewModel(
    private val settings: SourceSettings,
    private val healthConnect: HealthConnectGateway,
    private val openScale: OpenScaleGateway,
    private val scanner: ScaleScanner,
    private val reminders: Reminders,
    private val system: SystemActions,
    private val sync: SyncService,
    processor: ScaleReadingProcessor,
    body: BodyRepository,
) : ViewModel() {
    private val platform = MutableStateFlow(PlatformSnapshot())
    private val discovery = MutableStateFlow(DiscoveryUi())
    private var discoverJob: Job? = null

    private val toggles = combine(
        settings.openScaleEnabled,
        settings.openScaleUserId,
        settings.openScaleLastSync,
        settings.healthConnectEnabled,
        settings.healthConnectLastSync,
    ) { osOn, osUser, osSync, hcOn, hcSync -> SourceToggles(osOn, osUser, osSync, hcOn, hcSync) }

    private val scaleSettings = combine(settings.scale, settings.scaleIgnored, body.lastAt(MeasurementSource.BLUETOOTH)) { bound, ignored, last ->
        ScaleSettingsUi(bound, ignored, last)
    }

    private val rules = combine(settings.priority, settings.mergeWindowMinutes, settings.weighReminder) { p, w, r -> RulesUi(p, w, r) }

    private val core = combine(platform, toggles, scaleSettings, rules) { p, t, s, r -> DataSourcesUiState(platform = p, toggles = t, scale = s, rules = r) }

    val state: StateFlow<DataSourcesUiState> = combine(core, discovery, sync.state, processor.events) { base, d, syncState, event ->
        base.copy(discovery = d, sync = syncState, scaleEvent = event)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DataSourcesUiState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val osState = openScale.state()
            val osResult = if (osState == OpenScaleState.READY) runCatching { openScale.users() } else Result.success(emptyList())
            val osReachable = osResult.exceptionOrNull() !is OpenScaleUnreachableException
            val wasReachable = platform.value.openScaleReachable
            val hc = healthConnect.availability()
            val ready = hc == HealthConnectAvailability.AVAILABLE
            platform.value = PlatformSnapshot(
                openScale = osState,
                openScalePermission = openScale.permission(),
                openScaleUsers = osResult.getOrDefault(emptyList()),
                openScaleReachable = osReachable,
                health = hc,
                healthRequested = if (ready) runCatching { healthConnect.requestedPermissions() }.getOrDefault(emptySet()) else emptySet(),
                healthLabels = if (ready) runCatching { healthConnect.grantedLabels() }.getOrDefault(emptyList()) else emptyList(),
                healthBackground = ready && runCatching { healthConnect.canReadInBackground() }.getOrDefault(false),
                bluetooth = scanner.state(),
                scanPermissions = scanner.permissions(),
                notificationPermission = reminders.notificationPermission(),
                canNotify = reminders.canNotify(),
            )
            if (osReachable && !wasReachable && settings.openScaleEnabledNow()) sync.syncAll()
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            sync.syncAll()
            refresh()
        }
    }

    // openScale

    fun setOpenScaleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setOpenScaleEnabled(enabled)
            refresh()
            if (enabled) sync.syncAll()
        }
    }

    fun openOpenScale() = openScale.open()

    fun selectOpenScaleUser(user: OpenScaleUser) {
        viewModelScope.launch {
            settings.setOpenScaleUser(user.id)
            settings.setOpenScaleLastSync(null)
            sync.syncAll()
        }
    }

    // Health Connect

    fun onHealthGranted(granted: Set<String>) {
        viewModelScope.launch {
            if (granted.isNotEmpty()) settings.setHealthConnectEnabled(true)
            refresh()
            if (granted.isNotEmpty()) sync.syncAll()
        }
    }

    fun setHealthEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setHealthConnectEnabled(enabled)
            if (enabled) sync.syncAll()
        }
    }

    fun installHealthConnect() = healthConnect.openInstall()

    fun manageHealthPermissions() = healthConnect.openPermissionSettings()

    // Scale

    fun openBluetoothSettings() = system.openBluetoothSettings()

    fun openAppSettings() = system.openAppSettings()

    fun startDiscovery() {
        refresh()
        if (scanner.state() != BluetoothState.READY) return
        discoverJob?.cancel()
        discovery.value = DiscoveryUi(running = true)
        discoverJob = viewModelScope.launch {
            withTimeoutOrNull(DISCOVERY_MS) {
                scanner.discover().collect { raw ->
                    val s400 = S400Decoder.isS400(raw.serviceData)
                    val advert = if (s400 && raw.name.isNullOrBlank()) raw.copy(name = DEFAULT_SCALE_NAME) else raw
                    discovery.update { d ->
                        val others = d.found.filterNot { it.mac == advert.mac }
                        val sorted = (others + advert).sortedWith(
                            compareByDescending<ScaleAdvert> { S400Decoder.isS400(it.serviceData) }.thenByDescending { it.rssi },
                        )
                        d.copy(found = sorted.take(8))
                    }
                }
            }
            discovery.update { it.copy(running = false) }
        }
    }

    fun stopDiscovery() {
        discoverJob?.cancel()
        discovery.update { it.copy(running = false) }
    }

    /** Returns false when the MAC or key is malformed. */
    fun bindScale(mac: String, name: String?, key: String): Boolean {
        val normalized = S400Decoder.normalizeMac(mac) ?: return false
        val cleanKey = key.trim().lowercase()
        if (!S400Decoder.isValidBindKey(cleanKey)) return false
        stopDiscovery()
        viewModelScope.launch {
            settings.bindScale(BoundScale(normalized, name?.takeIf { it.isNotBlank() } ?: DEFAULT_SCALE_NAME), cleanKey)
            settings.setScaleIgnored(null)
        }
        return true
    }

    fun unbindScale() {
        viewModelScope.launch { settings.unbindScale() }
    }

    fun clearIgnored() {
        viewModelScope.launch { settings.setScaleIgnored(null) }
    }

    // Rules

    fun setPriority(order: List<MeasurementSource>) {
        viewModelScope.launch { settings.setPriority(order) }
    }

    fun move(source: MeasurementSource, up: Boolean) {
        viewModelScope.launch {
            val order = settings.priorityNow().toMutableList()
            val i = order.indexOf(source)
            val j = if (up) i - 1 else i + 1
            if (i < 0 || j !in order.indices) return@launch
            order[i] = order[j].also { order[j] = order[i] }
            settings.setPriority(order)
        }
    }

    fun setMergeWindow(minutes: Int) {
        viewModelScope.launch { settings.setMergeWindow(minutes) }
    }

    fun setReminder(time: LocalTime?) {
        viewModelScope.launch {
            settings.setWeighReminder(time)
            reminders.scheduleWeighReminder(time)
            refresh()
        }
    }

    /** Re-reads platform state every few seconds, so returning from system settings shows up. */
    suspend fun pollWhileVisible() {
        while (true) {
            delay(POLL_MS)
            refresh()
        }
    }

    companion object {
        val DEFAULT_SCALE_NAME: String get() = tr("小米体脂秤 S400", "Xiaomi Body Composition Scale S400")
        private const val DISCOVERY_MS = 30_000L
        private const val POLL_MS = 4_000L
    }
}
