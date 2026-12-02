package app.kilo.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * Kilo's press feedback in place of Material's ripple: the pressed thing shrinks a little and a
 * soft overlay with rounded corners fades in. Nothing is ever drawn as a square block, whatever
 * the clickable's own shape or clip.
 */
data class PressIndication(val overlay: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource, overlay)
}

private class PressNode(private val source: InteractionSource, private val overlay: Color) : Modifier.Node(), DrawModifierNode {
    private val progress = Animatable(0f)
    private var pressJob: Job? = null

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        pressJob = coroutineScope.launch { progress.animateTo(1f, tween(90)) { invalidateDraw() } }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        val pressing = pressJob
                        coroutineScope.launch {
                            // A quick tap still shows the whole press before letting go.
                            pressing?.join()
                            progress.animateTo(0f, tween(220)) { invalidateDraw() }
                        }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val p = progress.value
        if (p == 0f) {
            drawContent()
            return
        }
        // Small things (buttons, chips) dip more than whole rows and cards.
        val depth = if (size.width < 160.dp.toPx()) 0.05f else 0.015f
        val s = 1f - depth * p
        scale(s) {
            this@draw.drawContent()
            val r = min(16.dp.toPx(), size.minDimension / 2)
            drawRoundRect(overlay.copy(alpha = overlay.alpha * p), cornerRadius = CornerRadius(r, r))
        }
    }
}
