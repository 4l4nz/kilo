package app.kilo.ui.components

import app.kilo.i18n.tr
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType

/** How far the page has scrolled under the top bar, as 0..1 over [distance]. */
private fun ScrollState.past(start: Float, distance: Float): Float = ((value - start) / distance).coerceIn(0f, 1f)

/**
 * The frosted strip behind the status bar (and a top bar when [height] > 0). It is clear while
 * the page rests at the top and frosts over as content slides under it.
 */
@Composable
private fun FrostedBar(haze: HazeState, visible: Float, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val c = KiloTheme.colors
    Box(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = visible }
                .hazeEffect(
                    haze,
                    HazeStyle(
                        backgroundColor = c.background,
                        tints = listOf(HazeTint(c.background.copy(alpha = 0.86f))),
                        blurRadius = 20.dp,
                        noiseFactor = 0f,
                    ),
                ),
        )
        Box(Modifier.matchParentSize().graphicsLayer { alpha = visible }, contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.border.copy(alpha = 0.6f)))
        }
        content()
    }
}

/**
 * Tab root: large title row plus scrolling content. Content slides under a frosted status bar,
 * and once the large title has scrolled away a small one fades in at the top.
 */
@Composable
fun TabScreen(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomPadding: Dp = 24.dp,
    /** Makes the date and title tappable (the Today page's date picker). */
    onHeaderClick: (() -> Unit)? = null,
    /** Share a page's own haze when something else on it frosts the content too. */
    haze: HazeState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val hazeState = haze ?: remember { HazeState() }
    val density = LocalDensity.current
    val frostAfter = with(density) { 4.dp.toPx() }
    val titleAfter = with(density) { 52.dp.toPx() }
    val fade = with(density) { 20.dp.toPx() }
    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .verticalScroll(scroll)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomPadding)),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .graphicsLayer { alpha = 1f - scroll.past(titleAfter - fade, fade * 1.5f) }
                        .then(if (onHeaderClick != null) Modifier.clickable(role = Role.Button, onClick = onHeaderClick) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (supporting != null) Text(supporting, style = KiloType.label, color = KiloTheme.colors.inkMuted)
                    Text(title, style = KiloType.display)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
            }
            content()
        }
        val frost by remember { derivedStateOf { scroll.past(frostAfter, fade) } }
        val titleShown by remember { derivedStateOf { scroll.past(titleAfter, fade) } }
        FrostedBar(hazeState, frost) {
            Box(Modifier.windowInsetsPadding(WindowInsets.statusBars).fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                Text(
                    title,
                    Modifier.graphicsLayer {
                        alpha = titleShown
                        translationY = (1f - titleShown) * 8.dp.toPx()
                    },
                    style = KiloType.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Pushed screen: back arrow, title, scrolling content and an optional pinned bottom area. The
 * header floats over the content and frosts once the page scrolls.
 */
@Composable
fun DetailScreen(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    bottomBar: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val haze = remember { HazeState() }
    val fade = with(LocalDensity.current) { 16.dp.toPx() }
    Column(modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .hazeSource(haze)
                    .verticalScroll(scroll)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    // Without a bottom bar the last row must still scroll clear of the system navigation bar.
                    .then(if (bottomBar == null) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier)
                    .padding(start = 16.dp, end = 16.dp, top = 64.dp + 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
            val frost by remember { derivedStateOf { scroll.past(0f, fade) } }
            FrostedBar(haze, frost) {
                Row(
                    Modifier.windowInsetsPadding(WindowInsets.statusBars).fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (onBack != null) {
                        CircleIconButton(KiloIcons.ChevronLeft, tr("返回", "Back"), onBack, container = androidx.compose.ui.graphics.Color.Transparent, iconSize = 22.dp)
                    }
                    Text(title, Modifier.weight(1f), style = KiloType.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    trailing?.invoke()
                }
            }
        }
        if (bottomBar != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            ) {
                bottomBar()
            }
        }
    }
}

/** An empty list or page: a soft icon tile over a short line, centred. */
@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = KiloTheme.colors
    Column(
        modifier.fillMaxWidth().padding(vertical = if (compact) 18.dp else 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        val tile = if (compact) 44.dp else 60.dp
        Box(
            Modifier.size(tile).clip(androidx.compose.foundation.shape.RoundedCornerShape(tile * 0.32f)).background(c.limeSoft),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Icon(icon, null, Modifier.size(tile * 0.46f), tint = c.ink)
        }
        Text(text, style = KiloType.label, color = c.inkMuted)
    }
}

@Composable
fun CenteredNote(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
        Text(text, style = KiloType.label, color = KiloTheme.colors.inkMuted)
    }
}
