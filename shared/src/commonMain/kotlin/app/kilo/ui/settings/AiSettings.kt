package app.kilo.ui.settings

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.ai.AiConfig
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import app.kilo.ai.AiPreset
import app.kilo.ai.AiPresets
import app.kilo.ai.AiProvider
import app.kilo.ai.CheckResult
import app.kilo.ai.ConfirmPolicy
import app.kilo.ai.ConnectionReport
import app.kilo.ai.OpenAiCompatibleClient
import app.kilo.data.SettingsRepository
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

data class AiSettingsState(
    val presetId: String = AiPresets.custom.id,
    val baseUrl: String = "",
    val model: String = "",
    val apiKeyInput: String = "",
    val savedKeyHint: String? = null,
    val confirmPolicy: ConfirmPolicy = ConfirmPolicy.ALWAYS,
    val testing: Boolean = false,
    val report: ConnectionReport? = null,
    val savedOnce: Boolean = false,
) {
    val preset: AiPreset get() = AiPresets.byId(presetId)

    /** Google and Anthropic have built-in addresses; every other provider needs one. */
    val canTest: Boolean get() = (baseUrl.isNotBlank() || preset.protocol != AiProvider.OPENAI_COMPATIBLE) && model.isNotBlank() && !testing
}

class AiSettingsViewModel(
    private val settings: SettingsRepository,
    private val client: OpenAiCompatibleClient,
) : ViewModel() {
    private val _state = MutableStateFlow(AiSettingsState())
    val state: StateFlow<AiSettingsState> = _state

    val savedConfig: StateFlow<AiConfig> = settings.aiConfig.stateIn(viewModelScope, SharingStarted.Eagerly, AiConfig())

    fun load() {
        viewModelScope.launch {
            val config = settings.aiConfig.first()
            _state.value = AiSettingsState(
                presetId = AiPresets.match(config).id,
                baseUrl = config.baseUrl,
                model = config.model,
                savedKeyHint = settings.apiKey()?.let(::hint),
                confirmPolicy = config.confirmPolicy,
            )
        }
    }

    /** A provider brings its address, a model and its own saved key; the custom entry keeps what was typed. */
    fun setPreset(preset: AiPreset) {
        val current = _state.value
        if (preset.id == current.presetId) return
        _state.update {
            it.copy(
                presetId = preset.id,
                baseUrl = if (preset == AiPresets.custom) "" else preset.baseUrl,
                model = preset.model,
                apiKeyInput = "",
                savedKeyHint = null,
                report = null,
            )
        }
        viewModelScope.launch {
            val hint = settings.apiKey(preset.id)?.let(::hint)
            _state.update { if (it.presetId == preset.id) it.copy(savedKeyHint = hint) else it }
        }
    }

    fun setBaseUrl(value: String) = _state.update { it.copy(baseUrl = value.trim(), report = null) }
    fun setModel(value: String) = _state.update { it.copy(model = value.trim(), report = null) }
    fun setApiKey(value: String) = _state.update { it.copy(apiKeyInput = value.trim(), report = null) }
    fun setConfirm(value: ConfirmPolicy) = _state.update { it.copy(confirmPolicy = value) }

    fun save() {
        viewModelScope.launch { persist() }
    }

    fun test() {
        if (!_state.value.canTest) return
        _state.update { it.copy(testing = true, report = null) }
        viewModelScope.launch {
            val (config, slot) = persist()
            val report = client.testConnection(config, settings.apiKey(slot))
            _state.update { it.copy(testing = false, report = report) }
        }
    }

    /** Saves the settings and the key; the key goes to the slot of the provider the saved address belongs to. */
    private suspend fun persist(): Pair<AiConfig, String> {
        val s = _state.value
        val config = AiConfig(provider = s.preset.protocol, baseUrl = s.baseUrl, model = s.model, confirmPolicy = s.confirmPolicy)
        settings.saveAiConfig(config)
        val slot = AiPresets.match(config).id
        if (s.apiKeyInput.isNotBlank()) settings.saveApiKey(s.apiKeyInput, slot)
        val hint = settings.apiKey(slot)?.let(::hint)
        _state.update { it.copy(presetId = slot, apiKeyInput = "", savedKeyHint = hint, savedOnce = true) }
        return config to slot
    }

    private fun hint(key: String): String = "•••• " + key.takeLast(4)
}

