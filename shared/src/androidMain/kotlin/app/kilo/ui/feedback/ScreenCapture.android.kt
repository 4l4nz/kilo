package app.kilo.ui.feedback

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

@Composable
actual fun rememberScreenCapture(): suspend () -> ByteArray? {
    val view = LocalView.current
    return remember(view) { { capture(view) } }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** PixelCopy reads the window as composited, so hardware bitmaps (thumbnails) come out too. */
private suspend fun capture(view: View): ByteArray? {
    val window = view.context.activity()?.window ?: return null
    val decor = window.decorView
    if (decor.width <= 0 || decor.height <= 0) return null
    val full = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
    val ok = suspendCancellableCoroutine { cont ->
        runCatching {
            PixelCopy.request(window, full, { result -> if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
        }.onFailure { if (cont.isActive) cont.resume(false) }
    }
    if (!ok) {
        full.recycle()
        return null
    }
    return withContext(Dispatchers.Default) {
        val width = 720
        val shot = if (full.width > width) Bitmap.createScaledBitmap(full, width, full.height * width / full.width, true) else full
        val bytes = ByteArrayOutputStream().use { out ->
            shot.compress(Bitmap.CompressFormat.JPEG, 80, out)
            out.toByteArray()
        }
        if (shot !== full) shot.recycle()
        full.recycle()
        bytes
    }
}
