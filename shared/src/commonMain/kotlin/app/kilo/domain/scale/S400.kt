package app.kilo.domain.scale

import kotlin.math.abs

/** One decrypted advertisement from the Xiaomi Body Composition Scale S400. */
data class S400Packet(
    val weightKg: Double?,
    /** ~50 kHz band; sent together with the weight. */
    val impedanceLow: Double?,
    /** ~250 kHz band; sent in a packet of its own with zero weight. */
    val impedanceHigh: Double?,
    val heartRate: Int?,
)

/** A finished weigh-in, after the packets of one session were put together. */
data class S400Reading(
    val weightKg: Double,
    val impedanceLow: Double?,
    val impedanceHigh: Double?,
    val heartRate: Int?,
) {
    /**
     * Identifies a full reading (both impedance bands and heart rate). The scale has been seen
     * re-broadcasting its last result 20 minutes later; two real weigh-ins never match on all four.
     * Null for partial readings, where an identical repeat is plausible.
     */
    val signature: String?
        get() {
            if (impedanceLow == null || impedanceHigh == null || heartRate == null) return null
            return "${tenths(weightKg)}|${tenths(impedanceLow)}|${tenths(impedanceHigh)}|$heartRate"
        }

    private fun tenths(value: Double): Long = kotlin.math.round(value * 10).toLong()
}

/**
 * The S400 broadcasts MiBeacon v5 frames (service data 0xFE95) encrypted with AES-CCM.
 * Decryption needs the scale's MAC address and the 16-byte bind key from Xiaomi's cloud.
 * Protocol details follow the open mi-scale-exporter / openScale work.
 */
object S400Decoder {
    const val SERVICE_UUID = "0000fe95-0000-1000-8000-00805f9b34fb"
    private val AAD = byteArrayOf(0x11)
    private const val FC_ENCRYPTED = 0x0008
    private const val FC_MAC = 0x0010
    private const val FC_CAPABILITY = 0x0020
    private const val FC_OBJECT = 0x0040
    private const val TRAILER = 7 // 3-byte extended counter + 4-byte MIC


    fun isValidBindKey(key: String): Boolean = key.length == 32 && key.all { it.isHexDigit() }

    fun isValidMac(mac: String): Boolean = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$").matches(mac)

    /** Accepts "aa:bb:…", "AA-BB-…" or "aabbccddeeff"; returns "AA:BB:CC:DD:EE:FF" or null. */
    fun normalizeMac(input: String): String? {
        val hex = input.filter { it.isHexDigit() }
        if (hex.length != 12 || input.any { !it.isHexDigit() && it !in ":- " }) return null
        return hex.uppercase().chunked(2).joinToString(":")
    }

    /** MiBeacon product ID of the S400 (bytes 2–3 of the frame, little-endian). */
    private const val PRODUCT_ID = 0x3BD5

    /** True when a 0xFE95 payload comes from an S400, judged by its MiBeacon product ID. */
    fun isS400(serviceData: ByteArray?): Boolean {
        val data = serviceData?.let(::stripUuid) ?: return false
        if (data.size < 4) return false
        return ((data[2].toInt() and 0xFF) or ((data[3].toInt() and 0xFF) shl 8)) == PRODUCT_ID
    }

    private fun stripUuid(serviceData: ByteArray): ByteArray =
        if (serviceData.size >= 2 && serviceData[0] == 0x95.toByte() && serviceData[1] == 0xFE.toByte()) {
            serviceData.copyOfRange(2, serviceData.size)
        } else {
            serviceData
        }

    /** True for a frame that carries an encrypted reading; the scale's idle beacons have neither flag. */
    fun isReadingFrame(serviceData: ByteArray?): Boolean {
        val data = serviceData?.let(::stripUuid) ?: return false
        if (data.isEmpty()) return false
        val flags = FC_ENCRYPTED or FC_OBJECT
        return data[0].toInt() and flags == flags
    }

