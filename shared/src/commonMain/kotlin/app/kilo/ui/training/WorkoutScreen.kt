package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.compose.ui.focus.onFocusChanged
import app.kilo.ui.components.UndoBar
import app.kilo.ui.components.SwipeToDelete
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.ExerciseRepository
import app.kilo.data.ProgramRepository
import app.kilo.data.WorkoutItem
import app.kilo.data.WorkoutSet
import app.kilo.domain.NumberText
import app.kilo.domain.training.Drop
import app.kilo.domain.training.Effort
import app.kilo.domain.training.EffortScale
import app.kilo.domain.training.Equipment
import app.kilo.domain.training.LoadKind
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.PastSet
import app.kilo.domain.training.Prescription
import app.kilo.domain.training.Record
import app.kilo.domain.training.SetType
import app.kilo.domain.training.SetValue
import app.kilo.domain.training.Side
import app.kilo.domain.training.TrainingSettings
import app.kilo.training.ActiveWorkoutUi
import app.kilo.training.SetEdit
import app.kilo.training.WorkoutController
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.sources.ConfirmDialog
import app.kilo.ui.sources.DialogSurface
import app.kilo.ui.sources.OptionDialog
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import app.kilo.ui.theme.numStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import org.koin.compose.viewmodel.koinViewModel

class WorkoutViewModel(
    val controller: WorkoutController,
    private val exercises: ExerciseRepository,
    programs: ProgramRepository,
    private val reminders: app.kilo.sources.Reminders,
) : ViewModel() {
    private var askedNotify = false

    /** The notification permission to ask for once, so the ongoing workout notification can show. */
    fun notifyPermissionToAsk(): String? {
        if (askedNotify || reminders.canNotify()) return null
        askedNotify = true
        return reminders.notificationPermission()
    }

    val state = controller.state
    val labels = exercises.labels
    val deleted = controller.deleted
    val routines = programs.active.map { it?.routines.orEmpty() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun finish(): Long? = controller.finish()
    suspend fun discard() = controller.discardActive()
    suspend fun instructions(id: String): List<String> = exercises.instructions(id)
}

/** Colour for an effort band (openGym effort.js): purple at failure down to green when easy. */
fun effortColor(rir: Double?): Color? = when (Effort.band(rir)) {
    Effort.Band.FAILURE -> Color(0xFF8B5CF6)
    Effort.Band.HALF -> Color(0xFFEF4444)
    Effort.Band.ONE -> Color(0xFFF97316)
    Effort.Band.TWO -> Color(0xFFEAB308)
    Effort.Band.THREE -> Color(0xFF22C55E)
    Effort.Band.EASY -> Color(0xFF84CC16)
    null -> null
}

private enum class SessionAction(val label: String) { RENAME(tr("重命名", "Rename")), NOTE(tr("训练备注", "Workout note")), ADD_ROUTINE(tr("加入其他训练日", "Add another training day")), NO_PROG(tr("不计入渐进", "Don't count for progression")), COUNT(tr("计入渐进", "Count for progression")) }

@Composable
fun WorkoutScreen(
    onCollapse: () -> Unit,
    onFinished: (Long) -> Unit,
    onAddExercise: (workoutId: Long) -> Unit,
    onReplaceExercise: (itemId: Long, like: String) -> Unit,
    onOpenDetail: (exerciseId: String) -> Unit = {},
    onGone: () -> Unit = onCollapse,
    vm: WorkoutViewModel = koinViewModel(),
) {
    val ui by vm.state.collectAsState()
    val labels by vm.labels.collectAsState()
    val deleted by vm.deleted.collectAsState()
    val c = KiloTheme.colors
    val scope = rememberCoroutineScope()
    val now = remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    var confirmEnd by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var sessionMenu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<SessionAction?>(null) }
    var flash by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            now.longValue = Clock.System.now().toEpochMilliseconds()
            delay(250)
        }
    }
    KeepScreenOn()
    val requestNotify = app.kilo.ui.sources.rememberPermissionRequest { }
    LaunchedEffect(Unit) { vm.notifyPermissionToAsk()?.let { requestNotify(listOf(it)) } }
    val state = ui
    var seen by remember { mutableStateOf(false) }
    if (state == null) {
        // Just started: give the new workout a moment to arrive before treating it as gone.
        LaunchedEffect(seen) {
            if (!seen) delay(1_500)
            onGone()
        }
        return
    }
    LaunchedEffect(Unit) { seen = true }
    val restEnd = state.rest?.endsAtMs
    LaunchedEffect(restEnd) {
        val end = restEnd ?: return@LaunchedEffect
        delay((end - Clock.System.now().toEpochMilliseconds()).coerceAtLeast(0))
        if (state.settings.flash) {
            repeat(3) { flash = true; delay(180); flash = false; delay(140) }
        }
    }
    LaunchedEffect(deleted) {
        if (deleted != null) {
            delay(5_000)
            vm.controller.dismissUndo()
        }
    }
    val controller = vm.controller
    val item = state.current
    val edits = remember { mutableMapOf<Long, SetEdit>() }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleIconButton(KiloIcons.ChevronDown, tr("收起", "Minimize"), onCollapse, container = c.background, iconSize = 22.dp)
                Column(Modifier.weight(1f).clickable { sessionMenu = true }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(listOf(state.workout.name, state.workout.focus).filter { it.isNotBlank() }.joinToString(" · "), style = KiloType.label.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    NumText(clockText((now.longValue - state.workout.startedAt.toEpochMilliseconds()) / 1000), 13.sp, color = c.inkMuted)
                }
                CircleIconButton(KiloIcons.More, tr("训练选项", "Workout options"), { sessionMenu = true }, size = 40.dp, iconSize = 18.dp, container = c.background)
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(c.primaryButton).clickable(role = Role.Button) { confirmEnd = true }.padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(tr("结束", "Finish"), fontSize = 14.sp, color = c.onPrimaryButton, fontWeight = FontWeight.Medium) }
            }
            ProgressSegments(state) { controller.select(it) }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.workout.note?.let { Text(it, Modifier.padding(horizontal = 4.dp), style = KiloType.label, color = c.inkMuted) }
                if (item == null) {
                    SectionCard { app.kilo.ui.components.EmptyState(KiloIcons.Dumbbell, tr("还没有动作", "No exercises yet"), compact = true) }
                } else {
                    SupersetStrip(state)
                    ExerciseCard(vm, state, item, labels, edits, now.longValue, onReplace = { onReplaceExercise(item.id, item.exerciseId) }, onOpenDetail = { onOpenDetail(item.exerciseId) })
                }
                UpNext(state, controller)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.5.dp, c.border, RoundedCornerShape(18.dp)).clickable(role = Role.Button) { onAddExercise(state.workout.id) }.padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(KiloIcons.Plus, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("添加动作", "Add exercise"), fontSize = 14.sp)
                }
            }
            deleted?.let { UndoBar(tr("已删除一组", "Set deleted"), { controller.undoDelete() }) }
            // The rest timer stays in view above the main button instead of scrolling with the sets.
            androidx.compose.animation.AnimatedVisibility(
                visible = state.rest != null,
                enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut(),
            ) {
                val r = state.rest
                if (r != null) RestBar(r.endsAtMs, r.totalSec, now.longValue, controller)
            }
            BottomAction(state, controller, edits, now.longValue, onEnd = { confirmEnd = true }, onAdd = { onAddExercise(state.workout.id) })
        }
        if (flash) Box(Modifier.fillMaxSize().background(c.lime.copy(alpha = 0.55f)))
    }
    if (sessionMenu) {
        val actions = listOf(SessionAction.RENAME, SessionAction.NOTE, SessionAction.ADD_ROUTINE, if (state.workout.noProg) SessionAction.COUNT else SessionAction.NO_PROG)
        OptionDialog(state.workout.name, actions, { it.label }, null, { sessionMenu = false }) { a ->
            sessionMenu = false
            when (a) {
                SessionAction.NO_PROG, SessionAction.COUNT -> scope.launch { controller.setWorkoutNoProg(state.workout.id, a == SessionAction.NO_PROG) }
                else -> dialog = a
            }
        }
    }
    when (dialog) {
        SessionAction.RENAME -> {
            var text by remember { mutableStateOf(state.workout.name) }
            DialogSurface(tr("重命名", "Rename"), { dialog = null }) {
                TextFieldCard(tr("名称", "Name"), text, { text = it }, container = c.background)
                PrimaryButton(tr("保存", "Save"), { scope.launch { controller.rename(state.workout.id, text) }; dialog = null }, Modifier.fillMaxWidth())
            }
        }
        SessionAction.NOTE -> {
            var text by remember { mutableStateOf(state.workout.note.orEmpty()) }
            DialogSurface(tr("训练备注", "Workout note"), { dialog = null }) {
                TextFieldCard(tr("备注", "Note"), text, { text = it }, container = c.background, singleLine = false)
                PrimaryButton(tr("保存", "Save"), { scope.launch { controller.setSessionNote(state.workout.id, text) }; dialog = null }, Modifier.fillMaxWidth())
            }
        }
        SessionAction.ADD_ROUTINE -> {
            val routines by vm.routines.collectAsState()
            OptionDialog(tr("加入训练日", "Add a training day"), routines, { it.name }, null, { dialog = null }) { r ->
                controller.addRoutine(state.workout.id, r.id)
                dialog = null
            }
        }
        else -> Unit
    }
    if (confirmEnd) {
        val left = state.workout.setsPlanned - state.workout.setsDone
        DialogSurface(if (left > 0) tr("还有 $left 组没完成", "$left ${if (left == 1) "set" else "sets"} not done yet") else tr("结束训练？", "Finish the workout?"), { confirmEnd = false }) {
            PrimaryButton(tr("结束训练", "Finish workout"), {
                confirmEnd = false
                scope.launch { vm.finish()?.let(onFinished) }
            }, Modifier.fillMaxWidth())
            SecondaryButton(tr("放弃这次训练", "Discard this workout"), {
                confirmEnd = false
                // Nothing logged yet: nothing to lose, so no second question.
                if (state.workout.setsDone == 0) scope.launch { vm.discard() } else confirmDiscard = true
            }, Modifier.fillMaxWidth(), textColor = c.danger)
        }
    }
    if (confirmDiscard) {
        // Dropping a whole workout cannot be undone, so it asks once more.
        ConfirmDialog(tr("放弃这次训练？", "Discard this workout?"), tr("放弃", "Discard"), danger = true, body = tr("已经完成的 ${state.workout.setsDone} 组也会删除。", "The ${state.workout.setsDone} sets you've done will be deleted too."), onDismiss = { confirmDiscard = false }) {
            confirmDiscard = false
            scope.launch { vm.discard() }
        }
    }
}

