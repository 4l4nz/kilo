package app.kilo.ui.training

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.NumberText
import app.kilo.domain.training.ScheduleMode
import app.kilo.domain.training.Templates
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Divider
import app.kilo.ui.components.HeroCard
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.components.TabScreen
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun TrainingScreen(
    onOpenLibrary: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenProgram: () -> Unit,
    onOpenWorkout: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProgress: () -> Unit = {},
    onOpenSummary: (Long) -> Unit = {},
    /** A past or backfilled workout, opened for editing. */
    onOpenWorkoutEdit: (Long) -> Unit = {},
    vm: TrainingViewModel = koinViewModel(),
    progress: ProgressViewModel = koinViewModel(),
) {
    val stats by progress.state.collectAsState()
    val state by vm.state.collectAsState()
    val c = KiloTheme.colors
    var dayFor by remember { mutableStateOf<DayCell?>(null) }
    var pastFor by remember { mutableStateOf<DayCell?>(null) }
    TabScreen(
        title = tr("训练", "Training"),
        bottomPadding = 110.dp,
        actions = {
            CircleIconButton(KiloIcons.Search, tr("动作库", "Exercise library"), onOpenLibrary)
            CircleIconButton(KiloIcons.Calendar, tr("训练历史", "Workout history"), onOpenHistory)
            CircleIconButton(KiloIcons.More, tr("训练设置", "Training settings"), onOpenSettings)
        },
    ) {
        if (state.week.isNotEmpty()) {
            val today = state.week.firstOrNull { it.today }?.date
            WeekStrip(state.week) {
                when {
                    // Earlier days: open what was done, or log a workout for that day.
                    today != null && it.date < today -> pastFor = it
                    state.program != null -> dayFor = it
                }
            }
        }
        state.week.firstOrNull { it.today }?.note?.let { Text(it, Modifier.padding(horizontal = 4.dp), style = KiloType.label, color = c.inkMuted) }

        state.active?.let { a ->
            ActiveCard(a, onOpenWorkout, onFinish = { vm.finishActive(onOpenSummary) })
        }

        val program = state.program
        if (state.loaded && program == null) {
            TemplateChooser(onPick = { vm.useTemplate(it) {} }, onBlank = { vm.createBlank(onOpenProgram) })
        }

        if (state.active == null) {
            state.doneToday.forEach { w ->
                val minutes = ((w.endedAt ?: w.startedAt) - w.startedAt) / 60_000
                HeroCard(Modifier.fillMaxWidth(), spacing = 6.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(c.lime), contentAlignment = Alignment.Center) {
                            Icon(KiloIcons.Check, null, Modifier.size(16.dp), tint = c.onLime)
                        }
                        Text(tr("今天已完成 · ${w.name}", "Done today · ${w.name}"), style = KiloType.cardTitle, color = c.onHero)
                    }
                    val u = app.kilo.ui.components.LocalUnits.current
                    Text(tr("$minutes 分钟 · ${w.kcal?.let(u::energyText) ?: "—"} ${u.energyLabel}", "$minutes min · ${w.kcal?.let(u::energyText) ?: "—"} ${u.energyLabel}"), style = KiloType.label, color = c.onHeroMuted)
                }
            }
            state.due?.let { due -> DueCard(due, onStart = { vm.start(due.routine.id, onOpenWorkout) }) }
        }

        if (program != null) {
            StatsCard(state.stats, onOpenProgress)
            OneRmCard(stats, onOpenProgress)
            PlanCard(state, onOpenProgram, onFree = { vm.start(null, onOpenWorkout) })
        }
    }
    val program = state.program
    dayFor?.let { d -> if (program != null) DayDialog(d, program, vm) { dayFor = null } }
    pastFor?.let { d -> PastDayDialog(d, program, vm, onOpen = { id -> pastFor = null; onOpenWorkoutEdit(id) }) { pastFor = null } }
}

private sealed interface PastChoice {
    data class View(val id: Long, val name: String) : PastChoice
    data class Log(val routine: app.kilo.domain.training.Routine?) : PastChoice
}

