package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.compose.ui.draw.shadow
import app.kilo.ui.components.SwipeToDelete
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.ExerciseRepository
import app.kilo.data.ProgramRepository
import app.kilo.data.TrainingSettingsRepository
import app.kilo.domain.DateText
import app.kilo.domain.NumberText
import app.kilo.domain.training.DbLoad
import app.kilo.domain.training.Equipment
import app.kilo.domain.training.Exercise
import app.kilo.domain.training.ExerciseConfig
import app.kilo.domain.training.Intensifier
import app.kilo.domain.training.LoadKind
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.Program
import app.kilo.domain.training.ProgramTemplate
import app.kilo.domain.training.Progression
import app.kilo.domain.training.ProgressionPolicy
import app.kilo.domain.training.Routine
import app.kilo.domain.training.RoutineExercise
import app.kilo.domain.training.ScheduleMode
import app.kilo.domain.training.Slot
import app.kilo.domain.training.TrainingSettings
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.Divider
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.sources.ConfirmDialog
import app.kilo.ui.sources.DialogSurface
import app.kilo.ui.sources.OptionDialog
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import org.koin.compose.viewmodel.koinViewModel

data class ProgramUi(val program: Program?, val exercises: Map<String, Exercise>, val settings: TrainingSettings = TrainingSettings(), val labels: Map<String, String> = emptyMap())

class ProgramViewModel(
    private val programs: ProgramRepository,
    exercises: ExerciseRepository,
    private val trainingSettings: TrainingSettingsRepository,
) : ViewModel() {
    val state: StateFlow<ProgramUi> = combine(programs.active, exercises.all, trainingSettings.settings, exercises.labels) { p, all, s, labels -> ProgramUi(p, all.associateBy { it.id }, s, labels) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProgramUi(null, emptyMap()))

    private fun io(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    fun rename(p: Program, name: String) = io { programs.rename(p, name) }
    fun setMode(p: Program, mode: ScheduleMode) = io { programs.setMode(p, mode) }
    fun setPerWeek(p: Program, n: Int) = io { programs.setPerWeek(p, n) }
    fun setDay(p: Program, weekday: Int, routineId: Long?) = io { programs.setDay(p.id, weekday, routineId) }
    fun addRoutine(p: Program) = io { programs.addRoutine(p, tr("训练日 ${p.routines.size + 1}", "Day ${p.routines.size + 1}")) }
    fun moveRoutine(p: Program, id: Long, up: Boolean) = io { programs.moveRoutine(p, id, up) }
    fun deleteProgram(p: Program, onDone: () -> Unit) = io { programs.deleteProgram(p.id); onDone() }
    fun useTemplate(t: ProgramTemplate, onDone: () -> Unit) = io { programs.createFromTemplate(t); onDone() }
    fun updateRoutine(r: Routine, name: String, focus: String) = io { programs.updateRoutine(r, name, focus) }
    fun setRoutineProgression(id: Long, p: ProgressionPolicy) = io { programs.setRoutineProgression(id, p) }
    fun setRoutineDeload(id: Long, on: Boolean) = io { programs.setRoutineDeload(id, on) }
    fun duplicateRoutine(id: Long) = io { programs.duplicateRoutine(id) }
    fun deleteRoutine(id: Long, onDone: () -> Unit) = io { programs.deleteRoutine(id); onDone() }
    fun updateExercise(item: RoutineExercise) = io { programs.updateExercise(item) }
    fun deleteExercise(id: Long) = io { programs.deleteExercise(id) }
    fun moveExercise(routineId: Long, id: Long, up: Boolean) = io { programs.moveExercise(routineId, id, up) }
    fun reorderExercise(routineId: Long, from: Int, to: Int) = io { programs.reorderExercise(routineId, from, to) }
    fun pairWithNext(routineId: Long, id: Long) = io { programs.pairWithNext(routineId, id) }
    fun unpair(routineId: Long, id: Long) = io { programs.unpair(routineId, id) }
    fun setSupersetMeta(routineId: Long, group: String, name: String, rest: Int) = io { programs.setSupersetMeta(routineId, group, name, rest) }
    fun updateSettings(change: (TrainingSettings) -> TrainingSettings) = io { trainingSettings.update(change) }
}

@Composable
fun ProgramScreen(onBack: () -> Unit, onOpenRoutine: (Long) -> Unit, onChangeTemplate: () -> Unit, vm: ProgramViewModel = koinViewModel()) {
    val ui by vm.state.collectAsState()
    val p = ui.program
    var renaming by remember { mutableStateOf(false) }
    var dayPick by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletingRoutine by remember { mutableStateOf<app.kilo.domain.training.Routine?>(null) }
    DetailScreen(title = tr("训练计划", "Training plan"), onBack = onBack) {
        if (p == null) {
            TemplateChooser(onPick = { vm.useTemplate(it) {} }, onBlank = onChangeTemplate)
            return@DetailScreen
        }
        SettingGroup {
            SettingRow(tr("名称", "Name"), p.name, showDivider = false, onClick = { renaming = true })
        }
        SegmentedControl(ScheduleMode.entries.map { it.label }, ScheduleMode.entries.indexOf(p.mode), { vm.setMode(p, ScheduleMode.entries[it]) })
        if (p.mode == ScheduleMode.ROTATION) {
            SettingGroup {
                Stepper(tr("每周次数", "Days per week"), p.perWeek, { vm.setPerWeek(p, it) }, min = 1, max = 7)
            }
        } else {
            SettingGroup {
                (1..7).forEach { weekday ->
                    SettingRow(
                        DateText.weekday(DayOfWeek(weekday)),
                        p.routine(p.days[weekday])?.name ?: tr("休息", "Rest"),
                        showDivider = weekday > 1,
                        onClick = { dayPick = weekday },
                    )
                }
            }
        }
        GroupLabel(tr("训练日", "Training days"))
        SettingGroup {
            p.routines.forEachIndexed { i, r ->
                androidx.compose.runtime.key(r.id) {
                if (i > 0) Divider()
                SwipeToDelete(onDelete = { deletingRoutine = r }, confirm = true) {
                Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpenRoutine(r.id) }) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(listOf(r.name, r.focus).filter { it.isNotBlank() }.joinToString(" · "), style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(tr("${r.exercises.size} 个动作", "${r.exercises.size} exercises"), tr("${r.workingSets} 组", "${r.workingSets} sets"), tr("减载", "Deload").takeIf { r.deload }).joinToString(" · "),
                                style = KiloType.caption, color = KiloTheme.colors.inkMuted,
                            )
                        }
                        if (p.mode == ScheduleMode.ROTATION && p.routines.size > 1) {
                            if (i > 0) CircleIconButton(KiloIcons.ArrowUp, tr("上移", "Move up"), { vm.moveRoutine(p, r.id, true) }, size = 36.dp, iconSize = 16.dp, container = KiloTheme.colors.surface)
                            if (i < p.routines.lastIndex) CircleIconButton(KiloIcons.ArrowDown, tr("下移", "Move down"), { vm.moveRoutine(p, r.id, false) }, size = 36.dp, iconSize = 16.dp, container = KiloTheme.colors.surface)
                        }
                        Icon(KiloIcons.ChevronRight, null, Modifier.size(16.dp), tint = KiloTheme.colors.inkMuted)
                    }
                }
                }
                }
            }
            SettingRow(tr("添加训练日", "Add a training day"), null, showDivider = p.routines.isNotEmpty(), onClick = { vm.addRoutine(p) })
        }
        Spacer(Modifier.height(4.dp))
        SettingGroup {
            SettingRow(tr("换一个计划", "Switch plans"), null, showDivider = false, onClick = onChangeTemplate)
            SettingRow(tr("删除计划", "Delete plan"), null, titleColor = KiloTheme.colors.danger, chevron = false, onClick = { confirmDelete = true })
        }
    }
    if (p != null && renaming) {
        var text by remember { mutableStateOf(p.name) }
        DialogSurface(tr("计划名称", "Plan name"), { renaming = false }) {
            TextFieldCard(tr("名称", "Name"), text, { text = it }, container = KiloTheme.colors.background)
            PrimaryButton(tr("保存", "Save"), { vm.rename(p, text); renaming = false }, Modifier.fillMaxWidth())
        }
    }
    if (p != null) {
        dayPick?.let { weekday ->
            val options: List<Routine?> = listOf<Routine?>(null) + p.routines
            OptionDialog(DateText.weekday(DayOfWeek(weekday)), options, { it?.name ?: tr("休息", "Rest") }, p.routine(p.days[weekday]), { dayPick = null }) {
                vm.setDay(p, weekday, it?.id)
                dayPick = null
            }
        }
        if (confirmDelete) ConfirmDialog(tr("删除「${p.name}」？", "Delete “${p.name}”?"), tr("删除", "Delete"), danger = true, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.deleteProgram(p, onBack)
        }
        deletingRoutine?.let { r ->
            ConfirmDialog(tr("删除「${r.name}」？", "Delete “${r.name}”?"), tr("删除", "Delete"), danger = true, onDismiss = { deletingRoutine = null }) {
                deletingRoutine = null
                vm.deleteRoutine(r.id) {}
            }
        }
    }
}

