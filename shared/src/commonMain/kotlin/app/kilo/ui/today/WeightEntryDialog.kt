package app.kilo.ui.today

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import app.kilo.domain.DateText
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import app.kilo.ui.components.NumberFieldRow
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import app.kilo.ui.theme.numStyle

/**
 * Weight, plus an optional body-fat reading when [withBodyFat]. The date and time start at
 * [initialAt] (now when null) and can be moved back to log an earlier weigh-in.
 */
@Composable
fun WeightEntryDialog(
    initialKg: Double?,
    onDismiss: () -> Unit,
    withBodyFat: Boolean = false,
    initialAt: LocalDateTime? = null,
    onSave: (kg: Double, bodyFatPct: Double?, at: Instant) -> Unit,
) {
    val zone = remember { TimeZone.currentSystemDefault() }
    val now = remember { Clock.System.now().toLocalDateTime(zone) }
    var at by remember { mutableStateOf(initialAt ?: now) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val units = app.kilo.ui.components.LocalUnits.current
    // Pre-filled value starts fully selected, so typing replaces it instead of prepending.
    var field by remember {
        val initial = initialKg?.let { units.weightText(it) } ?: ""
        mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length)))
    }
    var bodyFat by remember { mutableStateOf("") }
    // Typed in the display unit, saved in kg.
    val value = field.text.toDoubleOrNull()?.let(units::kg)?.takeIf { it in 20.0..300.0 }
    val fat = bodyFat.toDoubleOrNull()?.takeIf { it in 2.0..70.0 }
    val fatValid = bodyFat.isBlank() || fat != null
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val c = KiloTheme.colors

    app.kilo.ui.components.DialogFrame(onDismiss) {
        Text(tr("记录体重", "Log weight"), style = KiloType.title)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.surfaceMuted)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                value = field,
                onValueChange = { next ->
                    val filtered = next.text.filter { it.isDigit() || it == '.' }.take(5)
                    field = if (filtered == next.text) next else TextFieldValue(filtered, selection = TextRange(filtered.length))
                },
                singleLine = true,
                textStyle = numStyle(40.sp).copy(color = c.ink, textAlign = TextAlign.End),
                cursorBrush = SolidColor(c.ink),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = if (withBodyFat) ImeAction.Next else ImeAction.Done,
                ),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            Text(units.weightLabel, fontSize = 16.sp, color = c.inkMuted)
        }
        if (withBodyFat) {
            NumberFieldRow(
                label = tr("体脂率", "Body fat"),
                value = bodyFat,
                onValueChange = { bodyFat = it },
                suffix = "%",
                placeholder = tr("选填", "Optional"),
                error = !fatValid,
                container = c.surfaceMuted,
            )
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceMuted).padding(start = 18.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr("时间", "Time"), Modifier.weight(1f), style = KiloType.body)
            TimeChip(dayLabel(at.date, now.date), onClick = { pickDate = true })
            TimeChip(DateText.clock(at.time), onClick = { pickTime = true })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("取消", "Cancel"), onDismiss, Modifier.weight(1f).height(52.dp))
            PrimaryButton(
                tr("保存", "Save"),
                {
                    // A time later today than now can't have been weighed yet.
                    val instant = at.toInstant(zone).let { if (it > Clock.System.now()) Clock.System.now() else it }
                    value?.let { onSave(it, fat, instant) }
                },
                Modifier.weight(1f).height(52.dp),
                enabled = value != null && fatValid,
            )
        }
    }

    if (pickDate) {
        PastDayPicker(at.date, now.date, onDismiss = { pickDate = false }) { day ->
            at = LocalDateTime(day, at.time)
            pickDate = false
        }
    }
    if (pickTime) {
        app.kilo.ui.sources.ReminderTimeDialog(at.time, onDismiss = { pickTime = false }, title = tr("称重时间", "Weigh-in time")) { time ->
            at = LocalDateTime(at.date, time)
            pickTime = false
        }
    }
}

@Composable
private fun TimeChip(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 16.dp),
        style = KiloType.body,
        fontWeight = FontWeight.Medium,
    )
}

private fun dayLabel(day: LocalDate, today: LocalDate): String = when (today.toEpochDays() - day.toEpochDays()) {
    0 -> tr("今天", "Today")
    1 -> tr("昨天", "Yesterday")
    else -> DateText.monthDay(day)
}

/** A day within the past year; the picker works in UTC midnights. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PastDayPicker(selected: LocalDate, today: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val dayMillis = 86_400_000L
    val state = rememberDatePickerState(
        initialSelectedDateMillis = selected.toEpochDays() * dayMillis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val day = utcTimeMillis / dayMillis
                return day <= today.toEpochDays() && day > today.toEpochDays() - 366
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPick(LocalDate.fromEpochDays((it / dayMillis).toInt())) } ?: onDismiss() }) {
                Text(tr("确定", "OK"), color = KiloTheme.colors.ink)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel"), color = KiloTheme.colors.inkMuted) } },
    ) {
        DatePicker(state = state, showModeToggle = false)
    }
}
