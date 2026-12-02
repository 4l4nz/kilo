package app.kilo.ui.components

import app.kilo.i18n.tr
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class Swipe { Closed, Open }

/**
 * Swipe left to reveal a red 删除 button, then tap it (the WeChat pattern). The swipe plus the
 * tap is the confirmation, so callers delete straight away: the row folds away and then
 * [onDelete] runs. Callers that still ask first pass [confirm] so the row stays put. Tapping the
 * row while it is open closes it. [background] must be opaque: the row slides over the button.
 * Rows must be keyed by their item so a folded row is never reused for the next one.
 */
@Composable
fun SwipeToDelete(
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = KiloTheme.colors.surface,
    actionWidth: Dp = 76.dp,
    actionInset: Dp = 6.dp,
    label: String = tr("删除", "Delete"),
    confirm: Boolean = false,
    content: @Composable () -> Unit,
) {
    val c = KiloTheme.colors
    val widthPx = with(LocalDensity.current) { actionWidth.toPx() }
    val state = remember(widthPx) {
        AnchoredDraggableState(
            initialValue = Swipe.Closed,
            anchors = DraggableAnchors {
                Swipe.Closed at 0f
                Swipe.Open at -widthPx
            },
        )
    }
    val scope = rememberCoroutineScope()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    // A tick when the row settles open.
    androidx.compose.runtime.LaunchedEffect(state) {
        androidx.compose.runtime.snapshotFlow { state.currentValue }.collect {
            if (it == Swipe.Open) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
        }
    }
    val close: () -> Unit = { scope.launch { state.animateTo(Swipe.Closed) } }
    val removal = remember { androidx.compose.animation.core.Animatable(0f) }
    val delete: () -> Unit = {
        if (confirm) {
            close()
            onDelete()
        } else if (removal.targetValue == 0f) {
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
            scope.launch {
                removal.animateTo(1f, tween(240, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                onDelete()
            }
        }
    }
    val offset = state.offset.takeIf { !it.isNaN() } ?: 0f
    val revealed = (-offset / widthPx).coerceIn(0f, 1f)

    Box(
        modifier
            .layout { measurable, constraints ->
                // Folds the row's height away while it is being removed.
                val placeable = measurable.measure(constraints)
                val h = (placeable.height * (1f - removal.value)).roundToInt()
                layout(placeable.width, h) { placeable.place(0, 0) }
            }
            .graphicsLayer { alpha = 1f - removal.value }
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clipToBounds()
            .semantics {
                customActions = listOf(CustomAccessibilityAction(label) { delete(); true })
            },
    ) {
        if (revealed > 0f) {
            Box(
                Modifier.matchParentSize(),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Column(
                    Modifier
                        .width(actionWidth)
                        .fillMaxHeight()
                        .padding(start = actionInset, top = actionInset, bottom = actionInset)
                        .graphicsLayer { alpha = revealed; scaleX = 0.7f + 0.3f * revealed; scaleY = 0.7f + 0.3f * revealed }
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.danger)
                        .clickable(onClick = delete),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(KiloIcons.Trash, null, Modifier.size(18.dp), tint = Color.White)
                    Text(label, Modifier.padding(top = 2.dp), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Box(
            Modifier
                .offset { IntOffset((offset - removal.value * widthPx).roundToInt(), 0) }
                .anchoredDraggable(
                    state = state,
                    orientation = Orientation.Horizontal,
                    enabled = enabled,
                    flingBehavior = AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold = { it * 0.4f }, animationSpec = tween(220)),
                )
                .background(background),
        ) {
            content()
            // While open, a tap anywhere on the row only closes it.
            if (state.targetValue == Swipe.Open || state.currentValue == Swipe.Open) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close),
                )
            }
        }
    }
}
