package app.kilo.domain.scale

/** AES-128/192/256 single-block encryption (ECB, no padding); provided by the platform. */
expect fun aesBlockCipher(key: ByteArray): (ByteArray) -> ByteArray

/**
 * AES-CCM (RFC 3610) on top of a raw block cipher, because Android's providers do not offer CCM.
 * Used for Xiaomi MiBeacon advertisements: 12-byte nonce, 4-byte tag.
 */
object AesCcm {
    private const val BLOCK = 16

    /** Returns the plaintext, or null when the tag does not match. */
    fun decrypt(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, tag: ByteArray, aad: ByteArray): ByteArray? {
        val l = checkParams(nonce, tag.size)
        val cipher = aesBlockCipher(key)
        val plain = ctr(cipher, nonce, l, ciphertext)
        val expected = authTag(cipher, nonce, l, tag.size, aad, plain)
        return if (constantTimeEquals(expected, tag)) plain else null
    }

    /** Ciphertext followed by the tag; used to build test vectors. */
    fun encrypt(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, tagSize: Int, aad: ByteArray): ByteArray {
        val l = checkParams(nonce, tagSize)
        val cipher = aesBlockCipher(key)
        return ctr(cipher, nonce, l, plaintext) + authTag(cipher, nonce, l, tagSize, aad, plaintext)
    }

    private fun checkParams(nonce: ByteArray, tagSize: Int): Int {
        val l = 15 - nonce.size
        require(l in 2..8) { "nonce must be 7..13 bytes" }
        require(tagSize in 4..16 && tagSize % 2 == 0) { "tag must be 4..16 even bytes" }
        return l
    }

    private fun counterBlock(nonce: ByteArray, l: Int, index: Long): ByteArray {
        val a = ByteArray(BLOCK)
        a[0] = (l - 1).toByte()
        nonce.copyInto(a, 1)
        writeBigEndian(a, index, l)
        return a
    }

    private fun ctr(cipher: (ByteArray) -> ByteArray, nonce: ByteArray, l: Int, input: ByteArray): ByteArray {
        val out = ByteArray(input.size)
        var block = 0
        while (block * BLOCK < input.size) {
            val keystream = cipher(counterBlock(nonce, l, block + 1L))
            for (j in 0 until BLOCK) {
                val i = block * BLOCK + j
                if (i >= input.size) break
                out[i] = (input[i].toInt() xor keystream[j].toInt()).toByte()
            }
            block++
        }
        return out
    }

    private fun authTag(cipher: (ByteArray) -> ByteArray, nonce: ByteArray, l: Int, m: Int, aad: ByteArray, plain: ByteArray): ByteArray {
        val b0 = ByteArray(BLOCK)
        val flags = (if (aad.isNotEmpty()) 0x40 else 0) or (((m - 2) / 2) shl 3) or (l - 1)
        b0[0] = flags.toByte()
        nonce.copyInto(b0, 1)
        writeBigEndian(b0, plain.size.toLong(), l)
        var x = cipher(b0)
        if (aad.isNotEmpty()) {
            require(aad.size < 0xFF00) { "long AAD is not supported" }
            val header = byteArrayOf((aad.size shr 8).toByte(), aad.size.toByte()) + aad
            x = absorb(cipher, x, header)
        }
        x = absorb(cipher, x, plain)
        val s0 = cipher(counterBlock(nonce, l, 0))
        return ByteArray(m) { (x[it].toInt() xor s0[it].toInt()).toByte() }
    }

    /** CBC-MAC over [data], zero-padded to whole blocks. */
    private fun absorb(cipher: (ByteArray) -> ByteArray, start: ByteArray, data: ByteArray): ByteArray {
        var x = start
        var offset = 0
        while (offset < data.size) {
            val block = ByteArray(BLOCK) { j ->
                val v = if (offset + j < data.size) data[offset + j].toInt() else 0
                (x[j].toInt() xor v).toByte()
            }
            x = cipher(block)
            offset += BLOCK
        }
        return x
    }

    private fun writeBigEndian(target: ByteArray, value: Long, length: Int) {
        var v = value
        for (k in BLOCK - 1 downTo BLOCK - length) {
            target[k] = (v and 0xFF).toByte()
            v = v ushr 8
        }
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

internal fun hexToBytes(hex: String): ByteArray {
    val clean = hex.filter { it.isLetterOrDigit() }
    require(clean.length % 2 == 0)
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