@Composable
fun AiSettingsScreen(onBack: () -> Unit) {
    val vm: AiSettingsViewModel = koinViewModel()
    LaunchedEffect(Unit) { vm.load() }
    val state by vm.state.collectAsState()
    var pickPreset by remember { mutableStateOf(false) }
    val preset = state.preset

    DetailScreen(
        title = tr("AI 设置", "AI settings"),
        onBack = onBack,
        bottomBar = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(if (state.savedOnce) tr("已保存", "Saved") else tr("保存", "Save"), vm::save, Modifier.weight(1f))
                PrimaryButton(
                    text = if (state.testing) tr("测试中…", "Testing…") else tr("连接测试", "Test connection"),
                    onClick = vm::test,
                    modifier = Modifier.weight(2f),
                    enabled = state.canTest,
                )
            }
        },
    ) {
        SettingGroup {
            SettingRow(title = tr("服务商", "Provider"), value = preset.label, showDivider = false, onClick = { pickPreset = true })
        }
        TextFieldCard(
            "Base URL", state.baseUrl, vm::setBaseUrl,
            placeholder = preset.baseUrl.ifEmpty { "https://api.example.com/v1" },
            keyboardType = KeyboardType.Uri,
        )
        TextFieldCard(tr("模型", "Model"), state.model, vm::setModel, placeholder = preset.model.ifEmpty { tr("模型名", "Model name") })
        TextFieldCard(
            label = "API Key",
            value = state.apiKeyInput,
            onValueChange = vm::setApiKey,
            placeholder = state.savedKeyHint ?: preset.keyHint,
            password = true,
        )

        GroupLabel(tr("记录确认", "Confirm entries"))
        SegmentedControl(
            options = ConfirmPolicy.entries.map { it.label },
            selectedIndex = ConfirmPolicy.entries.indexOf(state.confirmPolicy),
            onSelect = { vm.setConfirm(ConfirmPolicy.entries[it]) },
        )

        state.report?.let { report ->
            KiloCard(spacing = 12.dp) {
                CheckLine(tr("连接", "Connection"), report.reachable)
                CheckLine(tr("工具调用", "Tool calls"), report.tools)
                CheckLine(tr("图片输入", "Image input"), report.vision)
            }
        }
    }

    if (pickPreset) {
        app.kilo.ui.sources.OptionDialog(tr("服务商", "Provider"), AiPresets.all, { it.label }, preset, { pickPreset = false }) {
            vm.setPreset(it)
            pickPreset = false
        }
    }
}

@Composable
private fun CheckLine(label: String, result: CheckResult) {
    val c = KiloTheme.colors
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val (bg, tint, icon) = when (result) {
            CheckResult.Pass -> Triple(c.lime, c.onLime, KiloIcons.Check)
            is CheckResult.Fail -> Triple(c.danger, c.surface, KiloIcons.Close)
            CheckResult.Skipped -> Triple(c.line, c.inkMuted, KiloIcons.Minus)
        }
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(10.dp)).background(bg), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(16.dp), tint = tint)
        }
        Column(Modifier.weight(1f).padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = KiloType.bodyMedium)
            when (result) {
                is CheckResult.Fail -> {
                    Text(result.message, style = KiloType.caption, color = c.inkMuted)
                    app.kilo.ui.components.CopyButton(result.message)
                }
                CheckResult.Skipped -> Text(tr("未检测", "Not checked"), style = KiloType.caption, color = c.inkMuted)
                CheckResult.Pass -> Unit
            }
        }
    }
}
