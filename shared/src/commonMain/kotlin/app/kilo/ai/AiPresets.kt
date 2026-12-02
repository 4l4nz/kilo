package app.kilo.ai

import app.kilo.i18n.tr

/**
 * The providers people usually mean, so picking one fills in the protocol, address and a model.
 * Model IDs are left empty where a provider's IDs come from its own console (Doubao) or there is
 * no single obvious default (OpenRouter, Kimi, SiliconFlow, xAI); "自定义" is any other
 * OpenAI-compatible service. Each preset keeps its own API key.
 */
data class AiPreset(
    val id: String,
    val label: String,
    val protocol: AiProvider,
    val baseUrl: String,
    val model: String,
    val keyHint: String,
)

object AiPresets {
    val google = AiPreset("google", "Google Gemini", AiProvider.GOOGLE, GeminiNative.DEFAULT_BASE_URL, "gemini-4-hydrogen", tr("AI Studio 的 API Key", "AI Studio API key"))
    val anthropic = AiPreset("anthropic", "Anthropic Claude", AiProvider.ANTHROPIC, AnthropicNative.DEFAULT_BASE_URL, AnthropicNative.DEFAULT_MODEL, "sk-ant-…")
    val custom = AiPreset("custom", tr("自定义（OpenAI 兼容）", "Custom (OpenAI-compatible)"), AiProvider.OPENAI_COMPATIBLE, "", "", "sk-…")

    val all: List<AiPreset> = listOf(
        google,
        anthropic,
        AiPreset("openai", "OpenAI", AiProvider.OPENAI_COMPATIBLE, "https://api.openai.com/v1", "gpt-5-mini", "sk-…"),
        AiPreset("deepseek", "DeepSeek", AiProvider.OPENAI_COMPATIBLE, "https://api.deepseek.com", "deepseek-flash", "sk-…"),
        AiPreset("qwen", tr("阿里云百炼（通义千问）", "Alibaba Cloud Model Studio (Qwen)"), AiProvider.OPENAI_COMPATIBLE, "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen3-vl-plus", "sk-…"),
        AiPreset("doubao", tr("火山方舟（豆包）", "Volcano Engine Ark (Doubao)"), AiProvider.OPENAI_COMPATIBLE, "https://ark.cn-beijing.volces.com/api/v3", "", tr("方舟 API Key", "Ark API key")),
        AiPreset("zhipu", tr("智谱 GLM", "Zhipu GLM"), AiProvider.OPENAI_COMPATIBLE, "https://open.bigmodel.cn/api/paas/v4", "glm-4.6v-flash", tr("智谱 API Key", "Zhipu API key")),
        AiPreset("moonshot", tr("Kimi（月之暗面）", "Kimi (Moonshot AI)"), AiProvider.OPENAI_COMPATIBLE, "https://api.moonshot.cn/v1", "", "sk-…"),
        AiPreset("siliconflow", tr("硅基流动", "SiliconFlow"), AiProvider.OPENAI_COMPATIBLE, "https://api.siliconflow.cn/v1", "", "sk-…"),
        AiPreset("openrouter", "OpenRouter", AiProvider.OPENAI_COMPATIBLE, "https://openrouter.ai/api/v1", "", "sk-or-…"),
        AiPreset("xai", "xAI Grok", AiProvider.OPENAI_COMPATIBLE, "https://api.x.ai/v1", "", "xai-…"),
        custom,
    )

    fun byId(id: String): AiPreset = all.firstOrNull { it.id == id } ?: custom

    /** The preset a saved setting belongs to: same protocol and address, else the protocol's own. */
    fun match(config: AiConfig): AiPreset {
        val url = config.baseUrl.trim().trimEnd('/')
        return all.firstOrNull { it.protocol == config.provider && it.baseUrl.isNotEmpty() && it.baseUrl.trimEnd('/') == url }
            ?: when (config.provider) {
                AiProvider.GOOGLE -> google
                AiProvider.ANTHROPIC -> anthropic
                AiProvider.OPENAI_COMPATIBLE -> custom
            }
    }
}
