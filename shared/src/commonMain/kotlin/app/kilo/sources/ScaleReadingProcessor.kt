package app.kilo.sources

import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.Composition
import app.kilo.data.ImportedMeasurement
import app.kilo.data.MeasurementImporter
import app.kilo.data.MeasurementSource
import app.kilo.data.ProfileRepository
import app.kilo.data.SourceSettings
import app.kilo.data.localNow
import app.kilo.domain.NumberText
import app.kilo.domain.Sex
import app.kilo.domain.scale.S400BodyComposition
import app.kilo.domain.scale.S400Decoder
import app.kilo.domain.scale.S400Inputs
import app.kilo.domain.scale.S400Reading
import app.kilo.domain.scale.S400Session
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Instant

/** Latest scale event, for the live line on the data sources page. */
sealed interface ScaleEvent {
    data class Recorded(val weightKg: Double, val at: Instant) : ScaleEvent
    data class Ignored(val weightKg: Double, val at: Instant) : ScaleEvent
}

/**
 * Turns S400 adverts into weigh-ins: decrypt, assemble the session, compute composition,
 * check the weight belongs to this user (PRD BD-09), then merge like any other source.
 */
class ScaleReadingProcessor(
    private val settings: SourceSettings,
    private val importer: MeasurementImporter,
    private val body: BodyRepository,
    private val profiles: ProfileRepository,
    private val clock: AppClock,
    private val scope: AppScope,
) {
    private val session = S400Session(timeoutMs = FLUSH_AFTER_MS)
    private val mutex = Mutex()
    private var flushJob: Job? = null

    private val _events = MutableStateFlow<ScaleEvent?>(null)
    val events: StateFlow<ScaleEvent?> = _events.asStateFlow()

    suspend fun onAdvert(advert: ScaleAdvert) {
        val data = advert.serviceData ?: return
        val scale = settings.scaleNow() ?: return
        if (!advert.mac.equals(scale.mac, ignoreCase = true)) return
        val key = settings.scaleKey() ?: return
        val packet = S400Decoder.decode(data, scale.mac, key)
        if (packet == null) {
            // The scale beacons every few seconds without a reading; only a reading that fails points at a wrong key.
            if (S400Decoder.isReadingFrame(data)) scaleLog("reading frame (${data.size}B) did not decrypt")
            return
        }
        scaleLog("advert #${data.getOrNull(4)?.toInt()?.and(0xFF)}: kg=${packet.weightKg} low=${packet.impedanceLow} high=${packet.impedanceHigh} hr=${packet.heartRate}")
        mutex.withLock {
            val reading = session.offer(packet, clock.now().toEpochMilliseconds())
            if (reading != null) {
                flushJob?.cancel()
                record(reading)
            } else if (session.pending) {
                scheduleFlush()
            }
        }
    }

    private fun scheduleFlush() {
        flushJob?.cancel()
        flushJob = scope.launch {
            delay(FLUSH_AFTER_MS + 200)
            mutex.withLock {
                session.flush(clock.now().toEpochMilliseconds())?.let { record(it) }
            }
        }
    }

    private suspend fun record(reading: S400Reading) {
        scaleLog("reading $reading")
        val signature = reading.signature
        if (signature != null && signature == settings.scaleLastReadingNow()) {
            scaleLog("same full reading as the last weigh-in: a re-broadcast, ignored")
            return
        }
        val now = clock.now()
        val latest = body.latest.first()?.takeIf { now - it.at < MATCH_HISTORY }
        if (latest != null && !belongsToUser(reading.weightKg, latest.weightKg)) {
            _events.value = ScaleEvent.Ignored(reading.weightKg, now)
            settings.setScaleIgnored("${NumberText.oneDecimal(reading.weightKg)}|$now")
            return
        }
        val profile = profiles.profile.first()
        val low = reading.impedanceLow
        val composition = if (profile == null || low == null) {
            Composition.EMPTY
        } else {
            composition(
                S400Inputs(
                    age = clock.localNow().year - profile.birthYear,
                    sexMale = profile.sex == Sex.MALE,
                    heightCm = profile.heightCm.toFloat(),
                    weightKg = reading.weightKg.toFloat(),
                    // openScale passes the low band twice when the 250 kHz packet is missing.
                    rHighRaw = (reading.impedanceHigh ?: low).toFloat(),
                    rLowRaw = low.toFloat(),
                ),
            )
        }
        importer.import(
            listOf(
                ImportedMeasurement(
                    at = now,
                    weightKg = reading.weightKg,
                    source = MeasurementSource.BLUETOOTH,
                    externalId = "s400:${now.toEpochMilliseconds()}",
                    composition = composition,
                ),
            ),
        )
        signature?.let { settings.setScaleLastReading(it) }
        _events.value = ScaleEvent.Recorded(reading.weightKg, now)
    }

    companion object {
        const val FLUSH_AFTER_MS = 8_000L

        /** Same outputs openScale stores for an S400 weigh-in: muscle is skeletal muscle, water is total body water. */
        fun composition(inputs: S400Inputs): Composition {
            val r = S400BodyComposition.compute(inputs)
            fun Float?.kept(): Double? = this?.takeIf { it > 0f }?.let { round(it * 100.0) / 100 }
            return Composition(
                bodyFatPct = r.bfPct.kept(),
                muscleKg = r.smmKg.kept(),
                waterPct = r.tbwPct.kept(),
                boneKg = r.boneKg.kept(),
                visceralFat = r.vfi.kept(),
                bmrKcal = r.bmrKcal?.takeIf { it > 0f }?.roundToInt(),
            )
        }
        private val MATCH_HISTORY = 60.days

        /** Someone else on the scale: more than 5 kg (or 8 %) away from this user's latest weight. */
        fun belongsToUser(weightKg: Double, latestKg: Double): Boolean =
            abs(weightKg - latestKg) <= max(5.0, latestKg * 0.08)
    }
}
