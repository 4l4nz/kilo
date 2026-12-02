package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.compose.foundation.layout.navigationBars
import app.kilo.ui.components.NumText
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import kotlinx.coroutines.flow.first
import app.kilo.ui.components.bleed
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.ExerciseRepository
import app.kilo.data.ExerciseSearch
import app.kilo.data.ProgramRepository
import app.kilo.data.WorkoutRepository
import app.kilo.data.TrainingSettingsRepository
import app.kilo.domain.training.PastEntry
import app.kilo.domain.training.SetValue
import app.kilo.domain.DateText
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.domain.training.EquipmentGroup
import app.kilo.domain.training.Exercise
import app.kilo.domain.training.MuscleGroup
import app.kilo.domain.training.RecordType
import app.kilo.domain.training.Records
import app.kilo.training.WorkoutController
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Divider
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.sources.ConfirmDialog
import app.kilo.ui.sources.DialogSurface
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel

/** Where a picked exercise goes. Null target = browsing. */
sealed interface PickTarget {
    data class ToRoutine(val routineId: Long) : PickTarget
    data class ToWorkout(val workoutId: Long) : PickTarget

    /** Swap a session's exercise; [like] puts the same muscle first. */
    data class Replace(val itemId: Long, val like: String? = null) : PickTarget

    /** Swap a routine slot's exercise, its settings kept. */
    data class ReplaceInRoutine(val itemId: Long, val like: String? = null) : PickTarget
}

private val PickTarget.like: String?
    get() = when (this) {
        is PickTarget.Replace -> like
        is PickTarget.ReplaceInRoutine -> like
        else -> null
    }

data class SessionLine(val dateLabel: String, val sets: String)

data class ExerciseDetail(
    val exercise: Exercise,
    val steps: List<String>,
    val e1rm: Double?,
    val maxWeight: Double?,
    val maxReps: Int?,
    val sessions: Int,
    val recent: List<SessionLine>,
    /** Start and end photos (free-exercise-db), as resource paths; empty when there are none. */
    val photos: List<String> = emptyList(),
    val female: Boolean = false,
)

