package app.kilo.domain.scale

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AesCcmTest {
    // RFC 3610 packet vector #1: 13-byte nonce, 8-byte header as AAD, 8-byte tag.
    private val key = hexToBytes("C0C1C2C3C4C5C6C7C8C9CACBCCCDCECF")
    private val nonce = hexToBytes("00000003020100A0A1A2A3A4A5")
    private val header = hexToBytes("0001020304050607")
    private val plain = hexToBytes("08090A0B0C0D0E0F101112131415161718191A1B1C1D1E")
    private val sealed = hexToBytes("588C979A61C663D2F066D0C2C0F989806D5F6B61DAC38417E8D12CFDF926E0")

    @Test
    fun matchesRfc3610Vector1() {
        assertContentEquals(sealed, AesCcm.encrypt(key, nonce, plain, tagSize = 8, aad = header))
        val opened = AesCcm.decrypt(key, nonce, sealed.copyOfRange(0, 23), sealed.copyOfRange(23, 31), header)
        assertContentEquals(plain, opened)
    }

    @Test
    fun rejectsTamperedData() {
        val tampered = sealed.copyOf().also { it[3] = (it[3].toInt() xor 1).toByte() }
        assertNull(AesCcm.decrypt(key, nonce, tampered.copyOfRange(0, 23), tampered.copyOfRange(23, 31), header))
        assertNull(AesCcm.decrypt(key, nonce, sealed.copyOfRange(0, 23), sealed.copyOfRange(23, 31), byteArrayOf(0)))
    }

    @Test
    fun roundTripsMiBeaconShape() {
        val k = ByteArray(16) { it.toByte() }
        val n = ByteArray(12) { (it * 7).toByte() }
        val p = hexToBytes("16060A5A2D5F01")
        val out = AesCcm.encrypt(k, n, p, tagSize = 4, aad = byteArrayOf(0x11))
        assertContentEquals(p, AesCcm.decrypt(k, n, out.copyOfRange(0, p.size), out.copyOfRange(p.size, out.size), byteArrayOf(0x11)))
    }
}

class S400DecoderTest {
    // Captured adverts published with the open mi-scale-exporter / openScale tests.
    private val mac = "84:46:93:64:A5:E6"
    private val key = "58305740b64e4b425e518aa1f4e51339"

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun decodes24ByteAdvert() {
        val p = assertNotNull(S400Decoder.decode(hexToBytes("4859d53b2d3314943c58b133638c7457a4000000c3e670dc"), mac, key))
        assertEquals(74.2, p.weightKg!!, 0.05)
    }

    @Test
    fun decodesAdvertWithUuidPrefix() {
        val p = assertNotNull(S400Decoder.decode(hexToBytes("95FE4859D53B3BDE6BC8D05B51C0CDFD9021C9000000925C5039"), mac, key))
        assertEquals(73.2, p.weightKg!!, 0.05)
        val q = assertNotNull(
            S400Decoder.decode(bytes(149, 254, 72, 89, 213, 59, 77, 111, 53, 156, 229, 111, 31, 126, 126, 10, 221, 220, 38, 0, 0, 0, 12, 19, 211, 196), mac, key),
        )
        assertEquals(73.3, q.weightKg!!, 0.05)
    }

    @Test
    fun weightOnlyPacketHasNoImpedance() {
        val p = assertNotNull(
            S400Decoder.decode(bytes(149, 254, 72, 89, 213, 59, 99, 187, 88, 121, 80, 225, 4, 44, 172, 28, 95, 24, 246, 0, 0, 0, 219, 233, 112, 52), mac, key),
        )
        assertTrue(p.weightKg!! > 0)
        assertNull(p.impedanceLow)
        assertNull(p.impedanceHigh)
    }

    @Test
    fun splitsImpedanceBandsByPacket() {
        val otherMac = "8C:D0:B2:F6:BE:EF"
        val otherKey = "0728974d657a4b60964c1b1677f35f7c"
        val a = assertNotNull(S400Decoder.decode(hexToBytes("4859d53b0abc078ff2348c844138e930220000009e538599"), otherMac, otherKey))
        assertEquals(69.9, a.weightKg!!, 0.05)
        assertEquals(543.2, a.impedanceLow!!, 0.05)
        assertNull(a.impedanceHigh)
        assertEquals(92, a.heartRate)
        val b = assertNotNull(S400Decoder.decode(hexToBytes("4859d53b0bd6ef0b25db72785e7e2f46d6000000d8642df6"), otherMac, otherKey))
        assertNull(b.weightKg)
        assertNull(b.impedanceLow)
        assertEquals(497.6, b.impedanceHigh!!, 0.05)
        assertNull(b.heartRate)
    }