/** A day before today: the workouts logged on it, then backfilling one with the date already set. */
@Composable
private fun PastDayDialog(
    day: DayCell,
    program: app.kilo.domain.training.Program?,
    vm: TrainingViewModel,
    onOpen: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val done by androidx.compose.runtime.produceState<List<Pair<Long, String>>?>(null, day.date) { value = vm.workoutsOn(day.date) }
    val logged = done ?: return
    val options = buildList<PastChoice> {
        logged.forEach { (id, name) -> add(PastChoice.View(id, name)) }
        program?.routines?.forEach { add(PastChoice.Log(it)) }
        add(PastChoice.Log(null))
    }
    app.kilo.ui.sources.OptionDialog(
        app.kilo.domain.DateText.monthDay(day.date) + " " + app.kilo.domain.DateText.weekday(day.date.dayOfWeek),
        options,
        {
            when (it) {
                is PastChoice.View -> tr("查看 · ${it.name}", "View · ${it.name}")
                is PastChoice.Log -> tr("补记 · ${it.routine?.name ?: "自由训练"}", "Log past · ${it.routine?.name ?: "Free workout"}")
            }
        },
        null,
        onDismiss,
    ) {
        when (it) {
            is PastChoice.View -> onOpen(it.id)
            is PastChoice.Log -> vm.backfill(it.routine?.id, day.date, onOpen)
        }
    }
}

private sealed interface DayChoice {
    data object Plan : DayChoice
    data object Rest : DayChoice
    data object Note : DayChoice
    data class Train(val routine: app.kilo.domain.training.Routine) : DayChoice
}

@Composable
private fun DayDialog(day: DayCell, program: app.kilo.domain.training.Program, vm: TrainingViewModel, onDismiss: () -> Unit) {
    var noting by remember { mutableStateOf(false) }
    if (noting) {
        var text by remember { mutableStateOf(day.note.orEmpty()) }
        app.kilo.ui.sources.DialogSurface(tr("${app.kilo.domain.DateText.monthDay(day.date)} 备注", "Note for ${app.kilo.domain.DateText.monthDay(day.date)}"), onDismiss) {
            app.kilo.ui.components.TextFieldCard(tr("备注", "Note"), text, { text = it }, container = KiloTheme.colors.background, singleLine = false)
            PrimaryButton(tr("保存", "Save"), { vm.setDayNote(day.date, text); onDismiss() }, Modifier.fillMaxWidth())
        }
        return
    }
    val options = buildList {
        if (day.moved) add(DayChoice.Plan)
        add(DayChoice.Rest)
        program.routines.forEach { add(DayChoice.Train(it)) }
        add(DayChoice.Note)
    }
    app.kilo.ui.sources.OptionDialog(
        app.kilo.domain.DateText.monthDay(day.date) + " " + app.kilo.domain.DateText.weekday(day.date.dayOfWeek),
        options,
        {
            when (it) {
                DayChoice.Plan -> tr("恢复按计划", "Back to the plan")
                DayChoice.Rest -> tr("这天休息", "Rest this day")
                DayChoice.Note -> tr("当天备注", "Note for the day")
                is DayChoice.Train -> tr("这天练 ${it.routine.name}", "Do ${it.routine.name} this day")
            }
        },
        null,
        onDismiss,
    ) {
        when (it) {
            DayChoice.Plan -> { vm.setDayOverride(day.date, null, false); onDismiss() }
            DayChoice.Rest -> { vm.setDayOverride(day.date, null, true); onDismiss() }
            DayChoice.Note -> noting = true
            is DayChoice.Train -> { vm.setDayOverride(day.date, it.routine.id, false); onDismiss() }
        }
    }
}

@Composable
private fun WeekStrip(days: List<DayCell>, onDay: (DayCell) -> Unit) {
    val c = KiloTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        days.forEach { d ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (d.today) c.hero else c.surface).clickable { onDay(d) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(d.weekday, fontSize = 12.sp, color = if (d.today) c.onHeroMuted else c.inkMuted)
                NumText(d.date.dayOfMonth.toString(), 16.sp, color = if (d.today) c.lime else c.ink)
                val badge = Modifier.size(26.dp).clip(CircleShape)
                when (d.state) {
                    CellState.DONE -> Box(badge.background(c.lime), contentAlignment = Alignment.Center) {
                        Text(d.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.onLime)
                    }
                    CellState.PLANNED -> Box(badge.border(1.5.dp, if (d.today) c.lime else c.border, CircleShape), contentAlignment = Alignment.Center) {
                        Text(d.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (d.today) c.lime else c.ink)
                    }
                    CellState.REST -> Box(badge, contentAlignment = Alignment.Center) { Text(d.label, fontSize = 12.sp, color = c.inkMuted) }
                    CellState.BLANK -> Box(badge)
                }
                Box(Modifier.size(4.dp).clip(CircleShape).background(if (d.note != null) (if (d.today) c.lime else c.inkMuted) else androidx.compose.ui.graphics.Color.Transparent))
            }
        }
    }
}

