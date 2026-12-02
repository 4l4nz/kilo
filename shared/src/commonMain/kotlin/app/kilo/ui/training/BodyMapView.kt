package app.kilo.ui.training

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.kilo.domain.training.MuscleHighlight
import app.kilo.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class BodyFile(val male: BodySex, val female: BodySex)

@Serializable
private data class BodySex(val front: BodyViewFile, val back: BodyViewFile)

@Serializable
private data class BodyViewFile(val viewBox: List<Float>, val parts: List<BodyPartFile>)

@Serializable
private data class BodyPartFile(val slug: String, val paths: List<String>)

/** One side of the body, its regions parsed into paths in viewBox units. */
private class BodySide(val x: Float, val y: Float, val w: Float, val h: Float, val regions: List<Pair<String, Path>>)

private class BodyDrawing(val front: BodySide, val back: BodySide)

/** Parsed once per process; the file is about 100 KB of SVG paths (MuscleMap, MIT). */
private object BodyMaps {
    private var cache: Pair<BodyDrawing, BodyDrawing>? = null

    suspend fun load(): Pair<BodyDrawing, BodyDrawing> = cache ?: withContext(Dispatchers.Default) {
        val file = Json { ignoreUnknownKeys = true }.decodeFromString<BodyFile>(Res.readBytes("files/body_map.json").decodeToString())
        fun side(v: BodyViewFile) = BodySide(
            v.viewBox[0], v.viewBox[1], v.viewBox[2], v.viewBox[3],
            v.parts.flatMap { p -> p.paths.map { d -> p.slug to PathParser().parsePathString(d).toPath() } },
        )
        (BodyDrawing(side(file.male.front), side(file.male.back)) to BodyDrawing(side(file.female.front), side(file.female.back)))
            .also { cache = it }
    }
}

/**
 * Front and back of the body with the exercise's muscles filled: [primary] for the target,
 * [secondary] for the helpers, [base] for the rest of the figure.
 */
@Composable
fun BodyMap(
    highlight: MuscleHighlight,
    female: Boolean,
    base: Color,
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    description: String = "",
) = BodyMap(
    female = female,
    base = base,
    modifier = modifier,
    description = description,
    fill = { slug ->
        when (slug) {
            in highlight.primary -> primary
            in highlight.secondary -> secondary
            else -> null
        }
    },
)

/** Front and back of the body, each region painted by [fill] (null leaves it [base]). */
@Composable
fun BodyMap(
    female: Boolean,
    base: Color,
    modifier: Modifier = Modifier,
    description: String = "",
    fill: (String) -> Color?,
) {
    val drawings by produceState<Pair<BodyDrawing, BodyDrawing>?>(null) { value = BodyMaps.load() }
    val body = drawings?.let { if (female) it.second else it.first }
    Row(modifier.fillMaxWidth().semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Reserve the figure's space before the paths load so the card does not jump.
        listOf(body?.front, body?.back).forEach { side ->
            Canvas(Modifier.weight(1f).aspectRatio(side?.let { it.w / it.h } ?: (727f / 1280f))) {
                if (side == null) return@Canvas
                val s = size.width / side.w
                scale(s, s, pivot = Offset.Zero) {
                    translate(-side.x, -side.y) {
                        side.regions.forEach { (slug, path) -> drawPath(path, fill(slug) ?: base) }
                    }
                }
            }
        }
    }
}
