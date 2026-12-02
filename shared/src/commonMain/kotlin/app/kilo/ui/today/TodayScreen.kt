package app.kilo.ui.today

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.data.Meal
import app.kilo.domain.NumberText
import app.kilo.ui.food.AddStart
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Divider
import app.kilo.ui.components.Dot
import app.kilo.ui.components.HeroCard
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.LocalUnits
import dev.chrisbanes.haze.hazeEffect
import app.kilo.ui.components.animatedInt
import app.kilo.ui.components.icon
import app.kilo.ui.components.MacroColumn
import app.kilo.ui.components.MainTab
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PillButton
import app.kilo.ui.components.ProgressRing
import app.kilo.ui.components.SegmentedBar
import app.kilo.ui.components.Sparkline
import app.kilo.ui.components.TabScreen
import app.kilo.ui.components.TaskRow
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun TodayScreen(onOpenSettings: () -> Unit, onOpenTab: (MainTab) -> Unit, onAddFood: (Meal, Int, AddStart) -> Unit) {
    val vm: TodayViewModel = koinViewModel()
    val state by vm.state.collectAsState()
    val tip by vm.tip.collectAsState()
    var weighing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    // Leaving the page (another tab, a pushed screen) comes back to today.
    DisposableEffect(Unit) { onDispose { vm.select(null) } }
    val s = state ?: return
    val swipe = with(LocalDensity.current) { 72.dp.toPx() }
    // The floating AI bar frosts whatever scrolls under it.
    val haze = remember { dev.chrisbanes.haze.HazeState() }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            var dx = 0f
            detectHorizontalDragGestures(
                onDragStart = { dx = 0f },
                onDragEnd = {
                    if (dx > swipe) vm.shift(-1) else if (dx < -swipe) vm.shift(1)
                },
            ) { _, amount -> dx += amount }
        },
    ) {
        TabScreen(
            haze = haze,
            title = s.title,
            supporting = s.dateLabel,
            bottomPadding = 112.dp,
            onHeaderClick = { picking = true },
            actions = {
                if (!s.isToday) PillButton(tr("今天", "Today"), { vm.select(null) }, filled = false)
                CircleIconButton(
                    KiloIcons.User, tr("我的", "Me"), onOpenSettings,
                    container = KiloTheme.colors.hero, tint = KiloTheme.colors.lime,
                )
            },
        ) {
            CalorieHero(s)
            tip?.takeIf { s.isToday }?.let { TipCard(it, onClick = { onOpenTab(MainTab.AI) }) }
            KiloCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 18.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MacroColumn(tr("蛋白质", "Protein"), s.protein.current, s.protein.target, KiloTheme.colors.protein, Modifier.weight(1f))
                    MacroColumn(tr("碳水", "Carbs"), s.carbs.current, s.carbs.target, KiloTheme.colors.carbs, Modifier.weight(1f))
                    MacroColumn(tr("脂肪", "Fat"), s.fat.current, s.fat.target, KiloTheme.colors.fat, Modifier.weight(1f))
                }
            }
            TasksCard(
                state = s,
                onAction = { task ->
                    when (task.action) {
                        TaskAction.WEIGH -> weighing = true
                        TaskAction.ADD_WATER -> vm.addWater()
                        TaskAction.ADD_FOOD -> if (task.done) onOpenTab(MainTab.DIET) else onAddFood(task.meal ?: s.currentMeal, s.epochDay, AddStart.NONE)
                        TaskAction.ACTIVITY -> Unit
                        TaskAction.TRAINING -> onOpenTab(MainTab.TRAINING)
                    }
                },
            )
            WeightCard(s.weight, onClick = { if (s.weight == null) weighing = true else onOpenTab(MainTab.BODY) })
        }
        AiEntryBar(
            haze = haze,
            onOpen = { onOpenTab(MainTab.AI) },
            onCamera = { onAddFood(s.currentMeal, s.epochDay, AddStart.CAMERA) },
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }

    if (picking) {
        DayPickerDialog(s.epochDay, onDismiss = { picking = false }) { day ->
            picking = false
            vm.select(day)
        }
    }

    if (weighing) {
        WeightEntryDialog(
            initialKg = s.weight?.latestKg,
            onDismiss = { weighing = false },
            initialAt = vm.weighInDefault(),
            onSave = { kg, _, at ->
                vm.addWeight(kg, at)
                weighing = false
            },
        )
    }
}

/** AI 每日一句 (PRD TD-09). */
@Composable
private fun TipCard(text: String, onClick: () -> Unit) {
    val c = KiloTheme.colors
    KiloCard(onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).background(c.hero), contentAlignment = Alignment.Center) {
                Icon(KiloIcons.Sparkle, null, Modifier.size(16.dp), tint = c.lime)
            }
            Text(text, Modifier.weight(1f), fontSize = 14.sp, color = c.ink)
        }
    }
}

