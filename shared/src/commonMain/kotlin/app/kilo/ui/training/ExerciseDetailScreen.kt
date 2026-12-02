package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.training.MuscleRegions
import app.kilo.resources.Res
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.HeroCard
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.NumText
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.sources.ConfirmDialog
import app.kilo.ui.sources.DialogSurface
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.components.enterUp
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.koin.compose.viewmodel.koinViewModel

@Serializable
private data class PhotoFile(val photos: Map<String, String> = emptyMap())

/** Which exercises have start/end photos (free-exercise-db, public domain; third_party/free-exercise-db). */
object ExercisePhotos {
    private var map: Map<String, String>? = null

    suspend fun of(id: String, aliases: Map<String, String>): List<String> {
        val photos = map ?: runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString<PhotoFile>(Res.readBytes("files/photo_map.json").decodeToString()).photos
        }.getOrDefault(emptyMap()).also { map = it }
        val name = photos[id] ?: aliases[id]?.let { photos[it] } ?: return emptyList()
        return listOf("files/photos/${name}_0.jpg", "files/photos/${name}_1.jpg")
    }
}

/** 动作详情: photos, the muscles on a body map, your numbers with it and how to do it. */
@Composable
fun ExerciseDetailScreen(id: String, onBack: () -> Unit, vm: ExerciseLibraryViewModel = koinViewModel()) {
    LaunchedEffect(id) { vm.openById(id) }
    val detail by vm.detail.collectAsState()
    val labels by vm.labels.collectAsState()
    val settings by vm.settings.collectAsState()
    val c = KiloTheme.colors
    val d = detail?.takeIf { it.exercise.id == id }
    var editingNote by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    DetailScreen(title = d?.exercise?.name ?: "", onBack = onBack) {
        if (d == null) return@DetailScreen
        val e = d.exercise
        // The English name under the Chinese title; in English the title already is it.
        if (e.nameEn.isNotBlank() && !app.kilo.i18n.Lang.isEnglish) Text(e.nameEn, Modifier.padding(start = 4.dp), style = KiloType.label, color = c.inkMuted)

        if (d.photos.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().enterUp(0), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                d.photos.forEach { path -> ResourcePhoto(path, Modifier.weight(1f)) }
            }
        }

        val highlight = remember(e) { MuscleRegions.of(e) }
        if (!highlight.isEmpty) {
            HeroCard(Modifier.enterUp(1), spacing = 14.dp) {
                BodyMap(
                    highlight,
                    female = d.female,
                    base = c.heroTrack,
                    primary = c.lime,
                    secondary = c.lime.copy(alpha = 0.38f),
                    modifier = Modifier.padding(horizontal = 12.dp),
                    description = tr("目标肌群 ${labels[e.target] ?: e.target}", "Target muscle ${labels[e.target] ?: e.target}"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Legend(c.lime, tr("主练 · ", "Primary · ") + (labels[e.target] ?: e.target).ifBlank { labels[e.bodyPart] ?: e.bodyPart })
                    if (highlight.secondary.isNotEmpty()) Legend(c.lime.copy(alpha = 0.38f), tr("辅助", "Secondary"))
                }
                if (e.secondary.isNotEmpty()) {
                    Text(e.secondary.joinToString(" · ") { labels[it] ?: it }, style = KiloType.caption, color = c.onHeroMuted)
                }
            }
        }

        Row(Modifier.enterUp(2).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOfNotNull(labels[e.equipment] ?: e.equipment.takeIf { it.isNotBlank() }, e.recordType.label, e.category.takeIf { it.isNotBlank() }?.let { labels[it] ?: it })
                .forEach { Tag(it, container = c.surface) }
        }

        if (d.sessions > 0) {
            KiloCard(Modifier.enterUp(3), spacing = 12.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    d.e1rm?.let { Stat(tr("估算 1RM", "Estimated 1RM"), kg(it), "kg", Modifier.weight(1f)) }
                    d.maxWeight?.let { Stat(tr("最大重量", "Heaviest"), kg(it), "kg", Modifier.weight(1f)) }
                    if (d.e1rm == null && d.maxWeight == null) d.maxReps?.let { Stat(tr("最多", "Most"), "$it", tr("次", "reps"), Modifier.weight(1f)) }
                    Stat(tr("训练", "Sessions"), "${d.sessions}", tr("次", ""), Modifier.weight(1f))
                }
                d.recent.forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(line.dateLabel, Modifier.width(60.dp), style = KiloType.caption, color = c.inkMuted)
                        Text(line.sets, style = KiloType.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        SettingGroup(Modifier.enterUp(4)) {
            val favourite = settings.isFavourite(e.id)
            SettingRow(if (favourite) tr("已收藏", "Favourited") else tr("收藏", "Favourite"), null, showDivider = false, chevron = false, icon = KiloIcons.Target, onClick = { vm.toggleFavourite(e.id) })
            SettingRow(tr("动作备注", "Exercise note"), settings.exerciseNotes[e.id].orEmpty().ifBlank { tr("无", "None") }, icon = KiloIcons.Pencil, onClick = { editingNote = true })
        }

        if (d.steps.isNotEmpty()) {
            GroupLabel(tr("动作要领", "How to do it"))
            KiloCard(spacing = 12.dp) {
                d.steps.forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(c.surfaceMuted), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(step, Modifier.weight(1f), style = KiloType.body.copy(fontSize = 14.sp))
                    }
                }
            }
        }

        if (e.custom) {
            SettingGroup {
                SettingRow(tr("编辑动作", "Edit exercise"), null, showDivider = false, icon = KiloIcons.Pencil, onClick = { editing = true })
                SettingRow(tr("删除动作", "Delete exercise"), null, titleColor = c.danger, chevron = false, icon = KiloIcons.Trash, onClick = { confirmDelete = true })
            }
        }
    }

    val d2 = d ?: return
    if (editingNote) {
        var text by remember { mutableStateOf(settings.exerciseNotes[d2.exercise.id].orEmpty()) }
        DialogSurface(tr("动作备注", "Exercise note"), { editingNote = false }) {
            TextFieldCard(tr("备注", "Note"), text, { text = it }, container = c.background, singleLine = false)
            PrimaryButton(tr("保存", "Save"), { vm.setExerciseNote(d2.exercise.id, text); editingNote = false }, Modifier.fillMaxWidth())
        }
    }
    if (editing) {
        CustomExerciseDialog(d2.exercise, onDismiss = { editing = false }) { name, m, eq, t ->
            editing = false
            vm.updateCustom(d2.exercise.id, name, m, eq, t)
        }
    }
    if (confirmDelete) {
        ConfirmDialog(tr("删除 ${d2.exercise.name}?", "Delete ${d2.exercise.name}?"), tr("删除", "Delete"), danger = true, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.deleteCustom(d2.exercise.id)
            onBack()
        }
    }
}