@Composable
private fun ActiveCard(a: ActiveBrief, onOpen: () -> Unit, onFinish: () -> Unit) {
    val c = KiloTheme.colors
    val now = remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(Unit) {
        while (true) {
            now.longValue = Clock.System.now().toEpochMilliseconds()
            delay(1_000)
        }
    }
    val stale = a.stale(now.longValue)
    HeroCard(onClick = onOpen, spacing = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (stale) tr("上次的训练没结束", "Last workout wasn't finished") else tr("训练中", "In progress"), Modifier.weight(1f), style = KiloType.label, color = if (stale) c.burnStrong else c.lime)
            if (!stale) NumText(clockText((now.longValue - a.startedAtMs) / 1000), 13.sp, color = c.onHeroMuted)
        }
        Text(a.name, style = KiloType.title, color = c.onHero)
        Text(tr("${a.setsDone} / ${a.setsPlanned} 组", "${a.setsDone} / ${a.setsPlanned} sets"), style = KiloType.label, color = c.onHeroMuted)
        if (stale) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(tr("结束", "Finish"), onFinish, Modifier.weight(1f), container = c.lime, content = c.onLime)
                PrimaryButton(tr("继续", "Resume"), onOpen, Modifier.weight(1f), container = c.heroRaised, content = c.onHero)
            }
        } else {
            PrimaryButton(tr("继续训练", "Resume workout"), onOpen, Modifier.fillMaxWidth(), leading = KiloIcons.Play, container = c.lime, content = c.onLime)
        }
    }
}

@Composable
private fun DueCard(due: DueRoutine, onStart: () -> Unit) {
    val c = KiloTheme.colors
    HeroCard(spacing = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.height(26.dp).clip(RoundedCornerShape(13.dp)).background(c.heroRaised).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(if (due.today) tr("今天", "Today") else tr("下一次 · ${due.dateLabel}", "Next · ${due.dateLabel}"), fontSize = 12.sp, color = c.lime, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.weight(1f))
            Text("≈ ", fontSize = 12.sp, color = c.onHeroMuted)
            val u = app.kilo.ui.components.LocalUnits.current
            NumText(u.energyText(due.kcal), 12.sp, color = c.onHero)
            Text(" ${u.energyLabel}", fontSize = 12.sp, color = c.onHeroMuted)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(listOf(due.routine.name, due.routine.focus).filter { it.isNotBlank() }.joinToString(" · "), style = KiloType.title.copy(fontSize = 24.sp), color = c.onHero, maxLines = 2)
            Text(tr("${due.routine.exercises.size} 个动作 · ${due.routine.workingSets} 组 · 约 ${due.minutes} 分钟", "${due.routine.exercises.size} exercises · ${due.routine.workingSets} sets · about ${due.minutes} min"), style = KiloType.label, color = c.onHeroMuted)
        }
        if (due.exercises.isNotEmpty()) {
            Column {
                due.exercises.forEachIndexed { i, e ->
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.heroRaised))
                    // Name on its own line so it never gives way to the numbers; the prescription sits below.
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(26.dp).clip(RoundedCornerShape(9.dp)).background(c.heroRaised), contentAlignment = Alignment.Center) {
                            NumText("${i + 1}", 13.sp, color = c.onHero)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(e.name, fontSize = 15.sp, color = c.onHero, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NumText(
                                    "${e.sets} × ${e.reps}" + (e.weightKg?.let { " · ${kg(it)} kg" } ?: ""),
                                    13.sp,
                                    color = c.onHeroMuted,
                                    weight = FontWeight.Medium,
                                )
                                e.delta?.takeIf { it != 0.0 }?.let { d ->
                                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(if (d > 0) c.lime else c.heroRaised).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                        NumText((if (d > 0) "+" else "") + NumberText.oneDecimalTrim(d) + " kg", 11.sp, color = if (d > 0) c.onLime else c.onHero)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        PrimaryButton(if (due.today) tr("开始训练", "Start workout") else tr("现在开始", "Start now"), onStart, Modifier.fillMaxWidth(), leading = KiloIcons.Play, container = c.lime, content = c.onLime)
    }
}

/** The best estimated 1RM of the three most trained lifts, with the change over four weeks. */
@Composable
private fun OneRmCard(s: ProgressUi, onOpen: () -> Unit) {
    val c = KiloTheme.colors
    val lifts = s.lifts.filter { it.current != null }.sortedByDescending { it.sessions }.take(3)
    if (lifts.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("估算 1RM", "Estimated 1RM"), Modifier.weight(1f), style = KiloType.cardTitle)
            Icon(KiloIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.inkMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            lifts.forEach { l ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(l.exercise?.name ?: l.exerciseId, style = KiloType.caption, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ValueUnit(kg(l.recentBest(s.today)), "kg", 20.sp)
                    l.change(s.today)?.takeIf { it != 0.0 }?.let { d ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            NumText((if (d > 0) "+" else "") + NumberText.oneDecimalTrim(d) + " kg", 11.sp, Modifier.alignByBaseline(), color = if (d > 0) c.positive else c.danger)
                            Text(tr("4 周", "4 wk"), Modifier.alignByBaseline(), fontSize = 11.sp, color = c.inkMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsCard(s: WeekStats, onOpen: () -> Unit) {
    val c = KiloTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr("本周训练", "Workouts"), style = KiloType.caption, color = c.inkMuted)
            Row {
                NumText("${s.sessions}", 22.sp, Modifier.alignByBaseline())
                if (s.planned > 0) NumText(" / ${s.planned}", 14.sp, Modifier.alignByBaseline(), color = c.inkMuted)
                // English has no room for "workouts" in this column; the label already says what is counted.
                if (!app.kilo.i18n.Lang.isEnglish) Text(" 次", Modifier.alignByBaseline(), fontSize = 12.sp, color = c.inkMuted) // i18n: zh only
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr("总容量", "Volume"), style = KiloType.caption, color = c.inkMuted)
            ValueUnit(NumberText.oneDecimal(s.volumeTons), tr("吨", "t"), 22.sp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr("时长", "Time"), style = KiloType.caption, color = c.inkMuted)
            // 45 分钟 / 2.5 小时
            if (s.minutes < 60) ValueUnit("${s.minutes}", tr("分钟", "min"), 22.sp)
            else ValueUnit(NumberText.oneDecimal(s.minutes / 60.0).removeSuffix(".0"), tr("小时", "h"), 22.sp)
        }
    }
}

@Composable
private fun PlanCard(state: TrainingUiState, onEdit: () -> Unit, onFree: () -> Unit) {
    val c = KiloTheme.colors
    val program = state.program ?: return
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(program.name, style = KiloType.cardTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("${program.mode.label} · 每周 ${program.sessionsPerWeek} 次", "${program.mode.label} · ${program.sessionsPerWeek}× a week"), style = KiloType.caption, color = c.inkMuted)
            }
            Text(tr("编辑", "Edit"), Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onEdit).padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 13.sp, color = c.inkMuted)
        }
        // All the routines, wrapping instead of scrolling out of sight.
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            program.routines.forEachIndexed { i, r ->
                if (i > 0 && program.mode == ScheduleMode.ROTATION) Icon(KiloIcons.ArrowRight, null, Modifier.size(16.dp), tint = c.inkMuted)
                val next = r.id == state.nextRoutineId
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(if (next) c.hero else c.background).padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(r.name, fontSize = 14.sp, fontWeight = if (next) FontWeight.Bold else FontWeight.Medium, color = if (next) c.lime else c.ink, maxLines = 1)
                }
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onFree).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("自由训练", "Free workout"), Modifier.weight(1f), style = KiloType.body)
            Icon(KiloIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.inkMuted)
        }
    }
}

