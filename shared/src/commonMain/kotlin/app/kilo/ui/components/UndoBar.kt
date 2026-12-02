package app.kilo.ui.components

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.ui.theme.KiloTheme

/** A dark bar confirming what just happened, with 撤销 when it can be taken back. */
@Composable
fun UndoBar(text: String, onUndo: (() -> Unit)?, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(c.hero)
            .padding(start = 16.dp, end = if (onUndo != null) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f).padding(vertical = 14.dp), fontSize = 14.sp, color = c.onHero, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (onUndo != null) {
            Text(
                tr("撤销", "Undo"),
                Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onUndo).padding(horizontal = 12.dp, vertical = 14.dp),
                fontSize = 14.sp,
                color = c.lime,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