    @Test
    fun wrongKeyOrMacOrShortDataFails() {
        val data = hexToBytes("4859d53b2d3314943c58b133638c7457a4000000c3e670dc")
        assertNull(S400Decoder.decode(data, mac, "00000000000000000000000000000000"))
        assertNull(S400Decoder.decode(data, "84:46:93:64:A5:E7", key))
        assertNull(S400Decoder.decode(data, mac, "58305740b64e4b42"))
        assertNull(S400Decoder.decode(hexToBytes("1059d53b06e6a564934684"), mac, key))
        assertNull(S400Decoder.decode(ByteArray(0), mac, key))
    }

    @Test
    fun recognisesS400ByProductId() {
        assertTrue(S400Decoder.isS400(hexToBytes("4859d53b2d3314943c58b133638c7457a4000000c3e670dc")))
        assertTrue(S400Decoder.isS400(hexToBytes("95FE4859D53B3BDE6BC8D05B51C0CDFD9021C9000000925C5039")))
        assertTrue(!S400Decoder.isS400(hexToBytes("30588E0300")))
        assertTrue(!S400Decoder.isS400(null))
    }

    @Test
    fun tellsReadingFramesFromIdleBeacons() {
        assertTrue(S400Decoder.isReadingFrame(hexToBytes("4859d53b2d3314943c58b133638c7457a4000000c3e670dc")))
        assertTrue(S400Decoder.isReadingFrame(hexToBytes("95FE4859D53B3BDE6BC8D05B51C0CDFD9021C9000000925C5039")))
        // the S400's idle beacon: MAC only, no object, not encrypted
        assertTrue(!S400Decoder.isReadingFrame(hexToBytes("1059d930ab1234567890ff")))
        assertTrue(!S400Decoder.isReadingFrame(null))
    }

    @Test
    fun normalizesMacAndValidatesKey() {
        assertEquals("84:46:93:64:A5:E6", S400Decoder.normalizeMac("84-46-93-64-a5-e6"))
        assertEquals("84:46:93:64:A5:E6", S400Decoder.normalizeMac("844693 64a5e6"))
        assertNull(S400Decoder.normalizeMac("84:46:93:64:A5"))
        assertNull(S400Decoder.normalizeMac("84:46:93:64:A5:GG"))
        assertTrue(S400Decoder.isValidBindKey(key))
        assertTrue(!S400Decoder.isValidBindKey(key.dropLast(1) + "g"))
    }
}

class S400SessionTest {
    private val weight = S400Packet(weightKg = 72.4, impedanceLow = 500.0, impedanceHigh = null, heartRate = 70)
    private val high = S400Packet(weightKg = null, impedanceLow = null, impedanceHigh = 460.0, heartRate = null)

    @Test
    fun finishesWhenBothBandsArrive() {
        val s = S400Session()
        assertNull(s.offer(weight, 0))
        val r = assertNotNull(s.offer(high, 1_000))
        assertEquals(S400Reading(72.4, 500.0, 460.0, 70), r)
        // the scale repeats its broadcast: not a second weigh-in
        assertNull(s.offer(weight, 3_000))
        assertNull(s.offer(high, 3_500))
    }

    @Test
    fun flushesWeightOnlyAfterTimeout() {
        val s = S400Session(timeoutMs = 8_000)
        val socks = S400Packet(72.4, null, null, null)
        assertNull(s.offer(socks, 0))
        assertNull(s.flush(4_000))
        assertEquals(S400Reading(72.4, null, null, null), s.flush(8_000))
        assertNull(s.flush(20_000))
    }

    @Test
    fun signatureOnlyForFullReadings() {
        val full = S400Reading(83.1, 495.9, 446.7, 106)
        assertEquals("831|4959|4467|106", full.signature)
        assertEquals(full.signature, full.copy(weightKg = 83.10000001).signature)
        assertTrue(full.signature != full.copy(impedanceHigh = 446.8).signature)
        assertNull(full.copy(impedanceHigh = null).signature)
        assertNull(S400Reading(83.1, null, null, null).signature)
    }

    @Test
    fun differentWeightIsANewWeighIn() {
        val s = S400Session()
        s.offer(weight, 0)
        assertNotNull(s.offer(high, 500))
        s.offer(weight.copy(weightKg = 58.1), 10_000)
        assertEquals(58.1, s.offer(high, 10_500)?.weightKg)
    }
}

