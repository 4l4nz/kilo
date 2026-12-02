package app.kilo.sources

import app.kilo.i18n.tr
import app.kilo.data.ImportedMeasurement
import app.kilo.domain.DayActivity
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone

enum class HealthConnectAvailability { AVAILABLE, NEEDS_UPDATE, UNAVAILABLE }

/** Read-only access to Health Connect (PRD BD-02, TD-02). */
interface HealthConnectGateway {
    fun availability(): HealthConnectAvailability

    /** Everything Kilo asks for, including background and history access where the device offers them. */
    suspend fun requestedPermissions(): Set<String>
    suspend fun grantedPermissions(): Set<String>

    /** Labels of the data types granted, for the data sources page. */
    suspend fun grantedLabels(): List<String>
    suspend fun canReadInBackground(): Boolean

    suspend fun readMeasurements(from: Instant, to: Instant): List<ImportedMeasurement>
    suspend fun readActivity(days: List<LocalDate>, zone: TimeZone, weightKg: Double): List<DayActivity>

    fun openPermissionSettings()
    fun openInstall()
}

data class OpenScaleUser(val id: Long, val name: String)

enum class OpenScaleState { NOT_INSTALLED, NO_PERMISSION, READY }

/** openScale's provider could not be reached, e.g. the system refused to start its process. */
class OpenScaleUnreachableException : Exception(tr("openScale 未运行", "openScale isn't running"))

/** openScale's ContentProvider (PRD BD-03). */
interface OpenScaleGateway {
    fun state(): OpenScaleState

    /** Runtime permission of the installed openScale build, to request before reading. */
    fun permission(): String?
    suspend fun users(): List<OpenScaleUser>
    suspend fun measurements(userId: Long): List<ImportedMeasurement>

    /** Emits whenever openScale reports new or changed measurements for [userId]. */
    fun changes(userId: Long): Flow<Unit>

    /** Brings openScale to the front, which also starts its provider. */
    fun open()
}

data class ScaleAdvert(val mac: String, val name: String?, val rssi: Int, val serviceData: ByteArray?)

enum class BluetoothState { READY, OFF, NO_PERMISSION, UNSUPPORTED }

/** BLE advertisement scanning for the Xiaomi scale (PRD BD-09). */
interface ScaleScanner {
    fun permissions(): List<String>
    fun state(): BluetoothState

    /** Nearby devices that look like a Xiaomi scale, while collected. */
    fun discover(): Flow<ScaleAdvert>

    /** Adverts from [mac], while collected. */
    fun listen(mac: String): Flow<ScaleAdvert>

    /**
     * Stops the OS-held background scan that earlier builds registered. Kilo now listens only while
     * on screen: ColorOS freezes it about 2 s after screen-off and suspends its scans anyway.
     */
    fun cancelBackgroundScan()
}

/** Notifications and scheduled work (PRD BD-08). */
interface Reminders {
    /** POST_NOTIFICATIONS where the OS needs it at runtime. */
    fun notificationPermission(): String?
    fun canNotify(): Boolean
    fun scheduleWeighReminder(time: LocalTime?)

    /** Books a daily reminder of [kind] (a ReminderKind name) at [time], or cancels it. */
    fun scheduleReminder(kind: String, time: LocalTime?)
    fun schedulePeriodicSync()
}
