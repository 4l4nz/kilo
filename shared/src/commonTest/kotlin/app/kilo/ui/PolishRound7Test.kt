package app.kilo.ui

import app.kilo.ai.AiPresets
import app.kilo.domain.Energy
import app.kilo.domain.GoalType
import app.kilo.ui.components.modelDisplayName
import app.kilo.ui.theme.ProviderIcons
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PolishRound7Test {
    @Test
    fun suggestedTargetStartsFromBmi22InsideTheHealthyRange() {
        val range = Energy.healthyRange(174.0)
        assertEquals(56.0, range.start, 0.1)
        assertEquals(72.4, range.endInclusive, 0.1)
        assertEquals(66.5, Energy.suggestedTarget(174.0, 82.0, GoalType.LOSE))
        // Already below BMI 22: a few kilos down, never under the healthy range.
        assertEquals(59.0, Energy.suggestedTarget(174.0, 62.0, GoalType.LOSE))
        assertEquals(66.5, Energy.suggestedTarget(174.0, 60.0, GoalType.GAIN))
        assertEquals(73.0, Energy.suggestedTarget(174.0, 70.0, GoalType.GAIN))
        assertNull(Energy.suggestedTarget(174.0, 70.0, GoalType.MAINTAIN))
    }

    @Test
    fun modelIdsReadAsNames() {
        assertEquals("Gemini 4 Hydrogen", modelDisplayName("gemini-4-hydrogen"))
        assertEquals("Claude Opus 5.5", modelDisplayName("claude-opus-5-5"))
        assertEquals("DeepSeek Flash", modelDisplayName("deepseek-flash"))
        assertEquals("GPT-5 Mini", modelDisplayName("gpt-5-mini"))
        assertEquals("Gemini 4 Neon", modelDisplayName("models/gemini-4-neon"))
    }

    @Test
    fun everyNamedProviderHasItsMark() {
        AiPresets.all.filter { it != AiPresets.custom }.forEach { assertNotNull(ProviderIcons.forPreset(it.id), it.id) }
        assertNull(ProviderIcons.forPreset(AiPresets.custom.id))
        assertTrue(AiPresets.all.size >= 12)
    }
}
