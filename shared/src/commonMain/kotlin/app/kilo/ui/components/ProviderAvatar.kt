package app.kilo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.ProviderIcons

/** The provider's mark in lime on ink, Kilo's own colours; a custom service gets the sparkle. */
@Composable
fun ProviderAvatar(presetId: String?, size: Dp, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    val mark = presetId?.let(ProviderIcons::forPreset)
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(if (c.isDark) c.heroRaised else c.hero),
        contentAlignment = Alignment.Center,
    ) {
        Icon(mark ?: KiloIcons.Sparkle, null, Modifier.size(size * if (mark != null) 0.56f else 0.52f), tint = c.lime)
    }
}

/** A model ID made readable: gemini-4-hydrogen → Gemini 4 Hydrogen, claude-opus-5-5 → Claude Opus 5.5. */
fun modelDisplayName(id: String): String {
    val raw = id.trim().removePrefix("models/").removePrefix("google/")
    if (raw.isEmpty()) return raw
    val brands = mapOf("gpt" to "GPT", "glm" to "GLM", "deepseek" to "DeepSeek", "qwen" to "Qwen", "openai" to "OpenAI", "xai" to "xAI", "vl" to "VL")
    val parts = raw.split('-', '_').filter { it.isNotEmpty() }
    val words = mutableListOf<String>()
    var i = 0
    while (i < parts.size) {
        val p = parts[i]
        // Claude versions are written with dashes: opus-5-5 is Opus 5.5.
        if (p.all { it.isDigit() } && i + 1 < parts.size && parts[i + 1].all { it.isDigit() } && parts[i + 1].length <= 2 && raw.startsWith("claude")) {
            words += "$p.${parts[i + 1]}"
            i += 2
            continue
        }
        words += brands[p.lowercase()] ?: p.replaceFirstChar { it.uppercase() }
        i++
    }
    return words.joinToString(" ").replace("GPT 5", "GPT-5")
}
