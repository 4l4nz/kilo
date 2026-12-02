package app.kilo.ui.settings

import app.kilo.ui.sources.ConfirmDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.ai.AiConfig
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.DataResetter
import app.kilo.data.Goal
import app.kilo.data.ProfileRepository
import app.kilo.data.SettingsRepository
import app.kilo.data.UserProfile
import app.kilo.data.localDateOf
import app.kilo.data.today
import app.kilo.domain.NumberText
import app.kilo.domain.Sex
import app.kilo.i18n.LanguageChoice
import app.kilo.i18n.LanguageSettings
import app.kilo.i18n.tr
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.HeroCard
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.KiloSwitch
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.onboarding.title
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

data class SettingsUiState(
    val profile: UserProfile? = null,
    val goal: Goal? = null,
    val daysRecorded: Int = 0,
    val ai: AiConfig = AiConfig(),
    val year: Int = 2026,
    val savePhotos: Boolean = true,
)

class SettingsViewModel(
    profiles: ProfileRepository,
    body: BodyRepository,
    private val settings: SettingsRepository,
    private val resetter: DataResetter,
    private val clock: AppClock,
) : ViewModel() {
    val state: StateFlow<SettingsUiState> = combine(
        profiles.profile,
        profiles.goal,
        body.firstAt,
        settings.aiConfig,
        settings.savePhotos,
    ) { p, g, first, ai, savePhotos ->
        val today = clock.today()
        SettingsUiState(
            profile = p,
            goal = g,
            daysRecorded = first?.let { today.toEpochDays() - clock.localDateOf(it).toEpochDays() + 1 } ?: 0,
            ai = ai,
            year = today.year,
            savePhotos = savePhotos,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun setSavePhotos(enabled: Boolean) {
        viewModelScope.launch { settings.setSavePhotos(enabled) }
    }

    val dailyTip = settings.dailyTip

    fun setDailyTip(enabled: Boolean) {
        viewModelScope.launch { settings.setDailyTip(enabled) }
    }

    fun setWeightUnit(unit: app.kilo.domain.WeightUnit) {
        viewModelScope.launch { settings.setWeightUnit(unit) }
    }

    fun setEnergyUnit(unit: app.kilo.domain.EnergyUnit) {
        viewModelScope.launch { settings.setEnergyUnit(unit) }
    }

    fun clearAll() {
        viewModelScope.launch { resetter.clearAll() }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenAiSettings: () -> Unit, onEditGoal: () -> Unit, onOpenSources: () -> Unit, onOpenImport: () -> Unit = {}, onOpenReminders: () -> Unit = {}, onOpenBackup: () -> Unit = {}, onOpenFeedback: () -> Unit = {}, onOpenAbout: () -> Unit = {}) {
    val vm: SettingsViewModel = koinViewModel()
    val state by vm.state.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    var pickWeightUnit by remember { mutableStateOf(false) }
    val dailyTip by vm.dailyTip.collectAsState(true)
    var pickEnergyUnit by remember { mutableStateOf(false) }
    var pickLanguage by remember { mutableStateOf(false) }
    val language: LanguageSettings = koinInject()
    val c = KiloTheme.colors
    val u = app.kilo.ui.components.LocalUnits.current

    DetailScreen(title = tr("我的", "Me"), onBack = onBack) {
        KiloCard(onClick = onEditGoal, padding = PaddingValues(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(c.hero), contentAlignment = Alignment.Center) {
                    Icon(KiloIcons.User, null, Modifier.size(26.dp), tint = c.lime)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("个人资料", "Profile"), fontSize = 17.sp, style = KiloType.section)
                    state.profile?.let { p ->
                        Text(
                            // Non-breaking spaces (and word joiners inside 已记录) keep each part whole; lines may only break at the dots.
                            tr("${if (p.sex == Sex.MALE) "男" else "女"} · ${state.year - p.birthYear}\u00A0岁 · ${p.heightCm.toInt()}\u00A0cm · 已\u2060记\u2060录\u00A0${state.daysRecorded}\u00A0天", "${if (p.sex == Sex.MALE) "Male" else "Female"} · ${state.year - p.birthYear}\u00A0yrs · ${p.heightCm.toInt()}\u00A0cm · ${state.daysRecorded}\u00A0${if (state.daysRecorded == 1) "day" else "days"}\u00A0logged"),
                            style = KiloType.label,
                            color = c.inkMuted,
                        )
                    }
                }
                Icon(KiloIcons.ChevronRight, null, Modifier.size(18.dp), tint = c.inkMuted)
            }
        }
        state.goal?.let { g ->
            HeroCard(onClick = onEditGoal, padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp), spacing = 0.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GoalStat(g.type.title(), u.weightText(g.targetWeightKg), u.weightLabel, Modifier.weight(1f), highlight = true)
                    GoalStat(tr("每日预算", "Daily budget"), u.energyText(g.budgetKcal), u.energyLabel, Modifier.weight(1f))
                    GoalStat(tr("蛋白质", "Protein"), "${g.proteinG}", "g", Modifier.weight(1f))
                }
            }
        }

        GroupLabel("AI")
        SettingGroup {
            SettingRow(
                title = tr("模型服务", "AI model"),
                icon = KiloIcons.Bot,
                value = if (state.ai.isComplete) app.kilo.ai.AiPresets.match(state.ai).label else tr("未设置", "Not set"),
                showDivider = false,
                onClick = onOpenAiSettings,
            )
            SettingRow(title = tr("记录确认", "Confirm entries"), icon = KiloIcons.ShieldCheck, value = state.ai.confirmPolicy.label, onClick = onOpenAiSettings)
            SettingRow(title = tr("每日一句", "Daily tip"), icon = KiloIcons.Lightbulb, value = null, chevron = false) {
                KiloSwitch(dailyTip, vm::setDailyTip)
            }
        }

        GroupLabel(tr("语言与单位", "Language & units"))
        SettingGroup {
            SettingRow(title = tr("语言", "Language"), icon = KiloIcons.Languages, value = language.choice.label, showDivider = false, onClick = { pickLanguage = true })
            SettingRow(title = tr("体重", "Weight"), icon = KiloIcons.Weight, value = u.weight.label, onClick = { pickWeightUnit = true })
            SettingRow(title = tr("热量", "Energy"), icon = KiloIcons.Flame, value = u.energy.label, onClick = { pickEnergyUnit = true })
        }

        GroupLabel(tr("数据源与提醒", "Data sources & reminders"))
        SettingGroup {
            SettingRow(title = tr("体重秤与数据源", "Scales & data sources"), icon = KiloIcons.Bluetooth, value = null, showDivider = false, onClick = onOpenSources)
            SettingRow(title = tr("提醒", "Reminders"), icon = KiloIcons.Bell, value = null, onClick = onOpenReminders)
        }

        GroupLabel(tr("隐私与数据", "Privacy & data"))
        SettingGroup {
            SettingRow(title = tr("保存识别照片", "Keep recognition photos"), icon = KiloIcons.Image, value = null, showDivider = false, chevron = false) {
                KiloSwitch(state.savePhotos, vm::setSavePhotos)
            }
            SettingRow(title = tr("导出与备份", "Export & backup"), icon = KiloIcons.Archive, value = null, onClick = onOpenBackup)
            SettingRow(title = tr("从 openGym 导入", "Import from openGym"), icon = KiloIcons.FileDown, value = null, onClick = onOpenImport)
            SettingRow(title = tr("清除所有数据", "Clear all data"), icon = KiloIcons.Trash, value = null, titleColor = c.danger, chevron = false, onClick = { confirmClear = true })
        }

        SettingGroup {
            SettingRow(title = tr("关于", "About"), icon = KiloIcons.Layers, value = LocalAppVersion.current.takeIf { it.isNotEmpty() }, showDivider = false, onClick = onOpenAbout)
        }

        if (app.kilo.ui.feedback.LocalFeedbackEnabled.current) {
            GroupLabel(tr("测试版", "Beta"))
            SettingGroup {
                SettingRow(title = tr("问题反馈", "Feedback"), icon = KiloIcons.MessageWarning, value = null, showDivider = false, onClick = onOpenFeedback)
            }
        }
    }

    if (pickWeightUnit) {
        app.kilo.ui.sources.OptionDialog(tr("体重单位", "Weight unit"), app.kilo.domain.WeightUnit.entries, { it.label }, u.weight, { pickWeightUnit = false }) {
            vm.setWeightUnit(it)
            pickWeightUnit = false
        }
    }
    if (pickLanguage) {
        app.kilo.ui.sources.OptionDialog(tr("语言", "Language"), LanguageChoice.entries, { it.label }, language.choice, { pickLanguage = false }) {
            pickLanguage = false
            language.change(it)
        }
    }
    if (pickEnergyUnit) {
        app.kilo.ui.sources.OptionDialog(tr("热量单位", "Energy unit"), app.kilo.domain.EnergyUnit.entries, { it.label }, u.energy, { pickEnergyUnit = false }) {
            vm.setEnergyUnit(it)
            pickEnergyUnit = false
        }
    }
    if (confirmClear) {
        ConfirmDialog(tr("清除所有数据？", "Clear all data?"), tr("清除", "Clear"), danger = true, body = tr("个人资料、目标、体重、饮食、饮水、训练记录和 API Key 都会被删除，无法恢复。", "Your profile, goal, weight, food, water, workouts and API key will all be deleted. This can't be undone."), onDismiss = { confirmClear = false }) {
            confirmClear = false
            vm.clearAll()
        }
    }
}

@Composable
private fun GoalStat(label: String, value: String, unit: String, modifier: Modifier, highlight: Boolean = false) {
    val c = KiloTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = KiloType.caption, color = c.onHeroMuted)
        ValueUnit(value, unit, 20.sp, color = if (highlight) c.lime else c.onHero, unitColor = c.onHeroMuted)
    }
}

/** Each language is named in itself, so it can be found whichever language the app is in. */
private val LanguageChoice.label: String
    get() = when (this) {
        LanguageChoice.SYSTEM -> tr("跟随系统", "System default")
        LanguageChoice.ZH -> "简体中文" // i18n: zh only
        LanguageChoice.EN -> "English"
    }