@Composable
fun TemplatePickerScreen(onBack: () -> Unit, vm: ProgramViewModel = koinViewModel(), training: TrainingViewModel = koinViewModel()) {
    DetailScreen(title = tr("选择训练计划", "Choose a training plan"), onBack = onBack) {
        TemplateChooser(onPick = { vm.useTemplate(it, onBack) }, onBlank = { training.createBlank(onBack) }, showTitle = false)
    }
}

private enum class SlotAction(val label: String) {
    UP(tr("上移", "Move up")), DOWN(tr("下移", "Move down")), PAIR(tr("与下一个组成超级组", "Superset with the next one")), UNPAIR(tr("取消超级组", "Remove superset")), REPLACE(tr("替换动作", "Replace exercise")), DELETE(tr("删除", "Delete")),
}

@Composable
fun RoutineScreen(
    routineId: Long,
    onBack: () -> Unit,
    onAddExercise: (Long) -> Unit,
    onOpenConfig: (Long) -> Unit,
    onReplace: (Long, String) -> Unit,
    vm: ProgramViewModel = koinViewModel(),
) {
    val ui by vm.state.collectAsState()
    val routine = ui.program?.routines?.firstOrNull { it.id == routineId }
    var editingName by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<RoutineExercise?>(null) }
    var pickingRule by remember { mutableStateOf(false) }
    var groupEdit by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val c = KiloTheme.colors
    DetailScreen(
        title = routine?.name ?: tr("训练日", "Training day"),
        onBack = onBack,
        trailing = { CircleIconButton(KiloIcons.Pencil, tr("编辑名称", "Edit name"), { editingName = true }, container = c.background) },
        bottomBar = { PrimaryButton(tr("添加动作", "Add exercise"), { onAddExercise(routineId) }, Modifier.fillMaxWidth(), leading = KiloIcons.Plus) },
    ) {
        if (routine == null) return@DetailScreen
        if (routine.focus.isNotBlank()) Text(routine.focus, Modifier.padding(start = 4.dp), style = KiloType.label, color = c.inkMuted)
        if (routine.exercises.isNotEmpty()) {
            // Drag the handle to reorder; the list moves locally first so the row does not snap back.
            var order by remember(routine.exercises) { mutableStateOf(routine.exercises) }
            val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
            SettingGroup {
                sh.calvin.reorderable.ReorderableColumn(
                    list = order,
                    onSettle = { from, to ->
                        order = order.toMutableList().apply { add(to, removeAt(from)) }
                        vm.reorderExercise(routine.id, from, to)
                    },
                    onMove = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick) },
                ) { i, item, dragging ->
                    androidx.compose.runtime.key(item.id) {
                    val ex = ui.exercises[item.exerciseId]
                    val group = item.config.superset
                    val groupStart = group != null && order.getOrNull(i - 1)?.config?.superset != group
                    Column(Modifier.fillMaxWidth().then(if (dragging) Modifier.shadow(8.dp, RoundedCornerShape(16.dp)).background(c.surface, RoundedCornerShape(16.dp)) else Modifier)) {
                    if (i > 0 && !dragging) Divider()
                    if (groupStart) {
                        val name = item.config.supersetName ?: tr("超级组", "Superset")
                        val rest = item.config.supersetRest
                        Row(
                            Modifier.fillMaxWidth().clickable { groupEdit = group }.padding(top = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Tag(name, container = c.limeSoft, content = c.ink)
                            Spacer(Modifier.width(8.dp))
                            Text(rest?.let { tr("组后休息 ${restText(it)}", "Rest after round ${restText(it)}") } ?: "", style = KiloType.caption, color = c.inkMuted)
                        }
                    }
                    SwipeToDelete(onDelete = { vm.deleteExercise(item.id) }, enabled = !dragging) {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpenConfig(item.id) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (group != null) {
                            Box(Modifier.width(3.dp).height(36.dp).clip(RoundedCornerShape(2.dp)).background(c.lime))
                            Spacer(Modifier.width(10.dp))
                        }
                        ExerciseThumb(item.exerciseId, ex?.bodyPart, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(ex?.name ?: item.exerciseId, style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(SlotText.line(Slot.of(item, ex, routine), ui.settings.defaultRestSec), style = KiloType.caption, color = c.inkMuted)
                        }
                        CircleIconButton(KiloIcons.More, tr("更多", "More"), { menuFor = item }, size = 36.dp, iconSize = 18.dp)
                        if (order.size > 1) {
                            Box(
                                Modifier.size(36.dp).draggableHandle(
                                    onDragStarted = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate) },
                                    onDragStopped = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureEnd) },
                                ),
                                contentAlignment = Alignment.Center,
                            ) { Icon(KiloIcons.GripVertical, tr("拖动排序", "Drag to reorder"), Modifier.size(18.dp), tint = c.inkMuted) }
                        }
                    }
                    }
                    }
                    }
                }
            }
        }
        SettingGroup {
            SettingRow(tr("默认渐进规则", "Default progression"), routine.progression.label, showDivider = false, onClick = { pickingRule = true })
            SwitchRow(tr("减载日", "Deload day"), routine.deload, { vm.setRoutineDeload(routine.id, it) })
        }
        SettingGroup {
            SettingRow(tr("复制这个训练日", "Duplicate this training day"), null, showDivider = false, onClick = { vm.duplicateRoutine(routine.id) })
            SettingRow(tr("删除这个训练日", "Delete this training day"), null, titleColor = c.danger, chevron = false, onClick = { confirmDelete = true })
        }
    }
    if (routine == null) return
    if (editingName) {
        var name by remember { mutableStateOf(routine.name) }
        var focus by remember { mutableStateOf(routine.focus) }
        DialogSurface(tr("训练日", "Training day"), { editingName = false }) {
            TextFieldCard(tr("名称", "Name"), name, { name = it }, container = c.background)
            TextFieldCard(tr("训练部位", "Focus"), focus, { focus = it }, container = c.background)
            PrimaryButton(tr("保存", "Save"), { vm.updateRoutine(routine, name, focus); editingName = false }, Modifier.fillMaxWidth())
        }
    }
    if (pickingRule) {
        OptionDialog(tr("默认渐进规则", "Default progression"), ProgressionPolicy.forMode(LogMode.REPS), { it.label }, routine.progression, { pickingRule = false }) {
            vm.setRoutineProgression(routine.id, it)
            pickingRule = false
        }
    }
    menuFor?.let { item ->
        val i = routine.exercises.indexOfFirst { it.id == item.id }
        val actions = buildList {
            if (i > 0) add(SlotAction.UP)
            if (i < routine.exercises.lastIndex) add(SlotAction.DOWN)
            if (i < routine.exercises.lastIndex) add(SlotAction.PAIR)
            if (item.config.superset != null) add(SlotAction.UNPAIR)
            add(SlotAction.REPLACE)
            add(SlotAction.DELETE)
        }
        OptionDialog(ui.exercises[item.exerciseId]?.name ?: "", actions, { it.label }, null, { menuFor = null }) { a ->
            menuFor = null
            when (a) {
                SlotAction.UP -> vm.moveExercise(routineId, item.id, true)
                SlotAction.DOWN -> vm.moveExercise(routineId, item.id, false)
                SlotAction.PAIR -> vm.pairWithNext(routineId, item.id)
                SlotAction.UNPAIR -> vm.unpair(routineId, item.id)
                SlotAction.REPLACE -> onReplace(item.id, item.exerciseId)
                SlotAction.DELETE -> vm.deleteExercise(item.id)
            }
        }
    }
    groupEdit?.let { group ->
        val first = routine.exercises.firstOrNull { it.config.superset == group }
        var name by remember(group) { mutableStateOf(first?.config?.supersetName.orEmpty()) }
        var rest by remember(group) { mutableStateOf(first?.config?.supersetRest ?: 0) }
        var pickRest by remember(group) { mutableStateOf(false) }
        DialogSurface(tr("超级组", "Superset"), { groupEdit = null }) {
            TextFieldCard(tr("名称", "Name"), name, { name = it }, container = c.background)
            SettingGroup {
                SettingRow(tr("组后休息", "Rest after round"), restChoiceText(rest, ui.settings.defaultRestSec), showDivider = false, onClick = { pickRest = true })
            }
            PrimaryButton(tr("保存", "Save"), { vm.setSupersetMeta(routineId, group, name, rest); groupEdit = null }, Modifier.fillMaxWidth())
        }
        if (pickRest) RestPicker(tr("组后休息", "Rest after round"), rest, ui.settings.defaultRestSec, { pickRest = false }) { rest = it; pickRest = false }
    }
    if (confirmDelete) ConfirmDialog(tr("删除「${routine.name}」？", "Delete “${routine.name}”?"), tr("删除", "Delete"), danger = true, onDismiss = { confirmDelete = false }) {
        confirmDelete = false
        vm.deleteRoutine(routine.id, onBack)
    }
}