@Composable
private fun CalorieHero(s: TodayUiState) {
    val c = KiloTheme.colors
    val u = LocalUnits.current
    val e = s.energy
    val over = e.remaining < 0
    HeroCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("热量", "Calories"), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.onHeroMuted)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            ProgressRing(ratio = e.intakeRatio, size = 148.dp, stroke = 14.dp, track = c.heroTrack, progress = c.lime, glow = true) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (over) tr("超出", "Over") else if (s.isToday) tr("还可以吃", "Left") else tr("剩余", "Left"), fontSize = 12.sp, color = c.onHeroMuted)
                    NumText(u.energyText(kotlin.math.abs(animatedInt(e.remaining))), 40.sp, color = if (over) c.burnStrong else c.onHero)
                    Text(u.energyLabel, fontSize = 12.sp, color = c.onHeroMuted)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HeroStat(tr("饮食摄入", "Eaten"), u.energyText(animatedInt(s.intake)), dot = c.lime)
                HeroStat(tr("运动消耗", "Exercise"), animatedInt(s.exercise).let { (if (it > 0) "+" else "") + u.energyText(it) }, dot = c.burnStrong)
                // The plan's budget plus what training and extra movement earned today.
                HeroStat(if (s.isToday) tr("今日预算", "Today's budget") else tr("当天预算", "Day's budget"), u.energyText(animatedInt(e.budgetNow)), dot = null)
            }
        }
        Divider(c.heroTrack)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // The whole day's burn from the morning on, and how far food is below it.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (s.isToday) tr("预计全天消耗", "Projected burn") else tr("全天消耗", "Total burn"), fontSize = 13.sp, color = c.onHeroMuted)
                    ValueUnit(u.energyText(animatedInt(e.projectedDay)), u.energyLabel, 22.sp, color = c.onHero, unitColor = c.onHeroMuted)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val deficit = e.gap >= 0
                    val onTrack = when {
                        e.targetGap > 0 -> e.gap >= e.targetGap
                        e.targetGap < 0 -> e.gap <= e.targetGap
                        else -> true
                    }
                    Text(if (deficit) tr("缺口", "Deficit") else tr("盈余", "Surplus"), fontSize = 13.sp, color = c.onHeroMuted)
                    Row(verticalAlignment = Alignment.Bottom) {
                        NumText(u.energyText(kotlin.math.abs(animatedInt(e.gap))), 22.sp, Modifier.alignByBaseline(), color = if (onTrack) c.lime else c.onHero)
                        if (e.targetGap != 0) {
                            Text(tr(" / 目标 ${u.energyText(kotlin.math.abs(e.targetGap))}", " / goal ${u.energyText(kotlin.math.abs(e.targetGap))}"), Modifier.alignByBaseline(), fontSize = 12.sp, color = c.onHeroMuted)
                        }
                    }
                }
            }
            SegmentedBar(
                segments = listOf(e.bmrDay.toFloat() to c.bmr, e.activityKcal.toFloat() to c.burn, e.trainingKcal.toFloat() to c.burnStrong),
                total = e.projectedDay.toFloat(),
                track = c.heroTrack,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Legend(tr("基础代谢", "BMR"), e.bmrDay, c.bmr)
                Legend(tr("日常活动", "Activity"), e.activityKcal, c.burn)
                Legend(tr("训练", "Training"), e.trainingKcal, c.burnStrong)
            }
        }
    }
}

@Composable
private fun HeroStat(label: String, value: String, dot: Color?) {
    val c = KiloTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (dot != null) {
                Dot(dot)
            } else {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(c.onHeroMuted).padding(1.5.dp).clip(RoundedCornerShape(4.dp)).background(c.hero))
            }
            Text(label, fontSize = 12.sp, color = c.onHeroMuted)
        }
        NumText(value, 22.sp, color = c.onHero)
    }
}

@Composable
private fun Legend(label: String, value: Int, color: Color) {
    val c = KiloTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Text(label, fontSize = 12.sp, color = c.onHeroMuted)
        NumText(LocalUnits.current.energyText(value), 12.sp, color = c.onHero, weight = FontWeight.Medium)
    }
}

@Composable
private fun TasksCard(state: TodayUiState, onAction: (TodayTask) -> Unit) {
    val c = KiloTheme.colors
    KiloCard(padding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (state.isToday) tr("今日待办", "To do today") else tr("当日记录", "Logged that day"), Modifier.weight(1f), style = KiloType.section)
            NumText("${state.doneCount} / ${state.tasks.size}", 14.sp, color = c.inkMuted, weight = FontWeight.Medium)
        }
        state.tasks.forEachIndexed { index, task ->
            val isWater = task.action == TaskAction.ADD_WATER
            TaskRow(
                done = task.done,
                icon = task.meal?.icon ?: when (task.key) {
                    "weigh" -> KiloIcons.Scale
                    "water" -> KiloIcons.GlassWater
                    "training" -> KiloIcons.Dumbbell
                    "steps" -> KiloIcons.Footprints
                    else -> null
                },
                title = task.title,
                subtitle = task.subtitle,
                showDivider = index > 0,
                onClick = { onAction(task) },
                below = when {
                    isWater -> ({ WaterCups(state.waterMl, state.waterGoalMl) })
                    else -> null
                },
            ) {
                when {
                    isWater -> PillButton("+250 ml", { onAction(task) }, filled = false, numeric = true)
                    task.trailingValue != null -> ValueUnit(task.trailingValue, task.trailingUnit.orEmpty(), 15.sp)
                    task.action == TaskAction.WEIGH -> PillButton(tr("记录", "Log"), { onAction(task) })
                    else -> CircleIconButton(KiloIcons.Plus, tr("记录${task.title}", "Log ${task.title}"), { onAction(task) }, size = 36.dp, iconSize = 18.dp, outlined = true)
                }
            }
        }
    }
}

