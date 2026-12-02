package app.kilo.ui.sources

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.scale.S400Decoder
import app.kilo.ui.components.Divider
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.datetime.LocalTime

@Composable
fun DialogSurface(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    app.kilo.ui.components.DialogFrame(onDismiss) {
        Text(title, style = KiloType.title)
        content()
    }
}

@Composable
fun <T> OptionDialog(title: String, options: List<T>, label: (T) -> String, selected: T?, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    val c = KiloTheme.colors
    DialogSurface(title, onDismiss) {
        Column {
            options.forEachIndexed { i, option ->
                if (i > 0) Divider()
                Row(
                    Modifier.fillMaxWidth().height(52.dp).clickable(role = Role.RadioButton) { onPick(option) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label(option), Modifier.weight(1f), fontSize = 15.sp)
                    if (option == selected) Icon(KiloIcons.Check, null, Modifier.size(18.dp), tint = c.ink)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderTimeDialog(initial: LocalTime, onDismiss: () -> Unit, title: String = tr("称重提醒", "Weigh-in reminder"), onSave: (LocalTime) -> Unit) {
    val c = KiloTheme.colors
    val picker = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    DialogSurface(title, onDismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TimePicker(
                state = picker,
                colors = TimePickerDefaults.colors(
                    clockDialColor = c.background,
                    selectorColor = c.ink,
                    timeSelectorSelectedContainerColor = c.limeSoft,
                    timeSelectorSelectedContentColor = c.ink,
                    timeSelectorUnselectedContainerColor = c.background,
                    timeSelectorUnselectedContentColor = c.ink,
                ),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("取消", "Cancel"), onDismiss, Modifier.weight(1f).height(52.dp))
            PrimaryButton(tr("保存", "Save"), { onSave(LocalTime(picker.hour, picker.minute)) }, Modifier.weight(1f).height(52.dp))
        }
    }
}

/** Bind key (and MAC when added by hand) for the Xiaomi scale. */
@Composable
fun BindScaleDialog(target: BindTarget, onDismiss: () -> Unit, onBind: (mac: String, key: String) -> Boolean) {
    val c = KiloTheme.colors
    var mac by remember { mutableStateOf(target.mac) }
    var key by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    val macOk = S400Decoder.normalizeMac(mac) != null
    val keyOk = S400Decoder.isValidBindKey(key)
    DialogSurface(target.name, onDismiss) {
        if (target.editMac) {
            TextFieldCard(
                label = tr("MAC 地址", "MAC address"),
                value = mac,
                onValueChange = { mac = it.uppercase().filter { ch -> ch.isLetterOrDigit() || ch == ':' }.take(17) },
                placeholder = "AA:BB:CC:DD:EE:FF",
                container = c.surfaceMuted,
            )
        } else {
            Text(target.mac, fontSize = 13.sp, color = c.inkMuted)
        }
        TextFieldCard(
            label = tr("绑定密钥 ${key.length}/32", "Bind key ${key.length}/32"),
            value = key,
            onValueChange = {
                key = it.lowercase().filter { ch -> ch in '0'..'9' || ch in 'a'..'f' }.take(32)
                failed = false
            },
            placeholder = tr("32 位十六进制", "32 hex digits"),
            keyboardType = KeyboardType.Ascii,
            container = c.surfaceMuted,
        )
        if (failed) Text(tr("MAC 或密钥格式不对", "The MAC or key format is wrong"), fontSize = 13.sp, color = c.danger)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("取消", "Cancel"), onDismiss, Modifier.weight(1f).height(52.dp))
            PrimaryButton(
                tr("绑定", "Bind"),
                { if (!onBind(mac, key)) failed = true },
                Modifier.weight(1f).height(52.dp),
                enabled = macOk && keyOk,
            )
        }
    }
}

@Composable
fun ConfirmDialog(title: String, confirm: String, danger: Boolean, body: String? = null, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    DialogSurface(title, onDismiss) {
        body?.let { Text(it, style = KiloType.body, color = KiloTheme.colors.inkMuted) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("取消", "Cancel"), onDismiss, Modifier.weight(1f).height(52.dp))
            PrimaryButton(
                confirm,
                onConfirm,
                Modifier.weight(1f).height(52.dp),
                container = if (danger) KiloTheme.colors.danger else KiloTheme.colors.primaryButton,
                content = if (danger) androidx.compose.ui.graphics.Color.White else KiloTheme.colors.onPrimaryButton,
            )
        }
    }
}