private fun RoutineExercise.cfg(f: (ExerciseConfig) -> ExerciseConfig) = copy(config = f(config))

/** One planned exercise's settings, a page of its own (openGym ExConfig). */
@Composable
fun ExerciseConfigScreen(itemId: Long, onBack: () -> Unit, onReplace: (Long, String) -> Unit, onOpenDetail: (String) -> Unit = {}, vm: ProgramViewModel = koinViewModel()) {
    val ui by vm.state.collectAsState()
    val routine = ui.program?.routines?.firstOrNull { r -> r.exercises.any { it.id == itemId } }
    val item = routine?.exercises?.firstOrNull { it.id == itemId }
    if (routine == null || item == null) {
        DetailScreen(title = tr("动作设置", "Exercise settings"), onBack = onBack) {}
        return
    }
    val ex = ui.exercises[item.exerciseId]
    val settings = ui.settings
    var d by remember(itemId) { mutableStateOf(item) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val c = KiloTheme.colors
    val cardio = ex?.recordType?.mode == LogMode.CARDIO
    val slot = Slot.of(d, ex, routine)
    val mode = slot.mode
    val bw = slot.bodyweight
    val perSide = d.config.perSide
    val pyramid = mode == LogMode.REPS && d.config.isPyramid
    val restPause = d.config.intensifier?.type == Intensifier.Type.RESTPAUSE
    val active = slot.policy
    val stride = if (perSide && mode == LogMode.REPS) 2 else 1
    val ranged = mode == LogMode.REPS && ProgressionPolicy.climbsRange(active)
    val triple = mode == LogMode.REPS && active == ProgressionPolicy.TRIPLE

    val options = ProgressionPolicy.forMode(mode).filter { it != ProgressionPolicy.TRIPLE || !bw || (d.weightKg ?: 0.0) > 0 || d.progression == ProgressionPolicy.TRIPLE }

    fun save() {
        var out = d.copy(sets = d.sets.coerceAtLeast(1))
        if (mode == LogMode.REPS && !out.failure) {
            var top = (out.repsMax ?: out.repsMin ?: 10).coerceAtLeast(1)
            if (perSide) top = ((top + 1) / 2) * 2
            out = if (ranged) {
                val r = Progression.normalizeRepRange(top, out.repsMin, stride)
                out.copy(repsMax = r.reps, repsMin = r.repsMin)
            } else {
                out.copy(repsMax = top, repsMin = null)
            }
        }
        val cfg = out.config
        val list = if (pyramid) cfg.pyramid.orEmpty().take(ExerciseConfig.MAX_PYRAMID_SETS) else null
        out = out.copy(
            sets = list?.size ?: out.sets,
            warmups = if (restPause || cardio) 0 else out.warmups,
            config = cfg.copy(
                mode = cfg.mode?.takeIf { !cardio },
                pyramid = list?.ifEmpty { null },
                pyramidRest = if (list != null) cfg.pyramidRest?.take(list.size)?.takeIf { r -> r.any { it > 0 } } else null,
                pyramidWeight = if (list != null && !bw) cfg.pyramidWeight?.take(list.size)?.takeIf { w -> w.any { it > 0 } } else null,
                setsMax = cfg.setsMax?.takeIf { triple && !pyramid && it > out.sets },
                repsCeiling = cfg.repsCeiling?.takeIf { bw && (out.weightKg ?: 0.0) <= 0 && it > 0 }?.coerceAtLeast(out.repsMax ?: 0),
                intensifier = cfg.intensifier?.takeIf { mode == LogMode.REPS && !pyramid },
                backoff = cfg.backoff && mode == LogMode.REPS && !pyramid && !restPause && !slot.assisted,
                deloadFactor = cfg.deloadFactor?.takeIf { it != Progression.DELOAD_FACTOR },
                dbLoad = cfg.dbLoad?.takeIf { Equipment.isBell(ex) && !bw && mode == LogMode.REPS },
                lastToFailure = cfg.lastToFailure && !pyramid && !out.failure,
                note = cfg.note?.trim()?.take(500)?.ifEmpty { null },
            ),
        )
        vm.updateExercise(out)
        onBack()
    }

    DetailScreen(
        title = ex?.name ?: item.exerciseId,
        onBack = onBack,
        bottomBar = { PrimaryButton(tr("保存", "Save"), { save() }, Modifier.fillMaxWidth()) },
    ) {
        if (ex != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOfNotNull(ex.target.ifBlank { ex.bodyPart }, ex.equipment).forEach { Tag(ui.labels[it] ?: it, container = c.surface) }
            }
        }
        if (!cardio) {
            SegmentedControl(listOf(tr("次数", "Reps"), tr("时长", "Time")), if (mode == LogMode.TIME) 1 else 0, { i ->
                d = if (i == 1) d.copy(repsMin = slot.sec ?: Slot.DEFAULT_SEC, repsMax = null, failure = false).cfg { it.copy(mode = LogMode.TIME, intensifier = null, pyramid = null) }
                else d.copy(repsMin = null, repsMax = 10).cfg { it.copy(mode = LogMode.REPS) }
            })
        }
        SettingGroup {
            when (mode) {
                LogMode.CARDIO -> {
                    Stepper(tr("间歇组数", "Intervals"), d.sets, { d = d.copy(sets = it) }, min = 1, max = 20)
                    Stepper(tr("分钟", "Minutes"), d.repsMin ?: Slot.DEFAULT_MINUTES, { d = d.copy(repsMin = it) }, min = 1, max = 300)
                    SettingRow(tr("速度", "Speed"), "${NumberText.oneDecimalTrim(d.config.speedKmh ?: Slot.DEFAULT_SPEED)} km/h", onClick = { dialog = "speed" })
                }
                LogMode.TIME -> {
                    Stepper(tr("组数", "Sets"), d.sets, { d = d.copy(sets = it) }, min = 1, max = 20)
                    Stepper(tr("秒", "Seconds"), d.repsMin ?: Slot.DEFAULT_SEC, { d = d.copy(repsMin = it) }, min = 5, max = 900, step = 5)
                    if (!bw) SettingRow(tr("重量", "Weight"), d.weightKg?.let { "${kg(it)} kg" } ?: "—", onClick = { dialog = "weight" })
                }
                LogMode.REPS -> {
                    if (!pyramid && !restPause) Stepper(if (triple) tr("组数下限", "Min sets") else tr("组数", "Sets"), d.sets, { d = d.copy(sets = it) }, min = 1, max = 12)
                    if (triple && !pyramid) Stepper(tr("组数上限", "Max sets"), d.config.setsMax ?: (d.sets + 2), { v -> d = d.cfg { it.copy(setsMax = v) } }, min = d.sets, max = Progression.MAX_TRIPLE_SETS)
                    if (!pyramid) SwitchRow(tr("每组力竭", "Every set to failure"), d.failure, { d = d.copy(failure = it) })
                    if (!pyramid && !d.failure) {
                        if (ranged) {
                            val r = Progression.normalizeRepRange(d.repsMax ?: 10, d.repsMin, stride)
                            Stepper(tr("次数下限", "Min reps"), d.repsMin ?: r.repsMin, { d = d.copy(repsMin = it) }, min = stride, max = 100, step = stride)
                            Stepper(tr("次数上限", "Max reps"), d.repsMax ?: r.reps, { d = d.copy(repsMax = it) }, min = stride, max = 100, step = stride)
                        } else {
                            Stepper(tr("次数", "Reps"), d.repsMax ?: d.repsMin ?: 10, { d = d.copy(repsMax = it, repsMin = null) }, min = stride, max = 100, step = stride)
                        }
                    }
                    if (!pyramid) {
                        SettingRow(if (bw) tr("负重", "Added weight") else tr("重量", "Weight"), d.weightKg?.takeIf { it > 0 }?.let { (if (bw) "+" else "") + "${kg(it)} kg" } ?: if (bw) tr("无", "None") else tr("按上次", "Same as last time"), onClick = { dialog = "weight" })
                    }
                    if (bw && (d.weightKg ?: 0.0) <= 0 && !d.failure) {
                        Stepper(tr("次数上限", "Rep cap"), d.config.repsCeiling ?: 0, { v -> d = d.cfg { it.copy(repsCeiling = v.takeIf { x -> x > 0 }) } }, min = 0, max = 100, format = { if (it == 0) tr("不设", "None") else "$it" })
                    }
                }
            }
            if (!cardio && !restPause) Stepper(tr("热身组", "Warm-up sets"), d.warmups, { d = d.copy(warmups = it) }, min = 0, max = 5)
        }

        if (pyramid) PyramidEditor(d, bw, stride, settings.defaultRestSec) { d = it }

        SettingGroup {
            SettingRow(tr("组间休息", "Rest between sets"), restChoiceText(d.restSec, settings.defaultRestSec), showDivider = false, onClick = { dialog = "rest" })
            if (d.warmups > 0) SettingRow(tr("热身组间休息", "Warm-up rest"), d.config.warmupRestSec?.let { restText(it) } ?: tr("同组间休息", "Same as sets"), onClick = { dialog = "warmupRest" })
        }

        if (!cardio) {
            SettingGroup {
                SwitchRow(tr("徒手动作", "Bodyweight exercise"), bw, { on -> d = d.copy(weightKg = if (on) null else d.weightKg).cfg { it.copy(bodyweight = on) } }, showDivider = false)
                SwitchRow(tr("每侧", "Per side"), perSide, { on ->
                    d = if (on && mode == LogMode.REPS) d.copy(repsMax = d.repsMax?.let { ((it + 1) / 2) * 2 }).cfg { it.copy(perSide = true) } else d.cfg { it.copy(perSide = on) }
                })
                if (!pyramid && !d.failure) SwitchRow(tr("最后一组做到力竭", "Last set to failure"), d.config.lastToFailure, { on -> d = d.cfg { it.copy(lastToFailure = on) } })
                if (mode == LogMode.REPS) {
                    SwitchRow(tr("金字塔组", "Pyramid sets"), pyramid, { on ->
                        d = if (on) d.cfg { it.copy(pyramid = List(d.sets.coerceIn(1, ExerciseConfig.MAX_PYRAMID_SETS)) { d.repsMax ?: 10 }, intensifier = null) }
                        else d.copy(sets = d.config.pyramid?.size ?: d.sets, repsMax = d.config.pyramid?.firstOrNull { it > 0 } ?: d.repsMax).cfg { it.copy(pyramid = null, pyramidRest = null, pyramidWeight = null) }
                    })
                }
            }
        }

        if (mode == LogMode.REPS && !pyramid) {
            GroupLabel(tr("强化技巧", "Intensity techniques"))
            val kinds = listOf<Intensifier.Type?>(null, Intensifier.Type.DROPSET, Intensifier.Type.RESTPAUSE)
            SegmentedControl(listOf(tr("无", "None"), tr("递减组", "Drop sets"), tr("休息暂停", "Rest-pause")), kinds.indexOf(d.config.intensifier?.type), { i ->
                val type = kinds[i]
                d = d.cfg { cfg ->
                    cfg.copy(
                        intensifier = when (type) {
                            null -> null
                            Intensifier.Type.DROPSET -> Intensifier(type, count = cfg.intensifier?.count ?: 1, pct = cfg.intensifier?.pct ?: 20)
                            Intensifier.Type.RESTPAUSE -> Intensifier(type, totalReps = cfg.intensifier?.totalReps ?: d.repsMax ?: 8, restSec = cfg.intensifier?.restSec ?: settings.restPauseSec)
                        },
                    )
                }
            })
            d.config.intensifier?.let { iz ->
                SettingGroup {
                    if (iz.type == Intensifier.Type.DROPSET) {
                        Stepper(tr("递减次数", "Drops"), iz.count, { v -> d = d.cfg { it.copy(intensifier = iz.copy(count = v)) } }, min = 1, max = 5)
                        Stepper(tr("每次减重", "Weight off each drop"), iz.pct, { v -> d = d.cfg { it.copy(intensifier = iz.copy(pct = v)) } }, min = 5, max = 50, step = 5, format = { "$it%" })
                    } else {
                        Stepper(tr("暂停后总次数", "Total reps after pauses"), iz.totalReps, { v -> d = d.cfg { it.copy(intensifier = iz.copy(totalReps = v)) } }, min = 1, max = 40)
                        Stepper(tr("暂停休息", "Pause rest"), iz.restSec, { v -> d = d.cfg { it.copy(intensifier = iz.copy(restSec = v)) } }, min = 5, max = 60, step = 5, format = { tr("$it 秒", "$it s") })
                    }
                }
            }
        }

        if (Equipment.isBell(ex) && !bw && mode == LogMode.REPS) {
            GroupLabel(tr("重量表示", "Weight means"))
            val opts = listOf<DbLoad?>(null, DbLoad.EACH, DbLoad.TOTAL)
            SegmentedControl(listOf(tr("按输入", "As entered"), tr("每只", "Each dumbbell"), tr("两只合计", "Both combined")), opts.indexOf(d.config.dbLoad), { i -> d = d.cfg { it.copy(dbLoad = opts[i]) } })
        }

        if (mode == LogMode.REPS && ex != null) {
            val kind = Equipment.loadKind(settings, ex, bw)
            GroupLabel(tr("配片", "Plates"))
            SettingGroup {
                SettingRow(tr("配片方式", "Plate loading"), kind.label, showDivider = false, onClick = { dialog = "loadKind" })
                if (kind != LoadKind.NONE) {
                    val base = Equipment.baseWeight(settings, ex)
                    SettingRow(if (Equipment.usesBar(ex)) tr("杠铃杆", "Bar") else tr("器械自重", "Machine weight"), if (base > 0) "${kg(base)} kg" else tr("无", "None"), onClick = { dialog = "bar" })
                }
            }
        }

        if (!pyramid && !d.failure && options.size >= 2) {
            GroupLabel(tr("渐进", "Progression"))
            SettingGroup {
                SettingRow(tr("规则", "Rule"), if (d.progression == ProgressionPolicy.ROUTINE) tr("跟随训练日（${routine.progression.label}）", "Follow the training day (${routine.progression.label})") else d.progression.label, showDivider = false, onClick = { dialog = "policy" })
                if (active != ProgressionPolicy.OFF || d.config.backoff) {
                    SettingRow(tr("步长", "Increment"), if (mode == LogMode.TIME) tr("${slot.inc.toInt()} 秒", "${slot.inc.toInt()} s") else "${kg(slot.inc)} kg", onClick = { dialog = "inc" })
                }
                val epley = mode == LogMode.REPS && !bw && (active == ProgressionPolicy.LINEAR || ProgressionPolicy.climbsRange(active))
                if (epley) {
                    Stepper(tr("减载到 1RM", "Deload (% 1RM)"), ((d.config.deloadFactor ?: Progression.DELOAD_FACTOR) * 100).toInt(), { v -> d = d.cfg { it.copy(deloadFactor = v / 100.0) } }, min = 50, max = 95, step = 5, format = { "$it%" })
                }
                if (mode == LogMode.REPS && !restPause && !slot.assisted) {
                    SwitchRow(tr("逐组减重", "Back-off sets"), d.config.backoff, { on -> d = d.cfg { it.copy(backoff = on) } })
                }
            }
        }

        TextFieldCard(tr("备注", "Note"), d.config.note.orEmpty(), { v -> d = d.cfg { it.copy(note = v) } }, singleLine = false)

        SettingGroup {
            SettingRow(tr("动作详情", "Exercise details"), null, showDivider = false, onClick = { onOpenDetail(item.exerciseId) })
            SettingRow(tr("替换动作", "Replace exercise"), null, onClick = { onReplace(item.id, item.exerciseId) })
            SettingRow(tr("从训练日删除", "Remove from the training day"), null, titleColor = c.danger, chevron = false, onClick = { confirmDelete = true })
        }
    }

    when (dialog) {
        "speed" -> NumberDialog(tr("速度", "Speed"), d.config.speedKmh ?: Slot.DEFAULT_SPEED, "km/h", decimal = true, onDismiss = { dialog = null }) { v -> d = d.cfg { it.copy(speedKmh = v?.coerceIn(0.0, 40.0)) }; dialog = null }
        "weight" -> NumberDialog(if (bw) tr("负重", "Added weight") else tr("重量", "Weight"), d.weightKg, "kg", decimal = true, onDismiss = { dialog = null }) { v -> d = d.copy(weightKg = v?.takeIf { it > 0 }); dialog = null }
        "rest" -> RestPicker(tr("组间休息", "Rest between sets"), d.restSec, settings.defaultRestSec, { dialog = null }) { v -> d = d.copy(restSec = v); dialog = null }
        "warmupRest" -> RestPicker(tr("热身组间休息", "Warm-up rest"), d.config.warmupRestSec ?: 0, d.restSec.takeIf { it > 0 } ?: settings.defaultRestSec, { dialog = null }) { v -> d = d.cfg { it.copy(warmupRestSec = v.takeIf { x -> x > 0 }) }; dialog = null }
        "inc" -> NumberDialog(tr("步长", "Increment"), slot.inc, if (mode == LogMode.TIME) tr("秒", "s") else "kg", decimal = mode != LogMode.TIME, onDismiss = { dialog = null }) { v -> d = d.cfg { it.copy(inc = v?.takeIf { x -> x > 0 }) }; dialog = null }
        "policy" -> {
            val list = listOf(ProgressionPolicy.ROUTINE) + options
            OptionDialog(tr("渐进规则", "Progression rule"), list, { if (it == ProgressionPolicy.ROUTINE) tr("跟随训练日（${routine.progression.label}）", "Follow the training day (${routine.progression.label})") else it.label }, d.progression, { dialog = null }) { p ->
                d = d.copy(progression = p)
                val picked = Slot.policyOf(p, routine.progression, mode, pyramid, d.failure)
                if (picked == ProgressionPolicy.TRIPLE && d.config.setsMax == null) d = d.cfg { it.copy(setsMax = (d.sets + 2).coerceAtMost(Progression.MAX_TRIPLE_SETS)) }
                if (picked == ProgressionPolicy.GREYSKULL && !d.config.lastToFailure) d = d.cfg { it.copy(lastToFailure = true) }
                if (ProgressionPolicy.climbsRange(picked) && d.repsMin == null) {
                    val r = Progression.normalizeRepRange(d.repsMax ?: 10, null, stride)
                    d = d.copy(repsMin = r.repsMin, repsMax = r.reps)
                }
                dialog = null
            }
        }
        "loadKind" -> {
            val kinds = listOf<LoadKind?>(null) + LoadKind.entries
            val auto = Equipment.loadKind(settings.copy(loadKinds = settings.loadKinds - (ex?.id ?: "")), ex, bw)
            OptionDialog(tr("配片方式", "Plate loading"), kinds, { it?.label ?: tr("跟随器械（${auto.label}）", "Follow the equipment (${auto.label})") }, settings.loadKinds[ex?.id], { dialog = null }) { k ->
                ex?.let { e -> vm.updateSettings { s -> s.copy(loadKinds = if (k == null) s.loadKinds - e.id else s.loadKinds + (e.id to k)) } }
                dialog = null
            }
        }
        "bar" -> NumberDialog(tr("杠铃杆", "Bar"), Equipment.baseWeight(settings, ex), "kg", decimal = true, onDismiss = { dialog = null }) { v ->
            ex?.let { e -> vm.updateSettings { s -> s.copy(barWeights = if (v == null) s.barWeights - e.id else s.barWeights + (e.id to v.coerceAtLeast(0.0))) } }
            dialog = null
        }
    }
    if (confirmDelete) ConfirmDialog(tr("从训练日删除「${ex?.name ?: ""}」？", "Remove “${ex?.name ?: ""}” from the training day?"), tr("删除", "Delete"), danger = true, onDismiss = { confirmDelete = false }) {
        confirmDelete = false
        vm.deleteExercise(item.id)
        onBack()
    }
}