@Composable
private fun WaterCups(ml: Int, goal: Int) {
    val c = KiloTheme.colors
    val cups = 8
    val level = app.kilo.ui.components.sweep(if (goal > 0) (ml.toFloat() * cups / goal).coerceIn(0f, cups.toFloat()) else 0f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(cups) { i ->
            Box(
                Modifier
                    .weight(1f, fill = false)
                    .width(20.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(c.border.copy(alpha = 0.7f)),
            ) {
                val f = (level - i).coerceIn(0f, 1f)
                if (f > 0f) Box(Modifier.fillMaxWidth(f).height(6.dp).background(c.water))
            }
        }
    }
}

@Composable
private fun WeightCard(weight: WeightSummary?, onClick: () -> Unit) {
    val c = KiloTheme.colors
    val u = LocalUnits.current
    KiloCard(onClick = onClick, spacing = 4.dp, padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("体重", "Weight"), Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.inkMuted)
            val change = weight?.weeklyChangeKg
            if (change != null) {
                val down = change < 0
                Icon(if (down) KiloIcons.ArrowDown else KiloIcons.ArrowUp, null, Modifier.size(14.dp), tint = c.positive)
                NumText(u.weightText(kotlin.math.abs(change)), 12.sp, color = c.positive, weight = FontWeight.Medium)
                Text(tr(" 本周", " this week"), fontSize = 12.sp, color = c.positive)
            }
        }
        if (weight == null) {
            Text(tr("记录第一次体重", "Log your first weight"), Modifier.padding(vertical = 12.dp), style = KiloType.bodyMedium)
            return@KiloCard
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ValueUnit(u.weightText(weight.latestKg), u.weightLabel, 30.sp, unitSize = 13.sp)
                Text(
                    buildString {
                        weight.trendKg?.let { append(tr("趋势 ${u.weightText(it)} · ", "Trend ${u.weightText(it)} · ")) }
                        append(tr("目标 ${u.weightText(weight.targetKg)}", "Goal ${u.weightText(weight.targetKg)}"))
                    },
                    fontSize = 12.sp,
                    color = c.inkMuted,
                )
            }
            if (weight.spark.size >= 2) Sparkline(weight.spark, Modifier.width(140.dp).height(44.dp))
        }
    }
}

@Composable
private fun AiEntryBar(haze: dev.chrisbanes.haze.HazeState, onOpen: () -> Unit, onCamera: () -> Unit, modifier: Modifier = Modifier) {
    val c = KiloTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .shadow(14.dp, RoundedCornerShape(30.dp))
            .clip(RoundedCornerShape(30.dp))
            .hazeEffect(
                haze,
                dev.chrisbanes.haze.HazeStyle(
                    backgroundColor = c.surface,
                    // Dark cards are nearly the bar's colour, so it frosts thicker there.
                    tints = listOf(dev.chrisbanes.haze.HazeTint(c.surface.copy(alpha = if (c.isDark) 0.9f else 0.78f))),
                    blurRadius = 24.dp,
                    noiseFactor = 0f,
                ),
            )
            .border(1.dp, if (c.isDark) c.border.copy(alpha = 0.9f) else c.line, RoundedCornerShape(30.dp))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircleIconButton(KiloIcons.Camera, tr("拍照记录", "Log with a photo"), onCamera, container = c.surfaceMuted)
        Text(tr("记录饮食、训练、体重…", "Log food, workouts, weight…"), Modifier.weight(1f), fontSize = 15.sp, color = c.inkMuted)
        CircleIconButton(KiloIcons.Mic, tr("按住说话", "Hold to talk"), onOpen, container = if (c.isDark) c.heroRaised else c.hero, tint = c.lime)
    }
}

/** Pick a day up to today; the picker works in UTC midnights. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPickerDialog(epochDay: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val dayMillis = 86_400_000L
    val today = remember { kotlinx.datetime.Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.toEpochDays() }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = epochDay * dayMillis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / dayMillis <= today
            override fun isSelectableYear(year: Int) = true
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPick((it / dayMillis).toInt()) } ?: onDismiss() }) { Text(tr("确定", "OK")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    ) { DatePicker(state) }
}
