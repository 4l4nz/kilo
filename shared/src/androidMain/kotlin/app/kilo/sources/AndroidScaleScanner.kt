package app.kilo.sources

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import app.kilo.domain.scale.S400Decoder
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

private val MIBEACON_UUID: ParcelUuid = ParcelUuid.fromString(S400Decoder.SERVICE_UUID)
private val NAME_HINTS = listOf("S400", "XMTZC", "MI SCALE", "MIBFS", "MI_SCALE", "XIAOMI SCALE")

internal fun ScanResult.toAdvert(): ScaleAdvert {
    val record = scanRecord
    return ScaleAdvert(
        mac = device.address.uppercase(),
        name = record?.deviceName,
        rssi = rssi,
        serviceData = record?.getServiceData(MIBEACON_UUID),
    )
}

@SuppressLint("MissingPermission") // every scan entry point checks state() first
class AndroidScaleScanner(context: Context) : ScaleScanner {
    private val app = context.applicationContext
    private val adapter get() = app.getSystemService(BluetoothManager::class.java)?.adapter

    override fun permissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    override fun state(): BluetoothState {
        val adapter = adapter ?: return BluetoothState.UNSUPPORTED
        if (!app.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) return BluetoothState.UNSUPPORTED
        if (permissions().any { app.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) return BluetoothState.NO_PERMISSION
        return if (adapter.isEnabled) BluetoothState.READY else BluetoothState.OFF
    }

    override fun discover(): Flow<ScaleAdvert> = scan(filters = null, mode = ScanSettings.SCAN_MODE_LOW_LATENCY) { advert ->
        advert.serviceData != null || NAME_HINTS.any { advert.name?.uppercase()?.contains(it) == true }
    }

    // Filter by address only: a service-data mask on top of it dropped the reading frames too on a MediaTek controller.
    override fun listen(mac: String): Flow<ScaleAdvert> =
        scan(filters = listOf(ScanFilter.Builder().setDeviceAddress(mac.uppercase()).build()), mode = ScanSettings.SCAN_MODE_BALANCED) { it.serviceData != null }

    private fun scan(filters: List<ScanFilter>?, mode: Int, accept: (ScaleAdvert) -> Boolean): Flow<ScaleAdvert> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner
        if (state() != BluetoothState.READY || scanner == null) {
            close()
            return@callbackFlow
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val advert = result.toAdvert()
                if (accept(advert)) trySend(advert)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }

            override fun onScanFailed(errorCode: Int) {
                close()
            }
        }
        val settings = ScanSettings.Builder().setScanMode(mode).build()
        runCatching { scanner.startScan(filters, settings, callback) }.onFailure { close(it) }
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }

    override fun cancelBackgroundScan() {
        // Same component, action and request code as the PendingIntent earlier builds registered.
        val intent = Intent(LEGACY_ACTION).setComponent(ComponentName(app.packageName, LEGACY_RECEIVER))
        val pending = PendingIntent.getBroadcast(app, REQUEST_CODE, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_MUTABLE) ?: return
        val scanner = adapter?.bluetoothLeScanner
        if (scanner != null && state() != BluetoothState.NO_PERMISSION) runCatching { scanner.stopScan(pending) }
        pending.cancel()
        scaleLog("cancelled the legacy background scan")
    }

    private companion object {
        const val REQUEST_CODE = 4001
        const val LEGACY_ACTION = "app.kilo.SCALE_ADVERT"
        const val LEGACY_RECEIVER = "app.kilo.sources.ScaleScanReceiver"
    }
}