@Composable
private fun ProgressSegments(state: ActiveWorkoutUi, onSelect: (Int) -> Unit) {
    val c = KiloTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        state.workout.items.forEachIndexed { i, item ->
            val total = item.sets.size.coerceAtLeast(1)
            val done = item.sets.count { it.done }.toFloat() / total
            Box(Modifier.weight(1f).height(16.dp).clickable(role = Role.Tab) { onSelect(i) }, contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(if (i == state.currentIndex) 6.dp else 4.dp).clip(RoundedCornerShape(3.dp)).background(c.line)) {
                    Box(Modifier.fillMaxWidth(done).fillMaxHeight().background(if (i == state.currentIndex) c.ink else c.inkMuted))
                }
            }
        }
    }
}

/** The members of the current superset, the one being trained highlighted. */
@Composable
private fun SupersetStrip(state: ActiveWorkoutUi) {
    val c = KiloTheme.colors
    val unit = state.units.firstOrNull { state.currentIndex in it }?.takeIf { it.size > 1 } ?: return
    val controller = koinViewModel<WorkoutViewModel>().controller
    val name = unit.firstNotNullOfOrNull { state.workout.items[it].target?.supersetName } ?: tr("超级组", "Superset")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Tag(name, container = c.limeSoft)
        unit.forEachIndexed { k, idx ->
            val item = state.workout.items[idx]
            val on = idx == state.currentIndex
            Box(
                Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(10.dp)).background(if (on) c.ink else c.surface).clickable { controller.select(idx) }.padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("${'A' + k}  ${item.name}", fontSize = 12.sp, color = if (on) c.surface else c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private enum class ItemAction(val label: String) {
    REPLACE(tr("换动作", "Swap exercise")), UP(tr("上移", "Move up")), DOWN(tr("下移", "Move down")), PAIR_NEXT(tr("与下一个组成超级组", "Superset with the next one")), PAIR_PREV(tr("与上一个组成超级组", "Superset with the previous one")), UNPAIR(tr("取消超级组", "Remove superset")),
    REST(tr("休息时间", "Rest time")), NOTE(tr("备注", "Note")), WARMUP(tr("添加热身组", "Add a warm-up set")), ALL_DONE(tr("全部标为完成", "Mark all done")), HOWTO(tr("动作详情", "Exercise details")), NO_PROG(tr("不计入渐进", "Don't count for progression")), COUNT(tr("计入渐进", "Count for progression")),
    UPDATE_ROUTINE(tr("更新到训练日", "Save to the training day")), REMOVE(tr("删除动作", "Remove exercise")),
}

@Composable
private fun ExerciseCard(
    vm: WorkoutViewModel,
    state: ActiveWorkoutUi,
    item: WorkoutItem,
    labels: Map<String, String>,
    edits: MutableMap<Long, SetEdit>,
    nowMs: Long,
    onReplace: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val c = KiloTheme.colors
    val controller = vm.controller
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<ItemAction?>(null) }
    var updated by remember { mutableStateOf<Boolean?>(null) }
    val target = item.target
    SectionCard {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ExerciseThumb(item.exerciseId, item.exercise?.bodyPart, Modifier.clickable(role = Role.Button, onClickLabel = tr("动作详情", "Exercise details"), onClick = onOpenDetail))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        item.name,
                        Modifier.weight(1f, fill = false).clickable(role = Role.Button, onClickLabel = tr("动作详情", "Exercise details"), onClick = onOpenDetail),
                        style = KiloType.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    NumText("${state.currentIndex + 1} / ${state.workout.items.size}", 13.sp, color = c.inkMuted)
                }
                val muscles = listOfNotNull(item.exercise?.target?.takeIf { it.isNotBlank() }) + item.exercise?.secondary.orEmpty()
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    muscles.distinct().take(3).forEach { Tag(labels[it] ?: it) }
                    if (item.noProg || state.workout.noProg) Tag(tr("不计入渐进", "Not counted for progression"), content = c.inkMuted)
                }
            }
            CircleIconButton(KiloIcons.More, tr("更多操作", "More actions"), { menu = true }, size = 40.dp, iconSize = 18.dp, container = c.background)
        }
        if (target?.why != null && target.kind != Prescription.Kind.OFF) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                target.delta?.let { Tag((if (it > 0) "+" else "") + kg(it) + " kg", container = if (it > 0) c.lime else c.background, content = if (it > 0) c.onLime else c.ink) }
                Text(target.why, Modifier.weight(1f), style = KiloType.caption, color = c.inkMuted)
            }
        }
        state.pinned[item.exerciseId]?.let { Text(tr("上次留言：$it", "Last note: $it"), style = KiloType.caption, color = c.ink) }
        state.settings.exerciseNotes[item.exerciseId]?.let { Text(it, style = KiloType.caption, color = c.inkMuted) }
        item.note?.let { Text((if (item.notePin) tr("下次提醒：", "Reminder: ") else "") + it, style = KiloType.label, color = c.inkMuted) }
        state.records[item.id]?.let { RecordBanner(it) }
        state.hold?.let { h -> if (item.sets.any { it.id == h.setId }) HoldCard(h.startedAtMs, h.targetSec, nowMs, controller) }
        SetTable(item, state.last[item.exerciseId].orEmpty(), live = true, controller = controller, settings = state.settings, edits = edits)
        Row(Modifier.fillMaxWidth()) {
            Row(
                Modifier.weight(1f).clickable(role = Role.Button) { controller.addSet(item.id) }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(KiloIcons.Plus, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("添加一组", "Add a set"), fontSize = 14.sp)
            }
            if (item.mode != LogMode.CARDIO) {
                Row(
                    Modifier.weight(1f).clickable(role = Role.Button) { controller.addWarmupSet(item.id) }.padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(KiloIcons.Plus, null, Modifier.size(16.dp), tint = c.inkMuted)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("热身组", "Warm-up"), fontSize = 14.sp, color = c.inkMuted)
                }
            }
        }
    }
    if (menu) {
        val idx = state.workout.items.indexOfFirst { it.id == item.id }
        val actions = buildList {
            add(ItemAction.REPLACE)
            if (idx > 0) add(ItemAction.UP)
            if (idx < state.workout.items.lastIndex) add(ItemAction.DOWN)
            if (idx < state.workout.items.lastIndex) add(ItemAction.PAIR_NEXT)
            if (idx > 0) add(ItemAction.PAIR_PREV)
            if (item.supersetGroup != null) add(ItemAction.UNPAIR)
            add(ItemAction.REST)
            add(ItemAction.NOTE)
            add(ItemAction.ALL_DONE)
            if (item.exercise?.custom == false) add(ItemAction.HOWTO)
            add(if (item.noProg) ItemAction.COUNT else ItemAction.NO_PROG)
            if (item.routineExerciseId != null) add(ItemAction.UPDATE_ROUTINE)
            add(ItemAction.REMOVE)
        }
        OptionDialog(item.name, actions, { it.label }, null, { menu = false }) { a ->
            menu = false
            when (a) {
                ItemAction.REPLACE -> onReplace()
                ItemAction.UP -> controller.moveExercise(item.id, up = true)
                ItemAction.DOWN -> controller.moveExercise(item.id, up = false)
                ItemAction.PAIR_NEXT -> controller.pairSuperset(item.id, withNext = true)
                ItemAction.PAIR_PREV -> controller.pairSuperset(item.id, withNext = false)
                ItemAction.UNPAIR -> controller.unpairSuperset(item.id)
                ItemAction.ALL_DONE -> controller.markAllDone(item.id)
                ItemAction.WARMUP -> controller.addWarmupSet(item.id)
                ItemAction.NO_PROG -> controller.setNoProg(item.id, true)
                ItemAction.COUNT -> controller.setNoProg(item.id, false)
                ItemAction.REMOVE -> controller.removeExercise(item.id)
                ItemAction.HOWTO -> onOpenDetail()
                ItemAction.UPDATE_ROUTINE -> scope.launch { updated = controller.updateRoutineFrom(item.id) }
                else -> action = a
            }
        }
    }
    when (action) {
        ItemAction.NOTE -> {
            var text by remember { mutableStateOf(item.note.orEmpty()) }
            var pin by remember { mutableStateOf(item.notePin) }
            DialogSurface(tr("备注", "Note"), { action = null }) {
                TextFieldCard(tr("备注", "Note"), text, { text = it }, container = c.background, singleLine = false)
                SwitchRow(tr("下次训练时提醒", "Remind me next workout"), pin, { pin = it }, showDivider = false)
                PrimaryButton(tr("保存", "Save"), { controller.setNote(item.id, text, pin); action = null }, Modifier.fillMaxWidth())
            }
        }
        ItemAction.REST -> RestPicker(tr("休息时间", "Rest time"), item.restSec, state.settings.defaultRestSec, { action = null }) { controller.setRest(item.id, it); action = null }
        else -> Unit
    }
    updated?.let { ok ->
        DialogSurface(if (ok) tr("已更新到训练日", "Saved to the training day") else tr("这个动作不在训练日里", "This exercise isn't in the training day"), { updated = null }) {
            PrimaryButton(tr("好", "OK"), { updated = null }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun RecordBanner(r: Record) {
    val c = KiloTheme.colors
    val text = when (r.kind) {
        Record.Kind.E1RM -> tr("估算 1RM ${kg(r.value)} kg", "Estimated 1RM ${kg(r.value)} kg")
        Record.Kind.MAX_WEIGHT -> tr("最大重量 ${kg(r.value)} kg", "Heaviest ${kg(r.value)} kg")
        Record.Kind.MAX_VOLUME -> tr("单组容量 ${kg(r.value)} kg × ${r.reps}", "Best set volume ${kg(r.value)} kg × ${r.reps}")
        Record.Kind.MAX_REPS -> tr("单组 ${r.reps} 次", "${r.reps} reps in a set")
    }
    Row(
        Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(12.dp)).background(c.lime).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(KiloIcons.Trophy, null, Modifier.size(16.dp), tint = c.onLime)
        Text(tr("新纪录 · $text", "New record · $text"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.onLime)
    }
}

/** The plates for a weight: 每侧 20 + 10 + 2.5 / 空杆. */
fun plateText(settings: TrainingSettings, item: WorkoutItem, weight: Double?): String? {
    val ex = item.exercise ?: return null
    val bw = item.target?.bodyweight ?: false
    val kind = Equipment.loadKind(settings, ex, bw)
    val load = Equipment.rowLoad(kind, weight, Equipment.baseWeight(settings, ex), Equipment.inventory(settings)) ?: return null
    if (load.barOnly) return if (Equipment.usesBar(ex)) tr("空杆", "Empty bar") else null
    val plates = load.plates.joinToString(" + ") { kg(it) }.ifEmpty { "—" }
    val miss = if (load.missing > 0.01) tr(" · 差 ${kg(load.missing)}", " · ${kg(load.missing)} short") else ""
    return (if (kind == LoadKind.PAIRS) tr("每侧 ", "Per side ") else tr("挂片 ", "Plates ")) + plates + miss
}

private enum class SetAction(val label: String) {
    EDIT(tr("编辑", "Edit")), EFFORT(tr("记录强度", "Rate effort")), COPY(tr("复制这一组", "Copy this set")), WARMUP(tr("改为热身组", "Make it a warm-up")), WORK(tr("算作正式组", "Count as a working set")), FAILURE(tr("标记力竭", "Mark to failure")), UNFAILURE(tr("取消力竭", "Unmark failure")),
    DROP(tr("加一次递减", "Add a drop")), BURST(tr("加一段休息暂停", "Add a rest-pause")), NOTE(tr("备注", "Note")), DELETE(tr("删除这一组", "Delete this set")),
}

/** Last time's value for a row: the same set number, the same side for a per-side set. */
private fun lastFor(last: List<PastSet>, unitIndex: Int, side: Side?): PastSet? {
    val units = mutableListOf<List<PastSet>>()
    var i = 0
    while (i < last.size) {
        val n = last.getOrNull(i + 1)
        if (last[i].side == Side.L && n?.side == Side.R) { units += listOf(last[i], n); i += 2 } else { units += listOf(last[i]); i++ }
    }
    val u = units.getOrNull(unitIndex) ?: return null
    return if (side != null) u.firstOrNull { it.side == side } ?: u.first() else u.first()
}

private fun pastText(p: PastSet?, mode: LogMode, bodyweight: Boolean): String = when {
    p == null -> "—"
    mode == LogMode.TIME -> p.sec?.let { tr("${it}秒", "${it} s") } ?: "—"
    mode == LogMode.CARDIO -> p.sec?.let { tr("${it / 60}分", "${it / 60} min") } ?: "—"
    // "82.5×8": the column is narrow, so no spaces.
    else -> SetFields.value(SetValue(p.weight, p.reps), bodyweight).replace(" × ", "×")
}

// Set table columns; 上次 takes what is left.
private val SET_COL = 36.dp
private val LOAD_COL = 64.dp
private val REPS_COL = 52.dp
private val EFFORT_COL = 38.dp
private val DONE_COL = 40.dp

/**
 * The set log. With [live], the first open set is typed into in place and checked off with the
 * bottom button or its box; other sets open their menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SetTable(
    item: WorkoutItem,
    last: List<PastSet>,
    live: Boolean,
    controller: WorkoutController,
    settings: TrainingSettings,
    edits: MutableMap<Long, SetEdit>? = null,
) {
    val c = KiloTheme.colors
    val shape = SetShape(item.mode, item.target?.bodyweight ?: false)
    val (first, second) = shape.specs
    val effort = settings.effort.takeIf { it != EffortScale.NONE && item.mode != LogMode.CARDIO }
    var menuFor by remember { mutableStateOf<WorkoutSet?>(null) }
    var action by remember { mutableStateOf<Pair<SetAction, WorkoutSet>?>(null) }
    var dropEdit by remember { mutableStateOf<Triple<WorkoutSet, Int, Drop>?>(null) }
    val current = if (live) item.sets.firstOrNull { !it.done } else null
    Column {
        Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("组", "Set"), Modifier.width(SET_COL), fontSize = 12.sp, color = c.inkMuted, textAlign = TextAlign.Center)
            // With nothing to compare against (a first time, or editing history) the column stays blank.
            Text(if (last.isNotEmpty()) tr("上次", "Last") else "", Modifier.weight(1f), fontSize = 12.sp, color = c.inkMuted)
            if (first != null) Text(first.header, Modifier.width(LOAD_COL), fontSize = 12.sp, color = c.inkMuted, textAlign = TextAlign.Center)
            Text(second.header, Modifier.width(REPS_COL), fontSize = 12.sp, color = c.inkMuted, textAlign = TextAlign.Center)
            if (effort != null) Text(Effort.header(effort), Modifier.width(EFFORT_COL), fontSize = 12.sp, color = c.inkMuted, textAlign = TextAlign.Center)
            Text(tr("完成", "Done"), Modifier.width(DONE_COL), fontSize = 12.sp, color = c.inkMuted, textAlign = TextAlign.Center)
        }
        var work = -1
        item.units.forEach { unit ->
            val isWarm = unit.first().warmup
            if (!isWarm) work++
            unit.forEachIndexed { k, s ->
                val marker = when {
                    k == 1 -> ""
                    isWarm -> "W"
                    else -> "${work + 1}"
                }
                val isCurrent = s.id == current?.id
                val past = if (isWarm) null else lastFor(last, work, s.side)
                androidx.compose.runtime.key(s.id) {
                SwipeToDelete(onDelete = { controller.deleteSet(s.id) }, enabled = !isCurrent, actionInset = 3.dp, actionWidth = 68.dp) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (isCurrent) c.limeSoft else c.surface)
                            .combinedClickable(onClick = { if (!isCurrent) menuFor = s }, onLongClick = { menuFor = s }),
                    ) {
                        Row(Modifier.fillMaxWidth().height(if (isCurrent) 56.dp else 46.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.width(SET_COL).clickable { menuFor = s }, horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    marker + (s.side?.label ?: ""),
                                    style = numStyle(13.sp, FontWeight.SemiBold),
                                    color = if (isWarm) c.warningText else c.ink,
                                    textAlign = TextAlign.Center,
                                )
                                val tag = listOfNotNull("F".takeIf { s.failure }, s.type.marker.takeIf { s.type == SetType.DROP || s.type == SetType.RESTPAUSE }, tr("力竭", "Max").takeIf { s.isMax }).joinToString(" ")
                                if (tag.isNotEmpty()) Text(tag, fontSize = 9.sp, color = c.inkMuted)
                            }
                            Text(if (last.isNotEmpty()) pastText(past, item.mode, shape.bodyweight) else "", Modifier.weight(1f), style = numStyle(13.sp, FontWeight.Medium), color = c.inkMuted, maxLines = 1)
                            if (isCurrent) {
                                LiveInputs(shape, s, controller, edits)
                            } else {
                                val (a, b) = shape.texts(s)
                                val color = if (s.done) c.ink else c.inkMuted
                                if (first != null) Text(a.ifEmpty { "—" }, Modifier.width(LOAD_COL), style = numStyle(16.sp, FontWeight.SemiBold), color = color, textAlign = TextAlign.Center)
                                Text(b.ifEmpty { "—" }, Modifier.width(REPS_COL), style = numStyle(16.sp, FontWeight.SemiBold), color = color, textAlign = TextAlign.Center)
                            }
                            if (effort != null) {
                                Box(Modifier.width(EFFORT_COL), contentAlignment = Alignment.Center) {
                                    EffortChip(effort, s) { action = SetAction.EFFORT to s }
                                }
                            }
                            Box(Modifier.width(DONE_COL), contentAlignment = Alignment.Center) {
                                DoneBox(s.done) {
                                    when {
                                        s.done -> controller.uncompleteSet(s.id)
                                        isCurrent && edits?.get(s.id) != null -> controller.completeSet(s.id, edits.getValue(s.id))
                                        else -> controller.completeSet(s.id)
                                    }
                                }
                            }
                        }
                        if (isCurrent && item.mode == LogMode.REPS) {
                            plateText(settings, item, edits?.get(s.id)?.weightKg ?: s.weightKg)?.let {
                                Text(it, Modifier.padding(start = 44.dp, bottom = 6.dp), fontSize = 11.sp, color = c.inkMuted)
                            }
                        }
                        s.extra.drops.forEachIndexed { i, d ->
                            Row(Modifier.fillMaxWidth().height(34.dp).clickable { dropEdit = Triple(s, i, d) }, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("↳ 递减 ${i + 1}", "↳ Drop ${i + 1}"), Modifier.width(96.dp).padding(start = 12.dp), fontSize = 12.sp, color = c.inkMuted)
                                Text("${kg(d.w)} × ${d.r}", Modifier.weight(1f), style = numStyle(13.sp, FontWeight.Medium))
                            }
                        }
                        s.extra.clusters.forEachIndexed { i, b ->
                            Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("↳ 暂停 ${i + 1}", "↳ Pause ${i + 1}"), Modifier.width(96.dp).padding(start = 12.dp), fontSize = 12.sp, color = c.inkMuted)
                                Text(tr("${b.r} 次 · 休息 ${b.restSec} 秒", "${b.r} reps · rest ${b.restSec} s"), Modifier.weight(1f), style = numStyle(13.sp, FontWeight.Medium))
                                Text("−", Modifier.width(32.dp).clickable { if (b.r > 1) controller.updateBurst(s.id, i, b.r - 1) else controller.removeBurst(s.id, i) }, textAlign = TextAlign.Center)
                                Text("+", Modifier.width(32.dp).clickable { controller.updateBurst(s.id, i, b.r + 1) }, textAlign = TextAlign.Center)
                            }
                        }
                        s.note?.let { Text(it, Modifier.padding(start = 44.dp, bottom = 6.dp), fontSize = 11.sp, color = c.inkMuted) }
                    }
                }
                }
            }
        }
    }
    menuFor?.let { s ->
        val actions = buildList {
            add(SetAction.EDIT)
            if (effort != null) add(SetAction.EFFORT)
            add(SetAction.COPY)
            if (s.type == SetType.WORKING && s.side == null) add(SetAction.WARMUP)
            if (s.warmup) add(SetAction.WORK)
            if (!s.warmup) add(if (s.failure) SetAction.UNFAILURE else SetAction.FAILURE)
            if (!s.warmup && item.mode == LogMode.REPS && s.type != SetType.RESTPAUSE) add(SetAction.DROP)
            if (!s.warmup && item.mode == LogMode.REPS && s.type != SetType.DROP) add(SetAction.BURST)
            add(SetAction.NOTE)
            add(SetAction.DELETE)
        }
        OptionDialog(if (s.warmup) tr("热身组", "Warm-up set") else tr("这一组", "This set"), actions, { it.label }, null, { menuFor = null }) { a ->
            menuFor = null
            when (a) {
                SetAction.COPY -> controller.copySet(s.id)
                SetAction.WARMUP -> controller.makeWarmup(s.id)
                SetAction.WORK -> controller.makeWork(s.id)
                SetAction.FAILURE, SetAction.UNFAILURE -> controller.toggleFailure(s.id)
                SetAction.DROP -> controller.addDrop(s.id)
                SetAction.BURST -> controller.addBurst(s.id)
                SetAction.DELETE -> controller.deleteSet(s.id)
                else -> action = a to s
            }
        }
    }
    action?.let { (a, s) ->
        when (a) {
            SetAction.EDIT -> EditSetDialog(shape, s, controller) { action = null }
            SetAction.EFFORT -> EffortPicker(effort ?: EffortScale.RIR, s, { action = null }) { v -> controller.setEffort(s.id, effort ?: EffortScale.RIR, v); action = null }
            SetAction.NOTE -> {
                var text by remember(s.id) { mutableStateOf(s.note.orEmpty()) }
                DialogSurface(tr("这一组的备注", "Note for this set"), { action = null }) {
                    TextFieldCard(tr("备注", "Note"), text, { text = it }, container = KiloTheme.colors.background, singleLine = false)
                    PrimaryButton(tr("保存", "Save"), { controller.setSetNote(s.id, text); action = null }, Modifier.fillMaxWidth())
                }
            }
            else -> Unit
        }
    }
    dropEdit?.let { (s, i, d) ->
        var w by remember(s.id, i) { mutableStateOf(kg(d.w)) }
        var r by remember(s.id, i) { mutableStateOf(d.r.toString()) }
        DialogSurface(tr("递减 ${i + 1}", "Drop ${i + 1}"), { dropEdit = null }) {
            app.kilo.ui.components.NumberFieldRow(tr("重量", "Weight"), w, { w = it }, "kg", decimal = true, container = c.background)
            app.kilo.ui.components.NumberFieldRow(tr("次数", "Reps"), r, { r = it }, tr("次", "reps"), decimal = false, container = c.background)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(tr("删除", "Delete"), { controller.removeDrop(s.id, i); dropEdit = null }, Modifier.weight(1f).height(52.dp), textColor = c.danger)
                PrimaryButton(tr("保存", "Save"), {
                    controller.updateDrop(s.id, i, Drop(w.replace(',', '.').toDoubleOrNull() ?: d.w, r.toIntOrNull() ?: d.r))
                    dropEdit = null
                }, Modifier.weight(1f).height(52.dp))
            }
        }
    }
}

@Composable
private fun EffortChip(scale: EffortScale, s: WorkoutSet, onClick: () -> Unit) {
    val c = KiloTheme.colors
    val rir = Effort.rirOf(s.rir, s.rpe, s.failure)
    val color = effortColor(rir)
    val own = if (scale == EffortScale.RPE) s.rpe ?: s.rir?.let { 10 - it } else s.rir ?: s.rpe?.let { 10 - it }
    Box(
        Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(color?.copy(alpha = 0.25f) ?: c.background).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(own?.let { NumberText.oneDecimalTrim(it) } ?: if (s.failure) "F" else "–", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color ?: c.inkMuted)
    }
}

/** How hard was that set: a tap per band, or an exact value (openGym EffortPicker). */
@Composable
fun EffortPicker(scale: EffortScale, s: WorkoutSet, onDismiss: () -> Unit, onPick: (Double?) -> Unit) {
    val c = KiloTheme.colors
    val stored = if (scale == EffortScale.RPE) s.rpe else s.rir
    var exact by remember { mutableStateOf(stored?.let { NumberText.oneDecimalTrim(it) }.orEmpty()) }
    DialogSurface(tr("这组有多吃力？", "How hard was this set?"), onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Effort.Band.entries.forEachIndexed { i, b ->
                val value = Effort.toScale(scale, b.rir)
                val on = stored != null && Effort.toScale(scale, Effort.rirOf(s.rir, s.rpe, false) ?: -1.0) == value
                Row(
                    Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(if (on) c.limeSoft else c.background).clickable { onPick(value) }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(effortColor(b.rir)!!.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
                        Text(Effort.label(scale, b.rir, tail = i == Effort.Band.entries.lastIndex && scale == EffortScale.RIR), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = effortColor(b.rir)!!)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(b.feel, fontSize = 14.sp)
                }
            }
        }
        app.kilo.ui.components.NumberFieldRow(tr("精确 ${Effort.header(scale)}", "Exact ${Effort.header(scale)}"), exact, { exact = it }, "", decimal = true, container = c.background)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("清除", "Clear"), { onPick(null) }, Modifier.weight(1f).height(52.dp))
            PrimaryButton(tr("保存", "Save"), {
                val r = Effort.range(scale)
                onPick(exact.replace(',', '.').toDoubleOrNull()?.coerceAtMost(r.endInclusive))
            }, Modifier.weight(1f).height(52.dp))
        }
    }
}

@Composable
private fun LiveInputs(shape: SetShape, set: WorkoutSet, controller: WorkoutController, edits: MutableMap<Long, SetEdit>?) {
    val (a0, b0) = shape.texts(set)
    var a by remember(set.id) { mutableStateOf(a0) }
    var b by remember(set.id) { mutableStateOf(b0) }
    val (first, second) = shape.specs
    fun push() {
        val edit = shape.parse(a, b, set)
        edits?.set(set.id, edit)
        controller.updateSet(set.id, edit)
    }
    if (first != null) {
        Box(Modifier.width(LOAD_COL), contentAlignment = Alignment.Center) {
            CellInput(a, first.decimal, LOAD_COL - 6.dp, imeAction = androidx.compose.ui.text.input.ImeAction.Next) { a = it; push() }
        }
    }
    Box(Modifier.width(REPS_COL), contentAlignment = Alignment.Center) {
        CellInput(b, second.decimal, REPS_COL - 6.dp) { b = it; push() }
    }
}

@Composable
private fun CellInput(
    value: String,
    decimal: Boolean,
    width: androidx.compose.ui.unit.Dp,
    imeAction: androidx.compose.ui.text.input.ImeAction = androidx.compose.ui.text.input.ImeAction.Done,
    onChange: (String) -> Unit,
) {
    val c = KiloTheme.colors
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value)) }
    // Follow outside changes (a cascade from the set above) while not typing here.
    if (!focused && field.text != value) field = androidx.compose.ui.text.input.TextFieldValue(value)
    BasicTextField(
        value = field,
        onValueChange = { v ->
            val t = v.text.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(6)
            field = if (t == v.text) v else v.copy(text = t, selection = androidx.compose.ui.text.TextRange(t.length))
            if (t != value) onChange(t)
        },
        singleLine = true,
        textStyle = numStyle(16.sp, FontWeight.SemiBold).copy(color = c.ink, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(c.ink),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = imeAction),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
            onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Next) },
            onDone = { focus.clearFocus() },
        ),
        modifier = Modifier.width(width).height(40.dp).clip(RoundedCornerShape(10.dp)).border(2.dp, c.ink, RoundedCornerShape(10.dp)).background(c.surface)
            .onFocusChanged { st ->
                if (st.isFocused && !focused) {
                    // Select it all so typing replaces the prefilled number; after the tap has placed the cursor.
                    scope.launch {
                        kotlinx.coroutines.delay(40)
                        field = field.copy(selection = androidx.compose.ui.text.TextRange(0, field.text.length))
                    }
                }
                focused = st.isFocused
            },
        decorationBox = { inner -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { inner() } },
    )
}