class ExerciseLibraryViewModel(
    private val exercises: ExerciseRepository,
    private val programs: ProgramRepository,
    private val workouts: WorkoutRepository,
    private val controller: WorkoutController,
    private val trainingSettings: TrainingSettingsRepository,
    private val profiles: app.kilo.data.ProfileRepository,
) : ViewModel() {
    val query = MutableStateFlow("")
    val muscle = MutableStateFlow<MuscleGroup?>(null)
    val equipment = MutableStateFlow<EquipmentGroup?>(null)
    val onlyMine = MutableStateFlow(true)
    val likeId = MutableStateFlow<String?>(null)
    private val recent = MutableStateFlow<List<String>>(emptyList())
    val labels = exercises.labels
    val settings = trainingSettings.settings
    val detail = MutableStateFlow<ExerciseDetail?>(null)

    private val filters = combine(query, muscle, equipment, onlyMine, likeId) { q, m, e, mine, like -> Filters(q, m, e, mine, like) }

    val results: StateFlow<List<Exercise>> = combine(exercises.all, filters, recent, trainingSettings.settings) { all, f, r, s ->
        val like = f.like?.let { id -> all.firstOrNull { it.id == id } }
        ExerciseSearch.filter(all, f.query, f.muscle, f.equipment, r, favourites = s.favourites.toSet(), like = like, mine = if (f.onlyMine) s.myEquipment else emptySet())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private data class Filters(val query: String, val muscle: MuscleGroup?, val equipment: EquipmentGroup?, val onlyMine: Boolean, val like: String?)

    init {
        viewModelScope.launch {
            exercises.ensureSeeded()
            recent.value = exercises.recentIds()
        }
    }

    fun setTarget(target: PickTarget?) {
        likeId.value = target?.like
    }

    /** Adds several exercises in the order they were ticked. */
    fun pickAll(list: List<Exercise>, target: PickTarget, onDone: () -> Unit) {
        viewModelScope.launch {
            list.forEach { exercise ->
                when (target) {
                    is PickTarget.ToRoutine -> programs.addExercise(target.routineId, exercise)
                    is PickTarget.ToWorkout -> controller.addExercise(target.workoutId, exercise.id).join()
                    else -> Unit
                }
            }
            onDone()
        }
    }

    fun pick(exercise: Exercise, target: PickTarget, onDone: () -> Unit) {
        viewModelScope.launch {
            when (target) {
                is PickTarget.ToRoutine -> programs.addExercise(target.routineId, exercise)
                is PickTarget.ToWorkout -> controller.addExercise(target.workoutId, exercise.id).join()
                is PickTarget.Replace -> controller.replaceExercise(target.itemId, exercise.id).join()
                is PickTarget.ReplaceInRoutine -> programs.replaceExercise(target.itemId, exercise.id)
            }
            onDone()
        }
    }

    fun open(exercise: Exercise) {
        viewModelScope.launch {
            val sessions = workouts.history(listOf(exercise.id))[exercise.id].orEmpty().filter { e -> e.doneWork().isNotEmpty() }
            val done = sessions.flatMap { e -> e.doneWork().map { SetValue(it.weight, it.reps) } }
            val bests = Records.bests(done)
            detail.value = ExerciseDetail(
                exercise, exercises.instructions(exercise.id), bests.e1rm, bests.maxWeight, bests.maxReps, sessions.size,
                sessions.takeLast(5).asReversed().map { e -> SessionLine(dateLabel(e), setsLine(e)) },
                photos = ExercisePhotos.of(exercise.id, exercises.aliases()),
                female = profiles.profile.first()?.sex == app.kilo.domain.Sex.FEMALE,
            )
        }
    }

    /** The detail page opened from a workout or routine, by id. */
    fun openById(id: String) {
        if (detail.value?.exercise?.id == id) return
        detail.value = null
        viewModelScope.launch { exercises.get(id)?.let { open(it) } }
    }

    private fun dateLabel(e: PastEntry): String {
        val d = kotlinx.datetime.Instant.fromEpochMilliseconds(e.startedAt).toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).date
        return tr("${d.monthNumber}月${d.dayOfMonth}日", "${app.kilo.domain.DateText.monthDay(d)}")
    }

    private fun setsLine(e: PastEntry): String = e.doneWork().joinToString("  ") { s ->
        when {
            (s.sec ?: 0) > 0 && s.reps == null -> tr("${s.sec}秒", "${s.sec} s")
            (s.weight ?: 0.0) > 0 -> "${kg(s.weight)}×${s.reps ?: 0}"
            else -> "${s.reps ?: 0}"
        } + (s.side?.label ?: "")
    }

    fun toggleFavourite(id: String) {
        viewModelScope.launch { trainingSettings.toggleFavourite(id) }
    }

    fun setExerciseNote(id: String, note: String) {
        viewModelScope.launch { trainingSettings.setExerciseNote(id, note) }
    }

    fun createCustom(name: String, muscle: MuscleGroup, equipment: EquipmentGroup, type: RecordType, target: PickTarget?, onDone: () -> Unit) {
        viewModelScope.launch {
            val bodyPart = muscle.bodyParts.first()
            val eq = equipment.equipment.firstOrNull() ?: "other"
            val created = exercises.createCustom(name, bodyPart, eq, type)
            if (target != null) pick(created, target, onDone) else onDone()
        }
    }

    fun updateCustom(id: String, name: String, muscle: MuscleGroup, equipment: EquipmentGroup, type: RecordType) {
        viewModelScope.launch {
            exercises.updateCustom(id, name, muscle.bodyParts.first(), equipment.equipment.firstOrNull() ?: "other", type)
            exercises.get(id)?.let { open(it) }
        }
    }

    fun deleteCustom(id: String) {
        viewModelScope.launch {
            exercises.deleteCustom(id)
            detail.value = null
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ExerciseLibraryScreen(target: PickTarget?, onBack: () -> Unit, onOpenDetail: (String) -> Unit = {}, vm: ExerciseLibraryViewModel = koinViewModel()) {
    val c = KiloTheme.colors
    val query by vm.query.collectAsState()
    val muscle by vm.muscle.collectAsState()
    val equipment by vm.equipment.collectAsState()
    val onlyMine by vm.onlyMine.collectAsState()
    val results by vm.results.collectAsState()
    val labels by vm.labels.collectAsState()
    val settings by vm.settings.collectAsState()
    var creating by remember { mutableStateOf(false) }
    // Adding to a workout or routine ticks several; replacing picks one.
    val multi = target is PickTarget.ToWorkout || target is PickTarget.ToRoutine
    var selected by remember(target) { mutableStateOf(listOf<Exercise>()) }
    var editing by remember { mutableStateOf<Exercise?>(null) }
    LaunchedEffect(target) { vm.setTarget(target) }
    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(KiloIcons.ChevronLeft, tr("返回", "Back"), onBack, container = c.background, iconSize = 22.dp)
            Text(if (target == null) tr("动作库", "Exercise library") else if (target.like != null) tr("替换动作", "Replace exercise") else tr("选择动作", "Choose exercises"), Modifier.weight(1f).padding(start = 4.dp), style = KiloType.title)
            CircleIconButton(KiloIcons.Plus, tr("自定义动作", "Custom exercise"), { creating = true })
        }
        SearchField(query, { vm.query.value = it }, Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoicePill(tr("全部", "All"), muscle == null, { vm.muscle.value = null })
            MuscleGroup.entries.forEach { m -> ChoicePill(m.label, muscle == m, { vm.muscle.value = if (muscle == m) null else m }) }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (settings.myEquipment.isNotEmpty()) ChoicePill(tr("我有的", "Mine"), onlyMine, { vm.onlyMine.value = !onlyMine })
            EquipmentGroup.entries.forEach { e -> ChoicePill(e.label, equipment == e, { vm.equipment.value = if (equipment == e) null else e }) }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(c.surface),
            // Without the add button underneath, the last rows scroll clear of the system navigation bar.
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = 4.dp + if (multi && selected.isNotEmpty()) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
        ) {
            items(results, key = { it.id }) { e ->
                val order = selected.indexOfFirst { it.id == e.id }
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.bleed(10.dp).fillMaxWidth()
                            .combinedClickable(
                                role = Role.Button,
                                onLongClick = { onOpenDetail(e.id) },
                                onLongClickLabel = tr("动作详情", "Exercise details"),
                            ) {
                                when {
                                    multi -> selected = if (order >= 0) selected.filterNot { it.id == e.id } else selected + e
                                    target != null -> vm.pick(e, target, onBack)
                                    else -> onOpenDetail(e.id)
                                }
                            }
                            .heightIn(min = 64.dp).padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExerciseThumb(e.id, e.bodyPart, size = 40.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(e.name, style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(labels[e.target] ?: labels[e.bodyPart] ?: e.bodyPart, labels[e.equipment] ?: e.equipment).filter { it.isNotBlank() }.joinToString(" · "),
                                style = KiloType.caption,
                                color = c.inkMuted,
                                maxLines = 1,
                            )
                        }
                        if (settings.isFavourite(e.id)) Text("★", style = KiloType.body, color = c.ink)
                        if (multi) {
                            // Ticked exercises show the order they will be added in.
                            Box(
                                Modifier.size(28.dp).clip(CircleShape)
                                    .then(if (order >= 0) Modifier.background(c.lime) else Modifier.border(2.dp, c.border, CircleShape)),
                                contentAlignment = Alignment.Center,
                            ) { if (order >= 0) NumText("${order + 1}", 13.sp, color = c.onLime) }
                        }
                    }
                    Divider(modifier = Modifier.padding(start = 52.dp))
                }
            }
        }
        if (multi && selected.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().background(c.surface).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp)) {
                PrimaryButton(
                    tr("添加 ${selected.size} 个动作", "Add ${selected.size} ${if (selected.size == 1) "exercise" else "exercises"}"),
                    { target?.let { vm.pickAll(selected, it, onBack) } },
                    Modifier.fillMaxWidth(),
                    leading = KiloIcons.Plus,
                )
            }
        }
    }
    if (creating) {
        CustomExerciseDialog(
            existing = null,
            onDismiss = { creating = false },
            onSave = { name, m, e, t ->
                creating = false
                vm.createCustom(name, m, e, t, target) { if (target != null) onBack() }
            },
        )
    }
    editing?.let { ex ->
        CustomExerciseDialog(
            existing = ex,
            onDismiss = { editing = null },
            onSave = { name, m, e, t ->
                editing = null
                vm.updateCustom(ex.id, name, m, e, t)
            },
        )
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    Row(
        modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(c.surface).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(KiloIcons.Search, null, Modifier.size(18.dp), tint = c.inkMuted)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(tr("搜索动作", "Search exercises"), style = KiloType.body, color = c.inkMuted)
            BasicTextField(value, onChange, singleLine = true, textStyle = KiloType.body.copy(color = c.ink), cursorBrush = SolidColor(c.ink), modifier = Modifier.fillMaxWidth())
        }
        if (value.isNotEmpty()) {
            Icon(KiloIcons.Close, tr("清除", "Clear"), Modifier.size(18.dp).clickable(role = Role.Button) { onChange("") }, tint = c.inkMuted)
        }
    }
}

