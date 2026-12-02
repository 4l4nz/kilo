package app.kilo.ui.diet

import app.kilo.i18n.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.data.FoodEntry
import app.kilo.data.Meal
import app.kilo.domain.MealPlanner
import app.kilo.domain.NumberText
import app.kilo.ui.components.UndoBar
import app.kilo.ui.components.LocalUnits
import app.kilo.ui.components.IconTile
import app.kilo.ui.components.SwipeToDelete
import androidx.compose.runtime.key
import app.kilo.ui.components.icon
import app.kilo.domain.Nutrition
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Divider
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.MacroColumn
import app.kilo.ui.components.MacroHint
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PillButton
import app.kilo.ui.components.ProgressRing
import app.kilo.ui.components.ProgressTrack
import app.kilo.ui.components.TabScreen
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.food.AddStart
import app.kilo.ui.food.EntryEditDialog
import app.kilo.ui.food.rememberStoredPhoto
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

@Composable
fun DietScreen(onAddFood: (Meal, Int, AddStart) -> Unit) {
    val vm: DietViewModel = koinViewModel()
    val s by vm.state.collectAsState()
    var editing by remember { mutableStateOf<FoodEntry?>(null) }
    val undo by vm.undo.collectAsState()
    val c = KiloTheme.colors
    androidx.compose.runtime.LaunchedEffect(undo) {
        val shown = undo ?: return@LaunchedEffect
        kotlinx.coroutines.delay(5_000)
        vm.dismissUndo(shown)
    }

    Box(Modifier.fillMaxSize()) {
    TabScreen(
        title = tr("饮食", "Diet"),
        supporting = s.dateLabel,
        actions = {
            CircleIconButton(KiloIcons.ChevronLeft, tr("上一周", "Previous week"), { vm.shiftWeek(-1) })
            CircleIconButton(KiloIcons.ChevronRight, tr("下一周", "Next week"), { vm.shiftWeek(1) })
            CircleIconButton(
                KiloIcons.Plus, tr("添加食物", "Add food"),
                { onAddFood(s.focusMeal ?: Meal.SNACK, s.selectedDay, AddStart.NONE) },
                container = c.hero, tint = c.lime,
            )
        },
    ) {
        WeekStrip(s.week, vm::select)
        SummaryCard(s)
        s.meals.forEach { group ->
            MealCard(
                group = group,
                expanded = group.entries.isEmpty() && group.meal == s.focusMeal,
                onAdd = { start -> onAddFood(group.meal, s.selectedDay, start) },
                onEdit = { editing = it },
                onDelete = { vm.deleteEntry(it) },
            )
        }
        WaterCard(s.waterMl, s.waterGoalMl, onAdd = { vm.addWater() }, onRemove = { vm.removeWater() })
    }
    // Deleting is one tap, so it can be taken back for a few seconds.
    androidx.compose.animation.AnimatedVisibility(
        visible = undo != null,
        // Lifted clear of the AI button that rises out of the tab bar.
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp),
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 },
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it / 2 },
    ) {
        var last by remember { mutableStateOf("") }
        undo?.let { last = tr("已删除 ${it.name}", "Deleted ${it.name}") }
        UndoBar(last, vm::undoDelete)
    }
    }

    editing?.let { entry ->
        EntryEditDialog(
            entry = entry,
            onDismiss = { editing = null },
            onSave = { grams, meal ->
                vm.updateEntry(entry.id, grams, meal)
                editing = null
            },
            onDelete = {
                vm.deleteEntry(entry)
                editing = null
            },
        )
    }
}