@Composable
private fun DoneBox(done: Boolean, onClick: () -> Unit) {
    val c = KiloTheme.colors
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val shape = RoundedCornerShape(10.dp)
    // Ticking a set pops the box and springs the check in.
    val pop = remember { androidx.compose.animation.core.Animatable(1f) }
    var wasDone by remember { mutableStateOf(done) }
    LaunchedEffect(done) {
        if (done && !wasDone) {
            pop.snapTo(0.78f)
            pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.38f, stiffness = 650f))
        }
        wasDone = done
    }
    val fill by androidx.compose.animation.animateColorAsState(if (done) c.lime else c.surface, label = "done")
    val check by androidx.compose.animation.core.animateFloatAsState(
        if (done) 1f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 700f),
        label = "check",
    )
    Box(
        Modifier.size(30.dp)
            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .clip(shape)
            .background(fill)
            .then(if (done) Modifier else Modifier.border(2.dp, c.ink, shape))
            .clickable(role = Role.Checkbox, onClickLabel = if (done) tr("取消完成", "Mark not done") else tr("完成", "Done")) {
                haptics.performHapticFeedback(if (done) androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOff else androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (check > 0.01f) {
            Icon(
                KiloIcons.Check, null,
                Modifier.size(16.dp).graphicsLayer { scaleX = check; scaleY = check; alpha = check.coerceIn(0f, 1f) },
                tint = c.onLime,
            )
        }
    }
}

@Composable
fun EditSetDialog(shape: SetShape, set: WorkoutSet, controller: WorkoutController, onDismiss: () -> Unit) {
    val c = KiloTheme.colors
    val (a0, b0) = shape.texts(set)
    var a by remember { mutableStateOf(a0) }
    var b by remember { mutableStateOf(b0) }
    val (first, second) = shape.specs
    DialogSurface(if (set.warmup) tr("热身组", "Warm-up set") else tr("编辑这一组", "Edit this set"), onDismiss) {
        if (first != null) app.kilo.ui.components.NumberFieldRow(fieldLabel(first.header), a, { a = it }, first.header, decimal = first.decimal, container = c.background)
        app.kilo.ui.components.NumberFieldRow(fieldLabel(second.header), b, { b = it }, second.header, decimal = second.decimal, container = c.background)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr("取消", "Cancel"), onDismiss, Modifier.weight(1f).height(52.dp))
            PrimaryButton(tr("保存", "Save"), {
                controller.updateSet(set.id, shape.parse(a, b, set))
                onDismiss()
            }, Modifier.weight(1f).height(52.dp))
        }
    }
}