/** Expected values from openScale v3.1.4's S400BodyCompositionTest, to catch a bad copy. */
class S400BodyCompositionTest {
    private fun check(expected: Float, actual: Float?, tolerance: Float = 0.1f) {
        assertNotNull(actual)
        assertEquals(expected, actual, tolerance)
    }

    @Test
    fun youngAthleticMale() {
        val r = S400BodyComposition.compute(S400Inputs(27, true, 172f, 76.5f, rHighRaw = 365f, rLowRaw = 402f))
        check(58.35f, r.tbwPct)
        check(20.29f, r.bfPct)
        check(36.52f, r.smmKg, 0.05f)
        check(2.99f, r.boneKg, 0.05f)
        check(13.24f, r.vfi)
        check(1687f, r.bmrKcal, 5f)
        assertEquals(Reliability.APPROXIMATE, r.reliability)
    }

    @Test
    fun middleAgedFemale() {
        val r = S400BodyComposition.compute(S400Inputs(55, false, 162f, 68f, rHighRaw = 600f, rLowRaw = 690f))
        check(39.75f, r.tbwPct)
        check(45.70f, r.bfPct)
        check(16.45f, r.smmKg, 0.05f)
        check(2.47f, r.boneKg, 0.05f)
        check(1168f, r.bmrKcal, 5f)
    }

    @Test
    fun olderMale() {
        val r = S400BodyComposition.compute(S400Inputs(70, true, 170f, 80f, rHighRaw = 520f, rLowRaw = 610f))
        check(43.24f, r.tbwPct)
        check(40.93f, r.bfPct)
        check(22.96f, r.smmKg, 0.05f)
        check(2.84f, r.boneKg, 0.05f)
        check(1391f, r.bmrKcal, 5f)
    }

    @Test
    fun realWeighingsMatchPinnedBodyFat() {
        // (male, age, height, weight, 50 kHz, 250 kHz) → body fat %, shared publicly by S400 owners.
        val cases = listOf(
            listOf(1, 62, 170.0, 76.9, 437.0, 387.0, 30.04),
            listOf(1, 56, 170.0, 67.9, 509.1, 457.8, 27.95),
            listOf(1, 28, 187.0, 132.5, 454.6, 414.9, 39.94),
            listOf(1, 48, 183.0, 79.1, 458.6, 408.5, 23.49),
            listOf(1, 26, 173.0, 91.1, 505.7, 457.5, 33.76),
            listOf(1, 50, 180.0, 83.3, 451.6, 407.9, 27.35),
            listOf(1, 38, 172.0, 71.9, 460.3, 414.7, 23.28),
            listOf(1, 30, 171.0, 56.0, 568.2, 485.8, 15.49),
            listOf(0, 27, 164.0, 63.1, 513.8, 454.9, 29.77),
            listOf(1, 27, 178.0, 88.0, 570.0, 510.6, 33.05),
            listOf(0, 26, 163.0, 63.6, 630.0, 571.5, 35.59),
        )
        for (c in cases) {
            val inputs = S400Inputs(
                age = (c[1] as Number).toInt(),
                sexMale = c[0] == 1,
                heightCm = (c[2] as Number).toFloat(),
                weightKg = (c[3] as Number).toFloat(),
                rHighRaw = (c[5] as Number).toFloat(),
                rLowRaw = (c[4] as Number).toFloat(),
            )
            check((c[6] as Number).toFloat(), S400BodyComposition.compute(inputs).bfPct)
        }
    }

    @Test
    fun directReadingMatchesWhatOpenScaleImportGives() {
        // openScale stores muscle as a percentage; Kilo's openScale import turns it back into kg.
        val inputs = S400Inputs(23, true, 174f, 83.1f, rHighRaw = 446.7f, rLowRaw = 495.9f)
        val r = S400BodyComposition.compute(inputs)
        val c = app.kilo.sources.ScaleReadingProcessor.composition(inputs)
        assertEquals(r.smmPct!! * 83.1 / 100, c.muscleKg!!, 0.02)
        assertEquals(r.bfPct!!.toDouble(), c.bodyFatPct!!, 0.01)
        assertEquals(r.tbwPct!!.toDouble(), c.waterPct!!, 0.01)
        assertTrue(app.kilo.sources.ScaleReadingProcessor.composition(inputs.copy(rHighRaw = 80f, rLowRaw = 90f)).isEmpty)
    }

    @Test
    fun outOfRangeGivesNoComposition() {
        val r = S400BodyComposition.compute(S400Inputs(35, true, 175f, 72f, rHighRaw = 80f, rLowRaw = 90f))
        assertEquals(Reliability.NOT_AVAILABLE, r.reliability)
        assertNull(r.bfPct)
    }
}
