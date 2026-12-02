package app.kilo.ui.settings

import app.kilo.i18n.tr
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.OpenGymImporter
import app.kilo.data.OpenGymOptions
import app.kilo.data.OpenGymPreview
import app.kilo.data.OpenGymResult
import app.kilo.domain.DateText
import app.kilo.domain.training.OpenGymBackup
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import app.kilo.ui.training.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.viewmodel.koinViewModel

sealed interface ImportState {
    data object Idle : ImportState
    data object Working : ImportState
    data class Ready(val preview: OpenGymPreview, val options: OpenGymOptions) : ImportState
    data class Done(val result: OpenGymResult) : ImportState
    data class Failed(val message: String) : ImportState
}

class OpenGymImportViewModel(private val importer: OpenGymImporter) : ViewModel() {
    val state = MutableStateFlow<ImportState>(ImportState.Idle)

    fun read(text: String?) {
        if (text == null) return
        state.value = ImportState.Working
        viewModelScope.launch {
            state.value = runCatching {
                val backup = withContext(Dispatchers.Default) { importer.parse(text) }
                val preview = importer.preview(backup)
                ImportState.Ready(preview, OpenGymOptions(plan = preview.routines > 0 && !preview.planImported, activatePlan = true, settings = true))
            }.getOrElse { e -> ImportState.Failed((e as? OpenGymBackup.NotABackup)?.message ?: tr("读取失败", "Couldn't read the file")) }
        }
    }

    fun setOptions(options: OpenGymOptions) {
        val s = state.value as? ImportState.Ready ?: return
        state.value = s.copy(options = options)
    }

    fun import() {
        val s = state.value as? ImportState.Ready ?: return
        state.value = ImportState.Working
        viewModelScope.launch {
            state.value = runCatching { ImportState.Done(importer.import(s.preview.backup, s.options)) }
                .getOrElse { ImportState.Failed(tr("导入失败：${it.message ?: it::class.simpleName}", "Import failed: ${it.message ?: it::class.simpleName}")) }
        }
    }

    fun reset() {
        state.value = ImportState.Idle
    }
}

/** 从 openGym 导入 (PRD ST-07). */
@Composable
fun OpenGymImportScreen(onBack: () -> Unit, vm: OpenGymImportViewModel = koinViewModel()) {
    val state by vm.state.collectAsState()
    val pick = rememberBackupPicker { vm.read(it) }
    val c = KiloTheme.colors
    DetailScreen(
        title = tr("从 openGym 导入", "Import from openGym"),
        onBack = onBack,
        bottomBar = {
            when (val s = state) {
                is ImportState.Ready -> PrimaryButton(tr("导入", "Import"), { vm.import() }, Modifier.fillMaxWidth(), enabled = s.preview.newWorkouts > 0 || s.options.plan || s.preview.newWeighIns > 0 || s.options.settings)
                is ImportState.Done -> PrimaryButton(tr("完成", "Done"), onBack, Modifier.fillMaxWidth())
                ImportState.Working -> PrimaryButton(tr("请稍候", "Please wait"), {}, Modifier.fillMaxWidth(), enabled = false)
                else -> PrimaryButton(tr("选择备份文件", "Choose a backup file"), pick, Modifier.fillMaxWidth())
            }
        },
    ) {
        when (val s = state) {
            ImportState.Idle, ImportState.Working -> Unit
            is ImportState.Failed -> Text(s.message, style = KiloType.body, color = c.danger)
            is ImportState.Ready -> {
                val p = s.preview
                GroupLabel(tr("备份内容", "In the backup"))
                SettingGroup {
                    SettingRow(tr("训练记录", "Workouts"), tr("新 ${p.newWorkouts} 次", "${p.newWorkouts} new") + if (p.knownWorkouts > 0) tr(" · 已导入 ${p.knownWorkouts} 次", " · ${p.knownWorkouts} already imported") else "", showDivider = false, chevron = false)
                    if (p.firstDay != null && p.lastDay != null) SettingRow(tr("时间范围", "Date range"), "${DateText.monthDay(p.firstDay)} – ${DateText.monthDay(p.lastDay)}", chevron = false)
                    SettingRow(tr("训练日", "Training days"), tr("${p.routines} 个", "${p.routines}") + if (p.planImported) tr(" · 已导入过", " · imported before") else "", chevron = false)
                    SettingRow(tr("自定义动作", "Custom exercises"), tr("${p.customExercises} 个", "${p.customExercises}"), chevron = false)
                    SettingRow(tr("体重记录", "Weigh-ins"), tr("新 ${p.newWeighIns} 条", "${p.newWeighIns} new"), chevron = false)
                    if (p.backup.poundUnit) SettingRow(tr("单位", "Units"), tr("磅 → 公斤", "lb → kg"), chevron = false)
                }
                GroupLabel(tr("导入选项", "Import options"))
                SettingGroup {
                    SwitchRow(tr("导入训练计划", "Import the training plan"), s.options.plan, { vm.setOptions(s.options.copy(plan = it)) }, showDivider = false)
                    if (s.options.plan) SwitchRow(tr("设为当前计划", "Make it the current plan"), s.options.activatePlan, { vm.setOptions(s.options.copy(activatePlan = it)) })
                    SwitchRow(tr("导入训练设置和器械", "Import training settings and equipment"), s.options.settings, { vm.setOptions(s.options.copy(settings = it)) })
                }
                SettingGroup {
                    SettingRow(tr("换一个文件", "Choose another file"), null, showDivider = false, onClick = pick)
                }
            }
            is ImportState.Done -> {
                val r = s.result
                GroupLabel(tr("已导入", "Imported"))
                SettingGroup {
                    SettingRow(tr("训练记录", "Workouts"), tr("${r.workouts} 次", "${r.workouts}"), showDivider = false, chevron = false)
                    SettingRow(tr("训练日", "Training days"), tr("${r.routines} 个", "${r.routines}"), chevron = false)
                    SettingRow(tr("自定义动作", "Custom exercises"), tr("${r.customExercises} 个", "${r.customExercises}"), chevron = false)
                    SettingRow(tr("体重记录", "Weigh-ins"), tr("${r.weighIns} 条", "${r.weighIns}"), chevron = false)
                    if (r.unknownExercises > 0) SettingRow(tr("未识别的动作", "Unrecognized exercises"), tr("${r.unknownExercises} 个", "${r.unknownExercises}"), chevron = false)
                }
            }
        }
    }
}