@Composable
internal fun CustomExerciseDialog(existing: Exercise?, onDismiss: () -> Unit, onSave: (String, MuscleGroup, EquipmentGroup, RecordType) -> Unit) {
    val c = KiloTheme.colors
    var name by remember { mutableStateOf(existing?.nameZh.orEmpty()) }
    var muscle by remember { mutableStateOf(existing?.let { MuscleGroup.of(it.bodyPart) } ?: MuscleGroup.CHEST) }
    var equipment by remember { mutableStateOf(existing?.let { EquipmentGroup.of(it.equipment) } ?: EquipmentGroup.DUMBBELL) }
    var type by remember { mutableStateOf(existing?.recordType ?: RecordType.WEIGHT_REPS) }
    DialogSurface(if (existing == null) tr("自定义动作", "Custom exercise") else tr("编辑动作", "Edit exercise"), onDismiss) {
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextFieldCard(tr("名称", "Name"), name, { name = it }, container = c.background)
            Text(tr("部位", "Body part"), style = KiloType.label, color = c.inkMuted)
            FlowPills(MuscleGroup.entries, muscle, { it.label }) { muscle = it }
            Text(tr("器械", "Equipment"), style = KiloType.label, color = c.inkMuted)
            FlowPills(EquipmentGroup.entries, equipment, { it.label }) { equipment = it }
            Text(tr("记录方式", "Log by"), style = KiloType.label, color = c.inkMuted)
            FlowPills(RecordType.entries, type, { it.label }) { type = it }
        }
        PrimaryButton(if (existing == null) tr("创建", "Create") else tr("保存", "Save"), { onSave(name, muscle, equipment, type) }, Modifier.fillMaxWidth(), enabled = name.isNotBlank())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> FlowPills(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> ChoicePill(label(o), o == selected, { onPick(o) }) }
    }
}
