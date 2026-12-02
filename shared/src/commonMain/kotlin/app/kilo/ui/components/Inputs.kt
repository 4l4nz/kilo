package app.kilo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import app.kilo.ui.theme.numStyle

/** Label on the left, right-aligned numeric input with a unit, as one card row. */
@Composable
fun NumberFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    suffix: String,
    modifier: Modifier = Modifier,
    decimal: Boolean = true,
    placeholder: String = "",
    error: Boolean = false,
    container: Color = KiloTheme.colors.surface,
    /** Puts the cursor here (and opens the keyboard) when the row first appears. */
    autoFocus: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
) {
    val c = KiloTheme.colors
    val shape = RoundedCornerShape(18.dp)
    val focus = remember { FocusRequester() }
    if (autoFocus) androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(shape)
            .background(container)
            .then(if (error) Modifier.border(1.5.dp, c.danger, shape) else Modifier)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { focus.requestFocus() }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, Modifier.weight(1f), style = KiloType.body)
        BasicTextField(
            value = value,
            onValueChange = { raw -> onValueChange(raw.filter { it.isDigit() || (decimal && it == '.') }.take(6)) },
            singleLine = true,
            textStyle = numStyle(20.sp).copy(color = c.ink, textAlign = TextAlign.End),
            cursorBrush = SolidColor(c.ink),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
                imeAction = imeAction,
            ),
            modifier = Modifier.weight(1f).focusRequester(focus),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) Text(placeholder, style = numStyle(20.sp).copy(color = c.border, textAlign = TextAlign.End))
                    inner()
                }
            },
        )
        Text(suffix, style = KiloType.label, color = c.inkMuted)
    }
}

/** Label above, free text below; used for Base URL, model and API key. */
@Composable
fun TextFieldCard(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    container: Color = KiloTheme.colors.surface,
    singleLine: Boolean = true,
    autoFocus: Boolean = false,
) {
    val c = KiloTheme.colors
    val focus = remember { FocusRequester() }
    if (autoFocus) androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(container)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { focus.requestFocus() }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = KiloType.caption, color = c.inkMuted)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 3,
            textStyle = TextStyle(fontSize = 16.sp, color = c.ink, lineHeight = 24.sp),
            cursorBrush = SolidColor(c.ink),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp).focusRequester(focus),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(placeholder, fontSize = 16.sp, color = c.border)
                    inner()
                }
            },
        )
    }
}

/** Large selectable tile (sex, goal, activity level). */
@Composable
fun ChoiceTile(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    val c = KiloTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) c.hero else c.surface)
            .then(if (selected) Modifier else Modifier.border(1.5.dp, c.line, shape))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (selected) c.lime else c.ink)
        if (detail != null) Text(detail, style = KiloType.caption, color = if (selected) c.onHeroMuted else c.inkMuted)
    }
}

/** Pill segmented control. */
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KiloTheme.colors
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (c.isDark) c.surfaceMuted else c.line)
            .padding(4.dp),
    ) {
        val n = options.size.coerceAtLeast(1)
        val gap = 4.dp
        val segment = (maxWidth - gap * (n - 1)) / n
        // The white thumb slides to the picked segment.
        val x by androidx.compose.animation.core.animateDpAsState(
            (segment + gap) * selectedIndex.coerceIn(0, n - 1),
            androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 600f),
            label = "thumb",
        )
        Box(
            Modifier
                .offset(x = x)
                .width(segment)
                .height(38.dp)
                .shadow(if (c.isDark) 0.dp else 1.5.dp, RoundedCornerShape(10.dp))
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val color by androidx.compose.animation.animateColorAsState(if (selected) c.ink else c.inkMuted, label = "label")
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Tab) {
                            if (!selected) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick)
                            onSelect(index)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        color = color,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun KiloSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = KiloTheme.colors
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = {
            haptics.performHapticFeedback(if (it) androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOn else androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOff)
            onCheckedChange(it)
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = c.lime,
            checkedTrackColor = if (c.isDark) c.heroRaised else c.ink,
            checkedBorderColor = if (c.isDark) c.heroRaised else c.ink,
            uncheckedThumbColor = c.surface,
            uncheckedTrackColor = c.border,
            uncheckedBorderColor = c.border,
        ),
    )
}