@Composable
private fun WeekStrip(days: List<WeekDay>, onSelect: (Int) -> Unit) {
    val c = KiloTheme.colors
    androidx.compose.foundation.layout.BoxWithConstraints {
    val gap = 4.dp
    val cell = (maxWidth - gap * (days.size - 1).coerceAtLeast(0)) / days.size.coerceAtLeast(1)
    val selectedIndex = days.indexOfFirst { it.selected }
    // The dark pill slides to the picked day.
    val x by androidx.compose.animation.core.animateDpAsState(
        (cell + gap) * selectedIndex.coerceAtLeast(0),
        androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 500f),
        label = "day",
    )
    if (selectedIndex >= 0) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset(x = x).width(cell).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(c.hero))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
        days.forEach { day ->
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .clickable(enabled = !day.isFuture, role = Role.Tab) { onSelect(day.epochDay) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(day.weekday, fontSize = 12.sp, color = if (day.selected) c.onHeroMuted else c.inkMuted)
                val over = (day.ratio ?: 0f) > 1f
                ProgressRing(
                    ratio = day.ratio ?: 0f,
                    size = 34.dp,
                    stroke = 3.5.dp,
                    track = if (day.selected) c.heroTrack else c.line,
                    progress = if (day.selected) c.lime else c.ink,
                    overColor = c.burn,
                ) {
                    NumText(
                        "${day.dayOfMonth}",
                        12.sp,
                        color = when {
                            day.selected -> c.lime
                            day.isFuture -> c.inkMuted
                            over -> c.burn
                            else -> c.ink
                        },
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun SummaryCard(s: DietUiState) {
    val c = KiloTheme.colors
    val u = LocalUnits.current
    KiloCard(spacing = 14.dp) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("已摄入", "Eaten"), style = KiloType.label, color = c.inkMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumText(u.energyText(app.kilo.ui.components.animatedInt(s.intake)), 34.sp, Modifier.alignByBaseline())
                    NumText("/ ${u.energyText(s.budget)} ${u.energyLabel}", 14.sp, Modifier.alignByBaseline(), color = c.inkMuted, weight = FontWeight.Medium)
                }
            }
            val over = s.remaining < 0
            Box(
                Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(if (over) c.warningBg else c.limeSoft).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (if (over) tr("超出 ", "Over ") else tr("还可以吃 ", "Left ")) + u.energyText(kotlin.math.abs(s.remaining)),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (over) c.warningText else c.ink,
                )
            }
        }
        ProgressTrack(if (s.budget > 0) s.intake.toFloat() / s.budget else 0f, if (s.remaining < 0) c.burnStrong else c.ink, height = 10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MacroColumn(tr("蛋白质", "Protein"), s.protein.current, s.protein.target, c.protein, Modifier.weight(1f))
            MacroColumn(tr("碳水", "Carbs"), s.carbs.current, s.carbs.target, c.carbs, Modifier.weight(1f))
            MacroColumn(tr("脂肪", "Fat"), s.fat.current, s.fat.target, c.fat, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MealCard(group: MealGroup, expanded: Boolean, onAdd: (AddStart) -> Unit, onEdit: (FoodEntry) -> Unit, onDelete: (FoodEntry) -> Unit) {
    val c = KiloTheme.colors
    val photo = rememberStoredPhoto(group.photoPath)
    val u = LocalUnits.current
    KiloCard(padding = PaddingValues(start = 18.dp, end = 12.dp, top = 12.dp, bottom = if (group.entries.isEmpty() && !expanded) 12.dp else 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (photo != null) {
                Image(photo, tr("${group.meal.label}照片", "${group.meal.label} photo"), Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
            } else {
                IconTile(group.meal.icon, size = 40.dp)
            }
            Text(group.meal.label, style = KiloType.cardTitle)
            group.timeLabel?.let { NumText(it, 12.sp, color = c.inkMuted, weight = FontWeight.Medium) }
            Box(Modifier.weight(1f))
            val recommended = group.recommended
            when {
                group.entries.isNotEmpty() -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    NumText(u.energyText(group.kcal), 16.sp, Modifier.alignByBaseline())
                    NumText(
                        "/ ${u.energyText(MealPlanner.roundKcal(group.planned.kcal))}",
                        12.sp,
                        Modifier.alignByBaseline(),
                        color = c.inkMuted,
                        weight = FontWeight.Medium,
                    )
                    Text(u.energyLabel, Modifier.alignByBaseline(), fontSize = 12.sp, color = c.inkMuted)
                }
                recommended != null && recommended.kcal >= 1 -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tr("建议", "Suggested"), Modifier.alignByBaseline(), fontSize = 12.sp, color = c.inkMuted)
                    NumText(u.energyText(MealPlanner.roundKcal(recommended.kcal)), 15.sp, Modifier.alignByBaseline())
                    Text(u.energyLabel, Modifier.alignByBaseline(), fontSize = 12.sp, color = c.inkMuted)
                }
                recommended != null -> Text(tr("今日预算已用完", "Today's budget is used up"), fontSize = 12.sp, color = c.inkMuted)
                else -> Unit
            }
            if (!expanded || group.entries.isNotEmpty()) {
                CircleIconButton(KiloIcons.Plus, tr("添加${group.meal.label}", "Add to ${group.meal.label}"), { onAdd(AddStart.NONE) }, size = 36.dp, iconSize = 18.dp, outlined = true)
            }
        }
        val recommendedMacros = group.recommended?.takeIf { group.entries.isEmpty() && it.kcal >= 1 }
        if (recommendedMacros != null) {
            MacroHint(recommendedMacros, Modifier.padding(top = if (expanded) 6.dp else 2.dp))
        }
        if (group.entries.isNotEmpty()) {
            Column(Modifier.padding(top = 6.dp)) {
                group.entries.forEach { entry ->
                    key(entry.id) {
                        Divider()
                        SwipeToDelete(onDelete = { onDelete(entry) }, actionInset = 4.dp) {
                            // Calories end where the meal total above ends, clear of the add button.
                            Row(
                                Modifier.fillMaxWidth().height(48.dp).clickable { onEdit(entry) }.padding(end = 46.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    Text(entry.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    val amount = entry.amountLabel ?: entry.grams?.let { "${it.roundToInt()} g" }
                                    if (amount != null) {
                                        Text(" · $amount", Modifier.widthIn(max = 110.dp), fontSize = 14.sp, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Row(Modifier.padding(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    NumText(u.energyText(entry.kcal), 14.sp, Modifier.alignByBaseline(), weight = FontWeight.Medium)
                                    Text(u.energyLabel, Modifier.alignByBaseline(), fontSize = 12.sp, color = c.inkMuted)
                                }
                            }
                        }
                    }
                }
            }
        } else if (expanded) {
            Row(Modifier.padding(top = 12.dp, end = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile(tr("拍照", "Photo"), KiloIcons.Camera, highlighted = true, Modifier.weight(1f)) { onAdd(AddStart.CAMERA) }
                QuickTile(tr("描述", "Describe"), KiloIcons.Pencil, highlighted = false, Modifier.weight(1f)) { onAdd(AddStart.TEXT) }
                QuickTile(tr("搜索", "Search"), KiloIcons.Search, highlighted = false, Modifier.weight(1f)) { onAdd(AddStart.SEARCH) }
                QuickTile(tr("快速", "Quick"), KiloIcons.Flame, highlighted = false, Modifier.weight(1f)) { onAdd(AddStart.QUICK) }
            }
        }
    }
}

@Composable
private fun QuickTile(label: String, icon: ImageVector, highlighted: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = KiloTheme.colors
    Column(
        modifier
            .height(72.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (highlighted) c.hero else c.surfaceMuted)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (highlighted) c.lime else c.ink)
        Text(label, Modifier.padding(top = 6.dp), fontSize = 12.sp, color = if (highlighted) c.onHero else c.ink)
    }
}

@Composable
private fun WaterCard(ml: Int, goal: Int, onAdd: () -> Unit, onRemove: () -> Unit) {
    val c = KiloTheme.colors
    val cups = 8
    // Water rises cup by cup, part-filling the last one.
    val level = app.kilo.ui.components.sweep(if (goal > 0) (ml.toFloat() * cups / goal).coerceIn(0f, cups.toFloat()) else 0f)
    KiloCard(spacing = 12.dp, padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("饮水", "Water"), Modifier.weight(1f), style = KiloType.cardTitle)
            NumText(NumberText.grouped(ml), 16.sp)
            NumText(" / ${NumberText.grouped(goal)} ml", 13.sp, color = c.inkMuted, weight = FontWeight.Medium)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(cups) { i ->
                    Box(
                        Modifier
                            .weight(1f, fill = false)
                            .width(22.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp, bottomStart = 8.dp, bottomEnd = 8.dp))
                            .background(c.border.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        val f = (level - i).coerceIn(0f, 1f)
                        if (f > 0f) Box(Modifier.fillMaxWidth().fillMaxHeight(f).background(c.water))
                    }
                }
            }
            if (ml > 0) CircleIconButton(KiloIcons.Minus, tr("撤销一杯", "Remove a glass"), onRemove, size = 36.dp, iconSize = 18.dp, outlined = true)
            PillButton("+250 ml", onAdd, numeric = true)
        }
    }
}
