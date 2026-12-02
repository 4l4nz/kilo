package app.kilo.domain.scale

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

actual fun aesBlockCipher(key: ByteArray): (ByteArray) -> ByteArray {
    val cipher = Cipher.getInstance("AES/ECB/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
    return { block -> cipher.doFinal(block) }
}
