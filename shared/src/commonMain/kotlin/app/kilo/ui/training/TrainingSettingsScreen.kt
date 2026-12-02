package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.TrainingSettingsRepository
import app.kilo.domain.NumberText
import app.kilo.domain.training.EffortScale
import app.kilo.domain.training.Equipment
import app.kilo.domain.training.EquipmentGroup
import app.kilo.domain.training.TrainingSettings
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.sources.DialogSurface
import app.kilo.ui.sources.OptionDialog
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

class TrainingSettingsViewModel(private val repo: TrainingSettingsRepository) : ViewModel() {
    val settings = repo.settings

    fun update(change: (TrainingSettings) -> TrainingSettings) {
        viewModelScope.launch { repo.update(change) }
    }
}

private val DEFAULT_REST = listOf(0, 30, 45, 60, 90, 120, 150, 180, 240, 300, -1)

/** Rest timer, effort logging, alerts and the gear you own (openGym Settings → Workout / Equipment). */
@Composable
fun TrainingSettingsScreen(onBack: () -> Unit, onOpenImport: () -> Unit = {}, vm: TrainingSettingsViewModel = koinViewModel()) {
    val s by vm.settings.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    DetailScreen(title = tr("训练设置", "Training settings"), onBack = onBack) {
        GroupLabel(tr("休息", "Rest"))
        SettingGroup {
            SettingRow(tr("默认组间休息", "Default rest between sets"), if (s.defaultRestSec > 0) restText(s.defaultRestSec) else tr("不计时", "No timer"), showDivider = false, onClick = { dialog = "rest" })
            Stepper(tr("休息暂停的间歇", "Rest-pause interval"), s.restPauseSec, { v -> vm.update { it.copy(restPauseSec = v) } }, min = 5, max = 60, step = 5, format = { tr("$it 秒", "$it s") })
        }
        GroupLabel(tr("每组强度", "Effort per set"))
        SegmentedControl(EffortScale.entries.map { it.label.substringBefore(' ') }, EffortScale.entries.indexOf(s.effort), { i -> vm.update { it.copy(effort = EffortScale.entries[i]) } })
        GroupLabel(tr("每组次数预填", "Prefill reps from"))
        SegmentedControl(listOf(tr("按计划", "The plan"), tr("按上次", "Last time")), if (s.startFromLast) 1 else 0, { i -> vm.update { it.copy(startFromLast = i == 1) } })
        GroupLabel(tr("休息结束时", "When rest ends"))
        SettingGroup {
            SwitchRow(tr("震动", "Vibrate"), s.vibrate, { v -> vm.update { it.copy(vibrate = v) } }, showDivider = false)
            SwitchRow(tr("提示音", "Sound"), s.sound, { v -> vm.update { it.copy(sound = v) } })
            SwitchRow(tr("闪烁屏幕", "Flash the screen"), s.flash, { v -> vm.update { it.copy(flash = v) } })
        }
        GroupLabel(tr("计时组", "Timed sets"))
        SettingGroup {
            SwitchRow(tr("到时后继续计时", "Keep timing past the target"), s.keepTimingAfterTarget, { v -> vm.update { it.copy(keepTimingAfterTarget = v) } }, showDivider = false)
        }
        GroupLabel(tr("器械", "Equipment"))
        SettingGroup {
            SettingRow(tr("杠铃片", "Plates"), if (Equipment.ownsPlates(s)) Equipment.inventory(s).joinToString(" ") { kg(it.kg) } + " kg" else tr("标准", "Standard"), showDivider = false, onClick = { dialog = "plates" })
            SettingRow(tr("哑铃", "Dumbbells"), if (s.dumbbells.isEmpty()) tr("未设置", "Not set") else tr("${kg(s.dumbbells.first())}–${kg(s.dumbbells.last())} kg · ${s.dumbbells.size} 对", "${kg(s.dumbbells.first())}–${kg(s.dumbbells.last())} kg · ${s.dumbbells.size} pairs"), onClick = { dialog = "dumbbells" })
            SettingRow(tr("我有的器械", "Equipment I have"), if (s.myEquipment.isEmpty()) tr("全部", "All") else s.myEquipment.joinToString(" ") { it.label }, onClick = { dialog = "equipment" })
        }
        GroupLabel(tr("数据", "Data"))
        SettingGroup {
            SettingRow(tr("从 openGym 导入", "Import from openGym"), null, showDivider = false, onClick = onOpenImport)
        }
    }
    when (dialog) {
        "rest" -> {
            var custom by remember { mutableStateOf(false) }
            if (custom) {
                NumberDialog(tr("默认组间休息", "Default rest between sets"), s.defaultRestSec.toDouble(), tr("秒", "s"), decimal = false, onDismiss = { dialog = null }) { v ->
                    vm.update { it.copy(defaultRestSec = (v ?: 0.0).toInt().coerceIn(0, 900)) }
                    dialog = null
                }
            } else {
                OptionDialog(tr("默认组间休息", "Default rest between sets"), DEFAULT_REST, { if (it == 0) tr("不计时", "No timer") else if (it == -1) tr("自定义", "Custom") else restText(it) }, s.defaultRestSec, { dialog = null }) { v ->
                    if (v == -1) custom = true else { vm.update { it.copy(defaultRestSec = v) }; dialog = null }
                }
            }
        }
        "plates" -> PlatesDialog(s, { dialog = null }) { plates -> vm.update { it.copy(plates = plates) }; dialog = null }
        "dumbbells" -> DumbbellsDialog(s.dumbbells, { dialog = null }) { list -> vm.update { it.copy(dumbbells = list) }; dialog = null }
        "equipment" -> EquipmentDialog(s.myEquipment, { dialog = null }) { set -> vm.update { it.copy(myEquipment = set) }; dialog = null }
    }
}