private fun fieldLabel(header: String) = when (header) {
    "kg" -> tr("重量", "Weight")
    "+kg" -> tr("负重", "Added weight")
    tr("秒", "s") -> tr("时长", "Duration")
    tr("分钟", "min") -> tr("时长", "Duration")
    "km/h" -> tr("速度", "Speed")
    else -> header
}

@Composable
private fun HoldCard(startedAtMs: Long, targetSec: Int, nowMs: Long, controller: WorkoutController) {
    val c = KiloTheme.colors
    val elapsed = ((nowMs - startedAtMs) / 1000).coerceAtLeast(0)
    val left = targetSec - elapsed
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.hero).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(if (left >= 0) tr("计时", "Timer") else tr("超出目标", "Over target"), fontSize = 13.sp, color = c.onHeroMuted)
                NumText(clockText(if (left >= 0) left else -left), 40.sp, color = c.lime)
            }
            Box(
                Modifier.height(44.dp).clip(RoundedCornerShape(14.dp)).background(c.onHero).clickable(role = Role.Button) { controller.stopHold() }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(tr("完成", "Done"), fontSize = 14.sp, color = c.hero, fontWeight = FontWeight.Medium) }
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.heroRaised)) {
            Box(Modifier.fillMaxWidth((elapsed.toFloat() / targetSec.coerceAtLeast(1)).coerceIn(0f, 1f)).fillMaxHeight().background(c.lime))
        }
    }
}

