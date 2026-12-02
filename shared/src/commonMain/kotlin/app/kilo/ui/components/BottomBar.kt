package app.kilo.ui.components

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType

enum class MainTab(val label: String) {
    TODAY(tr("今日", "Today")),
    TRAINING(tr("训练", "Training")),
    AI(tr("AI 助手", "AI")),
    DIET(tr("饮食", "Diet")),
    BODY(tr("身体", "Body")),
    ;

    val icon: ImageVector
        get() = when (this) {
            TODAY -> KiloIcons.Home
            TRAINING -> KiloIcons.Dumbbell
            AI -> KiloIcons.Sparkle
            DIET -> KiloIcons.Bowl
            BODY -> KiloIcons.Scale
        }
}

@Composable
fun KiloBottomBar(selected: MainTab, onSelect: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    Column(modifier.fillMaxWidth().background(c.surface)) {
        Divider(if (c.isDark) c.line else c.border.copy(alpha = 0.5f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.Top,
        ) {
            MainTab.entries.forEach { tab ->
                if (tab == MainTab.AI) {
                    AiTabButton(selected = selected == tab, onClick = { onSelect(tab) }, modifier = Modifier.weight(1f))
                } else {
                    TabItem(tab, selected == tab, { onSelect(tab) }, Modifier.weight(1f))
                }
            }
        }
        Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
    }
}

@Composable
private fun TabItem(tab: MainTab, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = KiloTheme.colors
    // The pill grows out from the icon and the icon gives a small hop when its tab is picked.
    val pill by androidx.compose.animation.core.animateFloatAsState(
        if (selected) 1f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "pill",
    )
    val hop = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(selected) {
        if (selected) {
            hop.snapTo(1f)
            hop.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.35f, stiffness = 380f))
        }
    }
    val tint by androidx.compose.animation.animateColorAsState(if (selected) c.ink else c.navInactive, label = "tint")
    Column(
        modifier = modifier
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.width(56.dp).height(30.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = 0.45f + 0.55f * pill
                        alpha = pill.coerceIn(0f, 1f)
                    }
                    .clip(RoundedCornerShape(15.dp))
                    .background(c.limeSoft),
            )
            Icon(
                tab.icon, null,
                Modifier.size(22.dp).graphicsLayer {
                    translationY = -hop.value * 3.dp.toPx()
                    val s = 1f + hop.value * 0.12f
                    scaleX = s
                    scaleY = s
                },
                tint = tint,
            )
        }
        Text(
            tab.label,
            style = KiloType.nav.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = tint,
        )
    }
}

@Composable
private fun AiTabButton(selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = KiloTheme.colors
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .offset(y = (-24).dp)
                .size(56.dp)
                .shadow(10.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(if (selected) c.lime else if (c.isDark) c.heroRaised else c.hero)
                .semantics { this.selected = selected }
                .clickable(role = Role.Tab, onClickLabel = MainTab.AI.label, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(KiloIcons.Sparkle, MainTab.AI.label, Modifier.size(26.dp), tint = if (selected) c.onLime else c.lime)
        }
    }
}