@Composable
fun TemplateChooser(onPick: (app.kilo.domain.training.ProgramTemplate) -> Unit, onBlank: () -> Unit, showTitle: Boolean = true) {
    // The picker page already says it in its title bar.
    if (showTitle) Text(tr("选择训练计划", "Choose a training plan"), Modifier.padding(start = 4.dp, top = 4.dp), style = KiloType.section)
    SettingGroup {
        Templates.all.forEachIndexed { i, t ->
            TemplateRow(templateIcon(t.key), t.name, t.summary, t.intro, showDivider = i > 0) { onPick(t) }
        }
        TemplateRow(KiloIcons.Plus, tr("空白计划", "Blank plan"), null, tr("自己挑动作，从零开始", "Pick your own exercises from scratch"), showDivider = true, onClick = onBlank)
    }
}

private fun templateIcon(key: String) = when (key) {
    "ppl" -> KiloIcons.Repeat
    "upper-lower" -> KiloIcons.Layers
    "full-body" -> KiloIcons.User
    "5x5" -> KiloIcons.Zap
    else -> KiloIcons.Dumbbell
}

@Composable
private fun TemplateRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, schedule: String?, intro: String, showDivider: Boolean, onClick: () -> Unit) {
    val c = KiloTheme.colors
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        if (showDivider) Divider(modifier = Modifier.padding(start = 52.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            app.kilo.ui.components.IconTile(icon, size = 38.dp, container = c.limeSoft)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = KiloType.bodyMedium)
                    schedule?.let { Text(it, style = KiloType.caption, color = c.inkMuted, maxLines = 1) }
                }
                if (intro.isNotEmpty()) Text(intro, style = KiloType.caption, color = c.inkMuted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Icon(KiloIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.inkMuted)
        }
    }
}