@Composable
private fun RestBar(endsAtMs: Long, totalSec: Int, nowMs: Long, controller: WorkoutController) {
    val c = KiloTheme.colors
    val left = ((endsAtMs - nowMs) / 1000).coerceAtLeast(0)
    Column(
        Modifier.fillMaxWidth().background(c.surface).padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .clip(RoundedCornerShape(20.dp)).background(c.hero).padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("休息", "Rest"), fontSize = 12.sp, color = c.onHeroMuted)
            NumText(clockText(left), 30.sp, Modifier.weight(1f), color = c.lime)
            RestButton("−15", Modifier.width(52.dp), height = 38.dp) { controller.adjustRest(-15) }
            RestButton("+15", Modifier.width(52.dp), height = 38.dp) { controller.adjustRest(15) }
            Box(
                Modifier.width(56.dp).height(38.dp).clip(RoundedCornerShape(12.dp)).background(c.onHero).clickable(role = Role.Button) { controller.skipRest() },
                contentAlignment = Alignment.Center,
            ) { Text(tr("跳过", "Skip"), fontSize = 13.sp, color = c.hero, fontWeight = FontWeight.Medium) }
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.heroRaised)) {
            Box(Modifier.fillMaxWidth((left.toFloat() / totalSec.coerceAtLeast(1)).coerceIn(0f, 1f)).fillMaxHeight().background(c.lime))
        }
    }
}