/** A row per pyramid set: its reps or Max, its own rest and weight. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PyramidEditor(d: RoutineExercise, bw: Boolean, stride: Int, defaultRest: Int, onChange: (RoutineExercise) -> Unit) {
    val list = d.config.pyramid.orEmpty()
    var restFor by remember { mutableStateOf<Int?>(null) }
    var weightFor by remember { mutableStateOf<Int?>(null) }
    fun set(f: (ExerciseConfig) -> ExerciseConfig) = onChange(d.cfg(f))
    fun <T> List<T>?.padded(n: Int, zero: T): MutableList<T> = MutableList(n) { this?.getOrNull(it) ?: zero }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ExerciseConfig.PYRAMID_PRESETS.forEach { preset ->
            ChoicePill(ExerciseConfig.pyramidLabel(preset), list == preset, { set { it.copy(pyramid = preset, pyramidRest = null, pyramidWeight = null) } })
        }
    }
    SettingGroup {
        list.forEachIndexed { i, target ->
            if (i > 0) Divider()
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("第 ${i + 1} 组", "Set ${i + 1}"), Modifier.weight(1f), style = KiloType.bodyMedium)
                ChoicePill(tr("力竭", "Max"), target == ExerciseConfig.PYRAMID_MAX, {
                    set { c -> c.copy(pyramid = list.toMutableList().apply { this[i] = if (target == ExerciseConfig.PYRAMID_MAX) d.repsMax ?: 10 else ExerciseConfig.PYRAMID_MAX }) }
                })
                if (list.size > 1) {
                    CircleIconButton(KiloIcons.Close, tr("删除这组", "Delete this set"), {
                        set { c -> c.copy(pyramid = list.filterIndexed { j, _ -> j != i }, pyramidRest = c.pyramidRest?.filterIndexed { j, _ -> j != i }, pyramidWeight = c.pyramidWeight?.filterIndexed { j, _ -> j != i }) }
                    }, size = 36.dp, iconSize = 16.dp)
                }
            }
            if (target != ExerciseConfig.PYRAMID_MAX) {
                Stepper(tr("次数", "Reps"), target, { v -> set { c -> c.copy(pyramid = list.toMutableList().apply { this[i] = v }) } }, min = stride, max = 100, step = stride)
            }
            val rest = d.config.pyramidRest?.getOrNull(i) ?: 0
            SettingRow(tr("休息", "Rest"), restChoiceText(rest, d.restSec.takeIf { it > 0 } ?: defaultRest), showDivider = false, onClick = { restFor = i })
            if (!bw) {
                val w = d.config.pyramidWeight?.getOrNull(i) ?: 0.0
                SettingRow(tr("重量", "Weight"), if (w > 0) "${kg(w)} kg" else tr("按上次", "Same as last time"), showDivider = false, onClick = { weightFor = i })
            }
        }
        if (list.size < ExerciseConfig.MAX_PYRAMID_SETS) {
            SettingRow(tr("添加一组", "Add a set"), null, onClick = {
                set { c ->
                    c.copy(
                        pyramid = list + (list.lastOrNull() ?: 10),
                        pyramidRest = c.pyramidRest?.let { it.padded(list.size, 0) + (it.lastOrNull() ?: 0) },
                        pyramidWeight = c.pyramidWeight?.let { it.padded(list.size, 0.0) + (it.lastOrNull() ?: 0.0) },
                    )
                }
            })
        }
    }
    restFor?.let { i ->
        RestPicker(tr("第 ${i + 1} 组休息", "Rest after set ${i + 1}"), d.config.pyramidRest?.getOrNull(i) ?: 0, d.restSec.takeIf { it > 0 } ?: defaultRest, { restFor = null }) { v ->
            set { c -> c.copy(pyramidRest = c.pyramidRest.padded(list.size, 0).apply { this[i] = v }) }
            restFor = null
        }
    }
    weightFor?.let { i ->
        NumberDialog(tr("第 ${i + 1} 组重量", "Set ${i + 1} weight"), d.config.pyramidWeight?.getOrNull(i)?.takeIf { it > 0 }, "kg", decimal = true, onDismiss = { weightFor = null }) { v ->
            set { c -> c.copy(pyramidWeight = c.pyramidWeight.padded(list.size, 0.0).apply { this[i] = v ?: 0.0 }) }
            weightFor = null
        }
    }
}