@Composable
private fun ResourcePhoto(path: String, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    val bitmap by produceState<ImageBitmap?>(null, path) {
        value = runCatching { Res.readBytes(path).decodeToImageBitmap() }.getOrNull()
    }
    Box(modifier.aspectRatio(3f / 2f).clip(RoundedCornerShape(18.dp)).background(c.surfaceMuted)) {
        bitmap?.let { Image(it, null, Modifier.fillMaxWidth().aspectRatio(3f / 2f), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun Legend(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(label, fontSize = 12.sp, color = KiloTheme.colors.onHero)
    }
}

@Composable
private fun Stat(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = KiloType.caption, color = KiloTheme.colors.inkMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            NumText(value, 20.sp, Modifier.alignByBaseline())
            Text(unit, Modifier.alignByBaseline(), fontSize = 12.sp, color = KiloTheme.colors.inkMuted)
        }
    }
}

/** Decoded start photos for list thumbnails, most recently used kept. */
private object ThumbCache {
    private val bitmaps = LinkedHashMap<String, ImageBitmap>()
    private var aliases: Map<String, String>? = null

    suspend fun aliases(repo: app.kilo.data.ExerciseRepository): Map<String, String> = aliases ?: repo.aliases().also { aliases = it }

    fun get(path: String): ImageBitmap? = bitmaps.remove(path)?.also { bitmaps[path] = it }

    fun put(path: String, bitmap: ImageBitmap) {
        bitmaps[path] = bitmap
        if (bitmaps.size > 96) bitmaps.remove(bitmaps.keys.first())
    }
}

/** A small picture of the exercise: its start photo when there is one, else its muscle tile. */
@Composable
fun ExerciseThumb(exerciseId: String, bodyPart: String?, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val repo = org.koin.compose.koinInject<app.kilo.data.ExerciseRepository>()
    val bitmap by produceState<ImageBitmap?>(null, exerciseId) {
        val path = ExercisePhotos.of(exerciseId, ThumbCache.aliases(repo)).firstOrNull() ?: return@produceState
        value = ThumbCache.get(path) ?: runCatching { Res.readBytes(path).decodeToImageBitmap() }.getOrNull()?.also { ThumbCache.put(path, it) }
    }
    val b = bitmap
    if (b != null) {
        Image(b, null, modifier.size(size).clip(RoundedCornerShape(size * 0.3f)), contentScale = ContentScale.Crop)
    } else {
        MuscleTile(bodyPart, modifier, size)
    }
}
