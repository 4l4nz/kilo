package app.kilo.ui.food

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kilo.resources.Res
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi

/** Decodes [bytes] at roughly [maxPx] on the long edge (never smaller), to keep list thumbnails light. */
expect fun decodeSampled(bytes: ByteArray, maxPx: Int): ImageBitmap?

/** Decoded library pictures, most recently used last; each is 320 px square and a few KB. */
private object FoodImageCache {
    private val bitmaps = LinkedHashMap<String, ImageBitmap>()

    fun get(name: String): ImageBitmap? = bitmaps.remove(name)?.also { bitmaps[name] = it }

    fun put(name: String, bitmap: ImageBitmap) {
        bitmaps[name] = bitmap
        if (bitmaps.size > 120) bitmaps.remove(bitmaps.keys.first())
    }
}

private fun cacheKey(name: String, maxPx: Int) = "$name@" + if (maxPx <= 160) 160 else 320

@OptIn(ExperimentalResourceApi::class)
private suspend fun loadFoodImage(name: String, maxPx: Int): ImageBitmap? {
    // A thumbnail decodes at half size (160 px) and a larger picture at full size; each is cached apart.
    val key = cacheKey(name, maxPx)
    FoodImageCache.get(key)?.let { return it }
    val bytes = runCatching { Res.readBytes("files/food_images/$name") }.getOrNull() ?: return null
    return withContext(Dispatchers.Default) { runCatching { decodeSampled(bytes, if (maxPx <= 160) 160 else 320) }.getOrNull() }
        ?.also { FoodImageCache.put(key, it) }
}

/** The library picture of a food, or a bowl tile for foods without one (the user's own). */
@Composable
fun FoodThumb(image: String?, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    // A cached picture shows on the first frame, without the placeholder flashing while scrolling.
    val bitmap by produceState(image?.let { FoodImageCache.get(cacheKey(it, px)) }, image, px) {
        if (image != null) value = loadFoodImage(image, px)
    }
    val shape = RoundedCornerShape(size * 0.28f)
    val b = bitmap
    if (b != null) {
        Image(b, null, modifier.size(size).clip(shape), contentScale = ContentScale.Crop)
    } else {
        val c = KiloTheme.colors
        Box(modifier.size(size).clip(shape).background(c.surfaceMuted), contentAlignment = Alignment.Center) {
            if (image == null) Icon(KiloIcons.Bowl, null, Modifier.size(size * 0.45f), tint = c.inkMuted)
        }
    }
}
