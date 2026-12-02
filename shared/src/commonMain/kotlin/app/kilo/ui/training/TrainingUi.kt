package app.kilo.ui.training

import app.kilo.i18n.tr
import app.kilo.ui.components.bleed

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.NumberText
import app.kilo.ui.components.NumText
import app.kilo.ui.components.NumberFieldRow
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.sources.DialogSurface
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType

/** Keeps the display on while composed (PRD WO-07). */
@Composable
expect fun KeepScreenOn()

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, container: Color = KiloTheme.colors.background, content: Color = KiloTheme.colors.ink) {
    Box(
        modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(container).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 12.sp, color = content, maxLines = 1)
    }
}

/** Selectable pill used for filters and option rows. */
@Composable
fun ChoicePill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .height(36.dp)
            .clip(shape)
            .then(if (selected) Modifier.background(c.primaryButton) else Modifier.border(1.5.dp, c.border, shape).background(c.surface))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 13.sp, color = if (selected) c.onPrimaryButton else c.ink, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal, maxLines = 1)
    }
}

/** Label with − value + controls. */
@Composable
fun Stepper(label: String, value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, min: Int = 0, max: Int = 99, step: Int = 1, format: (Int) -> String = { it.toString() }) {
    val c = KiloTheme.colors
    Row(modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = KiloType.body)
        StepButton(KiloIcons.Minus, tr("减少$label", "Decrease $label"), enabled = value - step >= min) { onChange(value - step) }
        NumText(format(value), 17.sp, Modifier.width(76.dp).padding(horizontal = 4.dp), weight = FontWeight.SemiBold, color = c.ink)
        StepButton(KiloIcons.Plus, tr("增加$label", "Increase $label"), enabled = value + step <= max) { onChange(value + step) }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = KiloTheme.colors
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(c.background).clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(18.dp), tint = if (enabled) c.ink else c.inkMuted.copy(alpha = 0.4f))
    }
}

/** Single number entry; blank saves null. */
@Composable
fun NumberDialog(
    title: String,
    initial: Double?,
    suffix: String,
    decimal: Boolean,
    onDismiss: () -> Unit,
    onSave: (Double?) -> Unit,
) {
    var text by remember { mutableStateOf(initial?.let { if (decimal) NumberText.oneDecimalTrim(it) else it.toInt().toString() }.orEmpty()) }
    DialogSurface(title, onDismiss) {
        NumberFieldRow(title, text, { text = it }, suffix, decimal = decimal, container = KiloTheme.colors.background, autoFocus = true, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("取消", "Cancel"), onDismiss, Modifier.weight(1f).height(52.dp))
            PrimaryButton(tr("保存", "Save"), { onSave(text.replace(',', '.').toDoubleOrNull()) }, Modifier.weight(1f).height(52.dp))
        }
    }
}

/** 58:12 or 1:02:03. */
fun clockText(totalSec: Long): String {
    val s = totalSec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    fun pad(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${pad(m)}:${pad(sec)}" else "${pad(m)}:${pad(sec)}"
}

/** 90 秒 / 2 分钟 / 2 分 30 秒. */
fun restText(sec: Int): String = when {
    sec < 60 -> tr("$sec 秒", "$sec s")
    sec % 60 == 0 -> tr("${sec / 60} 分钟", "${sec / 60} min")
    else -> tr("${sec / 60} 分 ${sec % 60} 秒", "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}")
}

fun kg(value: Double?): String = value?.let { NumberText.oneDecimalTrim(it) } ?: "—"

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(KiloTheme.colors.surface).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** A titled switch row inside a setting group. */
@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, showDivider: Boolean = true) {
    Column(Modifier.fillMaxWidth()) {
        if (showDivider) app.kilo.ui.components.Divider()
        // The whole row toggles, not just the switch.
        Row(
            Modifier.bleed(10.dp).fillMaxWidth().height(52.dp)
                .clickable(role = androidx.compose.ui.semantics.Role.Switch) { onChange(!checked) }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = KiloType.body)
            app.kilo.ui.components.KiloSwitch(checked, onChange)
        }
    }
}

/** Rest choices up to 15 minutes; 0 is "your default rest". */
val REST_CHOICES = listOf(0, 30, 45, 60, 90, 120, 150, 180, 240, 300, -1)

fun restChoiceText(sec: Int, defaultSec: Int): String = when (sec) {
    0 -> tr("默认（${restText(defaultSec)}）", "Default (${restText(defaultSec)})")
    -1 -> tr("自定义", "Custom")
    else -> restText(sec)
}

/** Picks a rest: a common length, the default, or a typed number of seconds. */
@Composable
fun RestPicker(title: String, current: Int, defaultSec: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    if (custom) {
        NumberDialog(title, current.takeIf { it > 0 }?.toDouble(), tr("秒", "s"), decimal = false, onDismiss = onDismiss) { v ->
            onPick((v ?: 0.0).toInt().coerceIn(0, 900))
        }
    } else {
        app.kilo.ui.sources.OptionDialog(title, REST_CHOICES, { restChoiceText(it, defaultSec) }, current.takeIf { it in REST_CHOICES }, onDismiss) {
            if (it == -1) custom = true else onPick(it)
        }
    }
}

/** A tile naming the exercise's muscle group in its own tint, standing in for exercise pictures. */
@Composable
fun MuscleTile(bodyPart: String?, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val c = KiloTheme.colors
    val group = bodyPart?.let { app.kilo.domain.training.MuscleGroup.of(it) }
    val tint = when (group) {
        app.kilo.domain.training.MuscleGroup.CHEST -> c.protein
        app.kilo.domain.training.MuscleGroup.BACK -> c.positive
        app.kilo.domain.training.MuscleGroup.SHOULDERS -> c.carbs
        app.kilo.domain.training.MuscleGroup.ARMS -> c.fat
        app.kilo.domain.training.MuscleGroup.LEGS -> c.water
        app.kilo.domain.training.MuscleGroup.CORE -> c.burn
        app.kilo.domain.training.MuscleGroup.CARDIO -> c.burnStrong
        else -> c.inkMuted
    }
    androidx.compose.foundation.layout.Box(
        modifier.size(size).clip(androidx.compose.foundation.shape.RoundedCornerShape(size * 0.3f)).background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        if (group == app.kilo.domain.training.MuscleGroup.CARDIO) {
            androidx.compose.material3.Icon(app.kilo.ui.theme.KiloIcons.HeartPulse, null, Modifier.size(size * 0.5f), tint = tint)
        } else {
            Text(
                when (group) {
                    app.kilo.domain.training.MuscleGroup.ARMS -> tr("臂", "Ar")
                    app.kilo.domain.training.MuscleGroup.CORE -> tr("核", "Co")
                    null -> "·"
                    // One hanzi reads fine; English needs two letters to tell Chest from Core.
                    else -> group.label.take(if (app.kilo.i18n.Lang.isEnglish) 2 else 1)
                },
                color = tint,
                fontSize = (size.value * 0.4f).sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            )
        }
    }
}
