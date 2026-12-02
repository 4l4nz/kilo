package app.kilo.ai

import app.kilo.i18n.tr

enum class AiProvider(val label: String) {
    OPENAI_COMPATIBLE(tr("OpenAI 兼容", "OpenAI-compatible")),
    /** Anthropic's Messages API. */
    ANTHROPIC("Anthropic Claude"),
    /** Gemini's native API (generateContent) with an AI Studio key. */
    GOOGLE("Google Gemini"),
}

/** PRD AI-04: whether AI-proposed records wait for a tap. */
enum class ConfirmPolicy(val label: String) {
    ALWAYS(tr("每次确认", "Always")),
    AUTO_HIGH_CONFIDENCE(tr("高置信度自动", "Auto if sure")),
}

data class AiConfig(
    val provider: AiProvider = AiProvider.OPENAI_COMPATIBLE,
    val baseUrl: String = "",
    val model: String = "",
    val confirmPolicy: ConfirmPolicy = ConfirmPolicy.ALWAYS,
) {
    /** Google and Anthropic have fixed default addresses, so only the model is needed there. */
    val isComplete: Boolean get() = (baseUrl.isNotBlank() || provider != AiProvider.OPENAI_COMPATIBLE) && model.isNotBlank()
}

data class ToolCall(val id: String, val name: String, val arguments: String)

sealed interface CheckResult {
    data object Pass : CheckResult
    data class Fail(val message: String) : CheckResult
    data object Skipped : CheckResult
}

data class ConnectionReport(
    val reachable: CheckResult,
    val tools: CheckResult,
    val vision: CheckResult,
) {
    val allPassed: Boolean get() = listOf(reachable, tools, vision).all { it == CheckResult.Pass }
}