@Composable
private fun PlatesDialog(s: TrainingSettings, onDismiss: () -> Unit, onSave: (Map<String, Int>) -> Unit) {
    val start = Equipment.PLATE_SIZES.associateWith { size -> Equipment.inventory(s).firstOrNull { it.kg == size }?.pairs ?: 0 }
    var pairs by remember { mutableStateOf(start) }
    DialogSurface(tr("杠铃片（对）", "Plates (pairs)"), onDismiss) {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
            Equipment.PLATE_SIZES.forEach { size ->
                Stepper("${kg(size)} kg", pairs[size] ?: 0, { v -> pairs = pairs + (size to v) }, min = 0, max = 20)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("恢复标准", "Reset to standard"), { onSave(emptyMap()) }, Modifier.weight(1f).height(52.dp))
            PrimaryButton(tr("保存", "Save"), { onSave(pairs.filterValues { it > 0 }.mapKeys { NumberText.oneDecimalTrim(it.key) }) }, Modifier.weight(1f).height(52.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DumbbellsDialog(current: List<Double>, onDismiss: () -> Unit, onSave: (List<Double>) -> Unit) {
    val presets = (1..25).map { it * 2.0 }
    var chosen by remember { mutableStateOf(current.toSet()) }
    var adding by remember { mutableStateOf(false) }
    DialogSurface(tr("哑铃（每只 kg）", "Dumbbells (kg each)"), onDismiss) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (presets + chosen).distinct().sorted().forEach { w ->
                    ChoicePill(kg(w), w in chosen, { chosen = if (w in chosen) chosen - w else chosen + w })
                }
                ChoicePill(tr("其他…", "Other…"), false, { adding = true })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("清空", "Clear"), { onSave(emptyList()) }, Modifier.weight(1f).height(52.dp))
            PrimaryButton(tr("保存", "Save"), { onSave(chosen.filter { it > 0 }.sorted()) }, Modifier.weight(1f).height(52.dp))
        }
    }
    if (adding) {
        NumberDialog(tr("哑铃重量", "Dumbbell weight"), null, "kg", decimal = true, onDismiss = { adding = false }) { v ->
            v?.takeIf { it > 0 && it < 200 }?.let { chosen = chosen + it }
            adding = false
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EquipmentDialog(current: Set<EquipmentGroup>, onDismiss: () -> Unit, onSave: (Set<EquipmentGroup>) -> Unit) {
    var chosen by remember { mutableStateOf(current) }
    DialogSurface(tr("我有的器械", "Equipment I have"), onDismiss) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EquipmentGroup.entries.filter { it != EquipmentGroup.BODYWEIGHT }.forEach { e ->
                ChoicePill(e.label, e in chosen, { chosen = if (e in chosen) chosen - e else chosen + e })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("全部", "All"), { onSave(emptySet()) }, Modifier.weight(1f).height(52.dp))
            PrimaryButton(tr("保存", "Save"), { onSave(chosen) }, Modifier.weight(1f).height(52.dp))
        }
    }
}
