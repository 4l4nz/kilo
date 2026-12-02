package app.kilo.sources

import app.kilo.i18n.tr
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import app.kilo.data.ImportedMeasurement
import app.kilo.data.MeasurementSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * openScale exposes users and measurements through `content://<package>.provider` guarded by the
 * dangerous permission `<package>.READ_WRITE_DATA`. Newer builds (provider API 3) return a
 * self-describing `values_json` column; older ones return weight / fat / water / muscle columns.
 */
class AndroidOpenScale(context: Context) : OpenScaleGateway {
    private val app = context.applicationContext

    private fun installedPackage(): String? = PACKAGES.firstOrNull { pkg ->
        runCatching { app.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }

    override fun state(): OpenScaleState {
        val pkg = installedPackage() ?: return OpenScaleState.NOT_INSTALLED
        return if (app.checkSelfPermission(permissionFor(pkg)) == PackageManager.PERMISSION_GRANTED) {
            OpenScaleState.READY
        } else {
            OpenScaleState.NO_PERMISSION
        }
    }

    override fun permission(): String? = installedPackage()?.let(::permissionFor)

    override suspend fun users(): List<OpenScaleUser> = withContext(Dispatchers.IO) {
        val pkg = installedPackage() ?: return@withContext emptyList()
        query(Uri.parse("content://$pkg.provider/users")) { c ->
            val id = c.long("_ID") ?: return@query null
            OpenScaleUser(id, c.string("username").orEmpty().ifBlank { tr("用户 $id", "User $id") })
        }
    }

    override suspend fun measurements(userId: Long): List<ImportedMeasurement> = withContext(Dispatchers.IO) {
        val pkg = installedPackage() ?: return@withContext emptyList()
        query(Uri.parse("content://$pkg.provider/measurements/$userId")) { c ->
            val millis = c.long("datetime") ?: return@query null
            val values = c.string("values_json")?.let(OpenScaleValues::parse)
                ?: OpenScaleValues.fromColumns(c.double("weight"), c.double("fat"), c.double("water"), c.double("muscle"))
            val kg = values.weightKg ?: return@query null
            ImportedMeasurement(
                at = Instant.fromEpochMilliseconds(millis),
                weightKg = round2(kg),
                source = MeasurementSource.OPENSCALE,
                externalId = "${c.long("_ID") ?: 0}@$millis",
                composition = values.composition().let { v ->
                    // openScale stores floats: 81.6 arrives as 81.599998…
                    v.copy(
                        bodyFatPct = v.bodyFatPct?.let(::round2),
                        muscleKg = v.muscleKg?.let(::round2),
                        waterPct = v.waterPct?.let(::round2),
                        boneKg = v.boneKg?.let(::round2),
                        visceralFat = v.visceralFat?.let(::round2),
                    )
                },
            )
        }
    }

    override fun changes(userId: Long): Flow<Unit> = callbackFlow {
        val pkg = installedPackage()
        if (pkg == null) {
            close()
            return@callbackFlow
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        val registered = runCatching {
            app.contentResolver.registerContentObserver(Uri.parse("content://$pkg.provider/measurements/$userId"), true, observer)
        }.isSuccess
        awaitClose { if (registered) app.contentResolver.unregisterContentObserver(observer) }
    }

    override fun open() {
        val pkg = installedPackage() ?: return
        val intent = app.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        runCatching { app.startActivity(intent) }
    }

    /**
     * A null cursor means the provider is not reachable: on ColorOS the system refuses to start
     * openScale's process for another app unless openScale is already running.
     */
    private fun <T> query(uri: Uri, row: (Cursor) -> T?): List<T> {
        val cursor = app.contentResolver.query(uri, null, null, null, null) ?: throw OpenScaleUnreachableException()
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) row(c)?.let(::add)
            }
        }
    }

    private fun Cursor.index(name: String): Int? = getColumnIndex(name).takeIf { it >= 0 }
    private fun Cursor.long(name: String): Long? = index(name)?.takeIf { !isNull(it) }?.let(::getLong)
    private fun Cursor.double(name: String): Double? = index(name)?.takeIf { !isNull(it) }?.let(::getDouble)
    private fun Cursor.string(name: String): String? = index(name)?.takeIf { !isNull(it) }?.let(::getString)

    private companion object {
        val PACKAGES = listOf(
            "com.health.openscale",
            "com.health.openscale.pro",
            "com.health.openscale.oss",
            "com.health.openscale.beta",
            "com.health.openscale.light",
            "com.health.openscale.debug",
        )

        fun permissionFor(pkg: String) = "$pkg.READ_WRITE_DATA"

        fun round2(value: Double) = kotlin.math.round(value * 100) / 100
    }
}

/** One openScale measurement in canonical units. */
data class OpenScaleValues(
    val weightKg: Double?,
    val fatPct: Double? = null,
    val waterPct: Double? = null,
    val musclePct: Double? = null,
    val muscleKg: Double? = null,
    val boneKg: Double? = null,
    val visceralFat: Double? = null,
    val bmrKcal: Double? = null,
) {
    fun composition() = app.kilo.data.Composition(
        bodyFatPct = fatPct?.takeIf { it > 0 },
        muscleKg = (muscleKg ?: musclePct?.let { p -> weightKg?.let { it * p / 100 } })?.takeIf { it > 0 },
        waterPct = waterPct?.takeIf { it > 0 },
        boneKg = boneKg?.takeIf { it > 0 },
        visceralFat = visceralFat?.takeIf { it > 0 },
        bmrKcal = bmrKcal?.takeIf { it > 0 }?.let { kotlin.math.round(it).toInt() },
    )

    companion object {
        private const val LB = 0.45359237
        private val json = Json { ignoreUnknownKeys = true }

        fun fromColumns(weight: Double?, fat: Double?, water: Double?, muscle: Double?) =
            OpenScaleValues(weightKg = weight, fatPct = fat, waterPct = water, musclePct = muscle)

        /** `[{"identity":"builtin.weight","unit":"kg","value":72.4}, …]`; v2 builds used `"key":"WEIGHT"`. */
        fun parse(text: String): OpenScaleValues? {
            val array = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return null
            var v = OpenScaleValues(weightKg = null)
            for (element in array) {
                val obj = runCatching { element.jsonObject }.getOrNull() ?: continue
                val name = obj["identity"]?.jsonPrimitive?.contentOrNull?.substringAfter("builtin.")?.lowercase()
                    ?: obj["key"]?.jsonPrimitive?.contentOrNull?.lowercase()
                    ?: continue
                val raw = obj["value"]?.jsonPrimitive?.doubleOrNull ?: continue
                val unit = obj["unit"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                val kg = when (unit) {
                    "lb", "lbs" -> raw * LB
                    "st" -> raw * 6.35029318
                    else -> raw
                }
                val percent = unit == "%" || unit == "percent"
                v = when (name) {
                    "weight" -> v.copy(weightKg = kg)
                    "body_fat", "fat" -> if (percent || unit.isEmpty()) v.copy(fatPct = raw) else v
                    "water" -> if (percent || unit.isEmpty()) v.copy(waterPct = raw) else v
                    "muscle" -> if (percent || unit.isEmpty()) v.copy(musclePct = raw) else v.copy(muscleKg = kg)
                    "bone" -> v.copy(boneKg = kg)
                    "visceral_fat" -> v.copy(visceralFat = raw)
                    "bmr" -> v.copy(bmrKcal = raw)
                    else -> v
                }
            }
            return v
        }
    }
}