    /** [serviceData] is the 0xFE95 payload, with or without the leading 2-byte UUID. */
    fun decode(serviceData: ByteArray, mac: String, bindKey: String): S400Packet? {
        if (!isValidBindKey(bindKey) || !isValidMac(mac)) return null
        val data = stripUuid(serviceData)
        if (data.size < 5 + TRAILER + 1) return null
        val frameControl = (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8)
        if (frameControl and FC_ENCRYPTED == 0 || frameControl and FC_OBJECT == 0) return null
        var offset = 5
        if (frameControl and FC_MAC != 0) offset += 6
        if (frameControl and FC_CAPABILITY != 0) {
            if (offset >= data.size) return null
            val capability = data[offset].toInt()
            offset += 1
            if (capability and 0x20 != 0) offset += 2
        }
        val end = data.size - TRAILER
        if (end <= offset) return null

        val macBytes = hexToBytes(mac.replace(":", "")).reversedArray()
        val nonce = macBytes + data.copyOfRange(2, 5) + data.copyOfRange(end, end + 3)
        val plain = AesCcm.decrypt(
            key = hexToBytes(bindKey),
            nonce = nonce,
            ciphertext = data.copyOfRange(offset, end),
            tag = data.copyOfRange(end + 3, data.size),
            aad = AAD,
        ) ?: return null
        return parseObject(plain)
    }

    /** Object = id (2) · length (1) · value; the packed reading sits at value bytes 1..4. */
    private fun parseObject(plain: ByteArray): S400Packet? {
        if (plain.size < 8) return null
        val word = (plain[4].toLong() and 0xFF) or
            ((plain[5].toLong() and 0xFF) shl 8) or
            ((plain[6].toLong() and 0xFF) shl 16) or
            ((plain[7].toLong() and 0xFF) shl 24)
        val weightRaw = (word and 0x7FF).toInt()
        val heartRaw = ((word shr 11) and 0x7F).toInt()
        val impedanceRaw = (word shr 18).toInt()
        if (weightRaw == 0 && impedanceRaw == 0) return null
        val impedance = impedanceRaw.takeIf { it > 0 }?.let { it / 10.0 }
        return S400Packet(
            weightKg = weightRaw.takeIf { it > 0 }?.let { it / 10.0 },
            impedanceLow = if (weightRaw > 0) impedance else null,
            impedanceHigh = if (weightRaw == 0) impedance else null,
            heartRate = heartRaw.takeIf { it in 1..126 }?.plus(50),
        )
    }

    private fun Char.isHexDigit() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}

/**
 * Puts together the packets of one weigh-in: the weight packet (with the 50 kHz impedance) and the
 * 250 kHz packet. A session ends when both have arrived, or on [flush] after [timeoutMs] with what came.
 * The scale keeps re-broadcasting the result, so a repeat within [repeatMs] is ignored.
 */
class S400Session(
    private val timeoutMs: Long = 8_000,
    private val repeatMs: Long = 90_000,
) {
    private var weight: Double? = null
    private var low: Double? = null
    private var high: Double? = null
    private var heart: Int? = null
    private var startedAt = 0L
    private var lastWeight: Double? = null
    private var lastAt = 0L

    val pending: Boolean get() = weight != null || low != null || high != null

    fun offer(packet: S400Packet, nowMs: Long): S400Reading? {
        if (pending && nowMs - startedAt > STALE_MS) reset()
        if (!pending) startedAt = nowMs
        packet.weightKg?.let { weight = it }
        packet.impedanceLow?.let { low = it }
        packet.impedanceHigh?.let { high = it }
        packet.heartRate?.let { heart = it }
        return if (weight != null && low != null && high != null) finish(nowMs) else null
    }

    /** Ends a session that never got its second packet (socks on, or older firmware). */
    fun flush(nowMs: Long): S400Reading? {
        if (weight == null) {
            if (pending && nowMs - startedAt > STALE_MS) reset()
            return null
        }
        return if (nowMs - startedAt >= timeoutMs) finish(nowMs) else null
    }

    private fun finish(nowMs: Long): S400Reading? {
        val reading = S400Reading(weight!!, low, high, heart)
        reset()
        val repeat = lastWeight?.let { abs(it - reading.weightKg) < 0.05 && nowMs - lastAt < repeatMs } ?: false
        lastWeight = reading.weightKg
        lastAt = nowMs
        return if (repeat) null else reading
    }

    private fun reset() {
        weight = null
        low = null
        high = null
        heart = null
    }

    private companion object {
        const val STALE_MS = 30_000L
    }
}
