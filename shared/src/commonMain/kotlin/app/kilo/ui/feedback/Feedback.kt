package app.kilo.ui.feedback

import app.kilo.i18n.tr
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.data.FeedbackEntry
import app.kilo.data.FeedbackLog
import app.kilo.domain.DateText
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.DialogFrame
import app.kilo.ui.components.EmptyState
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.KiloSwitch
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.components.UndoBar
import app.kilo.ui.settings.rememberFileSaver
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.koin.compose.koinInject
import kotlin.math.roundToInt

/*
 * Beta only. A small button on every screen notes what looked wrong, with the screen's name and a
 * screenshot; 我的 → 问题反馈 lists the notes and exports them. Release builds leave it out.
 */

/** True in builds that carry the feedback button (debug and beta). */
val LocalFeedbackEnabled = staticCompositionLocalOf { false }

/** The screen the user is looking at, kept up to date by the navigation host. */
object CurrentScreen {
    var name by mutableStateOf("")
}

private class Draft(val screen: String, val shot: ByteArray?)

/** The floating button, drawn over the whole app. Drag it up or down when it is in the way. */
@Composable
fun FeedbackOverlay(log: FeedbackLog = koinInject()) {
    val c = KiloTheme.colors
    val capture = rememberScreenCapture()
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf<Draft?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(0) }
    // Where the button sits, as a share of the screen height.
    var y by rememberSaveable { mutableStateOf(0.62f) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, (y * height).roundToInt()) }
                .padding(end = 4.dp)
                .size(40.dp)
                .graphicsLayer { alpha = if (capturing) 0f else 1f }
                .clip(CircleShape)
                .background(c.hero.copy(alpha = 0.78f))
                // Still visible over the dark hero cards.
                .border(1.dp, c.lime.copy(alpha = 0.45f), CircleShape)
                .pointerInput(height) {
                    detectVerticalDragGestures { change, dy ->
                        change.consume()
                        y = (y + dy / height).coerceIn(0.08f, 0.86f)
                    }
                }
                .clickable(role = Role.Button, onClickLabel = tr("记录问题", "Report a problem")) {
                    if (capturing || draft != null) return@clickable
                    scope.launch {
                        // Hide the button for a frame so it is not in the screenshot.
                        capturing = true
                        withFrameNanos { }
                        withFrameNanos { }
                        val shot = runCatching { capture() }.getOrNull()
                        capturing = false
                        draft = Draft(CurrentScreen.name, shot)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(KiloIcons.MessageWarning, tr("记录问题", "Report a problem"), Modifier.size(19.dp), tint = c.lime)
        }

        AnimatedVisibility(
            visible = saved > 0,
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 120.dp),
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
        ) {
            UndoBar(tr("已记录", "Saved"), onUndo = null)
        }
    }

    LaunchedEffect(saved) {
        if (saved > 0) {
            delay(1600)
            saved = 0
        }
    }

    draft?.let { d ->
        FeedbackDialog(d, onDismiss = { draft = null }) { text, withShot ->
            draft = null
            scope.launch {
                log.add(d.screen, text, if (withShot) d.shot else null)
                saved++
            }
        }
    }
}

@Composable
private fun FeedbackDialog(draft: Draft, onDismiss: () -> Unit, onSave: (text: String, withShot: Boolean) -> Unit) {
    val c = KiloTheme.colors
    var text by remember { mutableStateOf("") }
    var withShot by remember { mutableStateOf(draft.shot != null) }
    val thumb by produceState<ImageBitmap?>(null, draft) {
        value = draft.shot?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }
    }
    DialogFrame(onDismiss, spacing = 14.dp) {
        Text(tr("记录问题", "Report a problem"), style = KiloType.title)
        TextFieldCard(tr("哪里不对", "What's wrong"), text, { text = it }, placeholder = tr("比如：热量数字没对齐", "e.g. the calorie numbers don't line up"), container = c.surfaceMuted, singleLine = false, autoFocus = true)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            thumb?.let { Shot(it, Modifier.width(44.dp).height(80.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (draft.shot != null) tr("附带截图", "Screenshot attached") else tr("截图失败", "Screenshot failed"), fontSize = 15.sp)
                Text(draft.screen.ifEmpty { "Kilo" }, style = KiloType.caption, color = c.inkMuted)
            }
            if (draft.shot != null) KiloSwitch(withShot) { withShot = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("取消", "Cancel"), onDismiss, Modifier.weight(1f).height(52.dp))
            PrimaryButton(
                tr("保存", "Save"),
                { onSave(text, withShot) },
                Modifier.weight(1f).height(52.dp),
                enabled = text.isNotBlank() || withShot,
            )
        }
    }
}