@Composable
private fun RestButton(text: String, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 44.dp, onClick: () -> Unit) {
    val c = KiloTheme.colors
    Box(
        modifier.height(height).clip(RoundedCornerShape(12.dp)).background(c.heroRaised).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { NumText(text, 14.sp, color = c.onHero) }
}

@Composable
private fun UpNext(state: ActiveWorkoutUi, controller: WorkoutController) {
    val c = KiloTheme.colors
    val next = state.workout.items.drop(state.currentIndex + 1).filter { !it.finished }.take(2)
    if (next.isEmpty()) return
    SectionCard {
        Text(tr("接下来", "Up next"), fontSize = 13.sp, color = c.inkMuted)
        next.forEachIndexed { i, item ->
            if (i > 0) app.kilo.ui.components.Divider()
            val shape = SetShape(item.mode, item.target?.bodyweight ?: false)
            val work = item.units.filter { !it.first().warmup }
            val firstSet = work.firstOrNull()?.first()
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { controller.select(state.workout.items.indexOf(item)) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(9.dp)).background(c.background), contentAlignment = Alignment.Center) {
                    NumText("${state.workout.items.indexOf(item) + 1}", 13.sp)
                }
                Text(item.name, Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val text = when (item.mode) {
                    LogMode.REPS -> "${work.size} × ${firstSet?.reps ?: "—"}" + (if (firstSet?.side != null) tr("/侧", "/side") else "") +
                        (firstSet?.weightKg?.takeIf { it > 0 }?.let { " · " + (if (shape.bodyweight) "+" else "") + "${kg(it)} kg" } ?: "")
                    LogMode.TIME -> tr("${work.size} × ${firstSet?.durationSec ?: 0} 秒", "${work.size} × ${firstSet?.durationSec ?: 0} s")
                    LogMode.CARDIO -> tr("${work.size} × ${(firstSet?.durationSec ?: 0) / 60} 分钟", "${work.size} × ${(firstSet?.durationSec ?: 0) / 60} min")
                }
                NumText(text, 14.sp, color = c.inkMuted, weight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun BottomAction(state: ActiveWorkoutUi, controller: WorkoutController, edits: Map<Long, SetEdit>, nowMs: Long, onEnd: () -> Unit, onAdd: () -> Unit) {
    val c = KiloTheme.colors
    val item = state.current
    val open = item?.sets?.firstOrNull { !it.done }
    val nextIndex = state.workout.items.indexOfFirst { !it.finished }
    Box(
        Modifier.fillMaxWidth().background(c.surface).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
    ) {
        when {
            state.workout.items.isEmpty() -> PrimaryButton(tr("添加动作", "Add exercise"), onAdd, Modifier.fillMaxWidth(), leading = KiloIcons.Plus)
            open != null && item.mode == LogMode.TIME && state.hold?.setId == open.id -> {
                val elapsed = ((nowMs - state.hold.startedAtMs) / 1000).coerceAtLeast(0)
                PrimaryButton(tr("完成 · ${clockText(elapsed)}", "Done · ${clockText(elapsed)}"), { controller.stopHold() }, Modifier.fillMaxWidth(), leading = KiloIcons.Check)
            }
            open != null && item.mode == LogMode.TIME -> {
                PrimaryButton(tr("开始计时 · ${open.durationSec ?: open.targetSec ?: 0} 秒", "Start timer · ${open.durationSec ?: open.targetSec ?: 0} s"), { controller.startHold(open.id) }, Modifier.fillMaxWidth(), leading = KiloIcons.Play)
            }
            open != null -> {
                val work = item.units.filter { !it.first().warmup }
                val n = work.indexOfFirst { u -> u.any { it.id == open.id } } + 1
                val side = open.side?.let { " · ${it.label}" }.orEmpty()
                val label = if (open.warmup) tr("完成热身组$side", "Finish warm-up$side") else tr("完成第 $n 组$side", "Finish set $n$side")
                PrimaryButton(label, { edits[open.id]?.let { controller.completeSet(open.id, it) } ?: controller.completeSet(open.id) }, Modifier.fillMaxWidth(), leading = KiloIcons.Check)
            }
            nextIndex >= 0 -> PrimaryButton(tr("下一个动作", "Next exercise"), { controller.select(nextIndex) }, Modifier.fillMaxWidth(), leading = KiloIcons.ArrowRight)
            else -> PrimaryButton(tr("结束训练", "Finish workout"), onEnd, Modifier.fillMaxWidth(), leading = KiloIcons.Check)
        }
    }
}
