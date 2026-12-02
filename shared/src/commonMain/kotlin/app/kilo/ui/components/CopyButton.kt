package app.kilo.ui.components

import app.kilo.i18n.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import kotlinx.coroutines.delay

/**
 * Copies [text] (an error, say) so it can be pasted into feedback or a chat; reads "已复制" for a
 * moment after a tap.
 */
@Composable
@Suppress("DEPRECATION")
fun CopyButton(text: String, modifier: Modifier = Modifier, color: Color = KiloTheme.colors.inkMuted) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Row(
        modifier
            // The touch padding hangs out to the left, so the icon lines up with the text above.
            .offset(x = (-8).dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClickLabel = tr("复制", "Copy")) {
                clipboard.setText(AnnotatedString(text))
                copied = true
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(if (copied) KiloIcons.Check else KiloIcons.Copy, null, Modifier.size(14.dp), tint = color)
        Text(if (copied) tr("已复制", "Copied") else tr("复制", "Copy"), fontSize = 13.sp, color = color)
    }
}