@Composable
private fun Shot(image: ImageBitmap, modifier: Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Image(
        image,
        null,
        modifier.clip(shape).border(1.dp, KiloTheme.colors.line, shape),
        contentScale = ContentScale.Crop,
        alignment = Alignment.TopCenter,
    )
}

/** 我的 → 问题反馈: everything noted so far, newest first, with export. */
@Composable
fun FeedbackScreen(onBack: () -> Unit, log: FeedbackLog = koinInject()) {
    val c = KiloTheme.colors
    val entries by log.entries.collectAsState(null)
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<FeedbackEntry?>(null) }
    var deleting by remember { mutableStateOf<FeedbackEntry?>(null) }
    val save = rememberFileSaver("application/zip") { ok -> notice = if (ok) tr("已导出", "Exported") else null }
    val list = entries

    Box(Modifier.fillMaxSize()) {
        DetailScreen(
            title = tr("问题反馈", "Feedback"),
            onBack = onBack,
            bottomBar = if (list.isNullOrEmpty()) null else {
                {
                    PrimaryButton(
                        tr("导出全部 ${list.size} 条", "Export all ${list.size}"),
                        { scope.launch { save("kilo-feedback.zip", log.export()) } },
                        Modifier.fillMaxWidth(),
                        leading = KiloIcons.FileDown,
                    )
                }
            },
        ) {
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState(KiloIcons.MessageWarning, tr("还没有记录", "Nothing yet"))
                else -> list.forEach { e ->
                    FeedbackRow(e, log, onOpenShot = { viewing = e }) { deleting = e }
                }
            }
        }
        AnimatedVisibility(
            visible = notice != null,
            // Above the pinned export button and the system navigation bar.
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, bottom = 92.dp),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            UndoBar(notice.orEmpty(), onUndo = null)
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(1800)
            notice = null
        }
    }
    viewing?.let { e -> ShotDialog(e, log) { viewing = null } }
    deleting?.let { e ->
        app.kilo.ui.sources.ConfirmDialog(tr("删除这条记录？", "Delete this report?"), tr("删除", "Delete"), danger = true, onDismiss = { deleting = null }) {
            deleting = null
            scope.launch { log.delete(e.id) }
        }
    }
}

@Composable
private fun FeedbackRow(e: FeedbackEntry, log: FeedbackLog, onOpenShot: () -> Unit, onDelete: () -> Unit) {
    val c = KiloTheme.colors
    val thumb by produceState<ImageBitmap?>(null, e.id) {
        value = if (e.shot) log.screenshot(e.id)?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() } else null
    }
    KiloCard(spacing = 8.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${stamp(e.at)} · ${e.screen}", Modifier.weight(1f), style = KiloType.caption, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            CircleIconButton(KiloIcons.Trash, tr("删除", "Delete"), onDelete, size = 32.dp, iconSize = 16.dp, container = c.surfaceMuted, tint = c.inkMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(e.text.ifEmpty { tr("（只有截图）", "(screenshot only)") }, Modifier.weight(1f), style = KiloType.body, color = if (e.text.isEmpty()) c.inkMuted else c.ink)
            thumb?.let { Shot(it, Modifier.width(48.dp).height(88.dp).clickable(role = Role.Image, onClick = onOpenShot)) }
        }
    }
}

@Composable
private fun ShotDialog(e: FeedbackEntry, log: FeedbackLog, onDismiss: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, e.id) {
        value = log.screenshot(e.id)?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }
    }
    DialogFrame(onDismiss, spacing = 12.dp, scrollable = false) {
        Text("${stamp(e.at)} · ${e.screen}", style = KiloType.label, color = KiloTheme.colors.inkMuted)
        image?.let {
            Image(
                it,
                null,
                Modifier.fillMaxWidth().weight(1f, fill = false).clip(RoundedCornerShape(12.dp)).clickable(onClick = onDismiss),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

private fun stamp(at: Long): String {
    val t = Instant.fromEpochMilliseconds(at).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${DateText.monthDay(t.date)} ${DateText.clock(t.time)}"
}
