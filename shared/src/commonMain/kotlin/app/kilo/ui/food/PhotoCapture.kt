package app.kilo.ui.food

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import app.kilo.data.PhotoStore
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.koin.compose.koinInject

interface PhotoCapture {
    fun takePhoto()
    fun pickFromGallery()
}

/** [onResult] gets a compressed JPEG (long edge ≤ 1280 px), or null when the user backs out. */
@Composable
expect fun rememberPhotoCapture(onResult: (ByteArray?) -> Unit): PhotoCapture

@Composable
fun rememberImage(bytes: ByteArray?): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, bytes) {
        value = bytes?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }
    }
    return image
}

@Composable
fun rememberStoredPhoto(path: String?): ImageBitmap? {
    val store = koinInject<PhotoStore>()
    val image by produceState<ImageBitmap?>(null, path) {
        value = path?.let { store.load(it) }?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }
    }
    return image
}
