package app.kilo.ui.chat

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.data.ActionPayload
import app.kilo.data.ActionStatus
import app.kilo.data.AiAction
import app.kilo.data.FoodItemPayload
import app.kilo.data.Meal
import app.kilo.data.nutrition
import app.kilo.domain.DateText
import app.kilo.domain.NumberText
import app.kilo.domain.Nutrition
import app.kilo.ui.components.LocalUnits
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Divider
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.food.MealPicker
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

data class CardCallbacks(
    val onConfirm: (AiAction) -> Unit,
    val onCancel: (AiAction) -> Unit,
    val onUndo: (AiAction) -> Unit,
    val onEditGrams: (AiAction, Int, FoodItemPayload) -> Unit,
    val onRemoveItem: (AiAction, Int) -> Unit,
    val onMeal: (AiAction, Meal) -> Unit,
)

/** A record the AI proposed: confirm, edit or cancel while pending; undo after confirming (PRD AI-03, AI-12). */
@Composable
fun ActionCard(action: AiAction, todayEpochDay: Int, callbacks: CardCallbacks) {
    val c = KiloTheme.colors
    val pending = action.status == ActionStatus.PENDING
    val shape = RoundedCornerShape(topStart = 4.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .then(if (pending) Modifier.border(2.dp, c.ink, shape) else Modifier)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (val p = action.payload) {
            is ActionPayload.Food -> FoodBody(action, p, pending, todayEpochDay, callbacks)
            is ActionPayload.Water -> SimpleBody(
                title = tr("饮水", "Water"),
                dateLabel = dateLabel(p.value.epochDay, todayEpochDay),
                status = action.status,
            ) { ValueUnit("+${p.value.ml}", "ml", 22.sp) }
            is ActionPayload.Weight -> SimpleBody(title = tr("体重", "Weight"), dateLabel = p.value.epochDay?.let { dateLabel(it, todayEpochDay) }, status = action.status) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val u = LocalUnits.current
                    ValueUnit(u.weightText(p.value.kg), u.weightLabel, 22.sp, Modifier.alignByBaseline())
                    p.value.bodyFatPct?.let { ValueUnit(NumberText.oneDecimal(it), tr("% 体脂", "% body fat"), 16.sp, Modifier.alignByBaseline()) }
                }
            }
            is ActionPayload.Workout -> SimpleBody(title = p.value.name, dateLabel = dateLabel(p.value.epochDay, todayEpochDay), status = action.status) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    p.value.exercises.forEach { e ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(e.name, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1)
                            Text(
                                e.sets.joinToString(" ") { s ->
                                    when {
                                        s.minutes != null -> tr("${NumberText.oneDecimalTrim(s.minutes)}分", "${NumberText.oneDecimalTrim(s.minutes)} min")
                                        s.sec != null && s.reps == null -> tr("${s.sec}秒", "${s.sec} s")
                                        (s.kg ?: 0.0) > 0 -> "${NumberText.oneDecimalTrim(s.kg!!)}×${s.reps ?: 0}"
                                        else -> "${s.reps ?: 0}"
                                    }
                                },
                                fontSize = 13.sp, color = KiloTheme.colors.inkMuted, maxLines = 2,
                            )
                        }
                    }
                    Text(tr("${p.value.minutes} 分钟 · ${p.value.exercises.sumOf { it.sets.size }} 组", "${p.value.minutes} min · ${p.value.exercises.sumOf { it.sets.size }} sets"), fontSize = 12.sp, color = KiloTheme.colors.inkMuted)
                }
            }
            is ActionPayload.Plan -> SimpleBody(title = p.value.name, dateLabel = null, status = action.status) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        (if (p.value.mode == "WEEK") tr("按星期", "By weekday") else tr("轮换", "Rotation")) + tr(" · 每周 ${p.value.perWeek} 次", " · ${p.value.perWeek}× a week"),
                        fontSize = 13.sp, color = KiloTheme.colors.inkMuted,
                    )
                    p.value.routines.forEach { r ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(listOf(r.name, r.focus).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                r.exercises.joinToString(",") { e -> "${e.name} ${e.sets}×" + (e.sec?.let { tr("${it}秒", "${it} s") } ?: listOfNotNull(e.repsMin, e.repsMax).distinct().joinToString("–")) },
                                fontSize = 12.sp, color = KiloTheme.colors.inkMuted,
                            )
                        }
                    }
                }
            }
        }
        Buttons(action, callbacks)
    }
}

@Composable
private fun FoodBody(action: AiAction, p: ActionPayload.Food, pending: Boolean, today: Int, callbacks: CardCallbacks) {
    val c = KiloTheme.colors
    val food = p.value
    val meal = Meal.parse(food.meal)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pending) {
            MealPicker(meal) { callbacks.onMeal(action, it) }
        } else {
            Text(meal.label, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Text(tr("${food.items.size} 项", "${food.items.size} ${if (food.items.size == 1) "item" else "items"}"), fontSize = 13.sp, color = c.inkMuted)
        dateLabel(food.epochDay, today)?.let { Text(it, fontSize = 13.sp, color = c.inkMuted) }
        Box(Modifier.weight(1f))
        StatusChip(action.status)
    }
    Column {
        food.items.forEachIndexed { index, item ->
            if (index > 0) Divider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .then(if (pending) Modifier.clickable { callbacks.onEditGrams(action, index, item) } else Modifier)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                app.kilo.ui.food.FoodThumb(item.image, size = 36.dp)
                // Name on top, amount underneath, so a long amount never squeezes the name away.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(item.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val grams = item.grams.takeIf { it > 0 }?.let { "${it.roundToInt()} ${if (item.liquid) "ml" else "g"}" }
                    val amount = listOfNotNull(item.amountLabel, grams).distinct().joinToString(" · ")
                    val unsure = (item.confidence ?: 1.0) < 0.6 && pending
                    if (amount.isNotEmpty() || unsure) {
                        Text(
                            listOfNotNull(amount.takeIf { it.isNotEmpty() }, if (unsure) tr("份量待确认", "Check amount") else null).joinToString(" · "),
                            fontSize = 12.sp,
                            color = if (unsure) c.warningText else c.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    NumText(LocalUnits.current.energyText(item.nutrition.kcal), 14.sp, Modifier.alignByBaseline(), weight = FontWeight.Medium)
                    Text(LocalUnits.current.energyLabel, Modifier.alignByBaseline(), fontSize = 12.sp, color = c.inkMuted)
                }
                if (pending) {
                    CircleIconButton(KiloIcons.Close, tr("移除${item.name}", "Remove ${item.name}"), { callbacks.onRemoveItem(action, index) }, size = 32.dp, iconSize = 14.dp, container = Color.Transparent, tint = c.inkMuted)
                }
            }
        }
    }
    val total = food.items.fold(Nutrition.ZERO) { acc, i -> acc + i.nutrition }
    Divider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            tr("蛋白质 ${total.proteinG.roundToInt()} · 碳水 ${total.carbsG.roundToInt()} · 脂肪 ${total.fatG.roundToInt()}", "Protein ${total.proteinG.roundToInt()} · carbs ${total.carbsG.roundToInt()} · fat ${total.fatG.roundToInt()}"),
            Modifier.weight(1f),
            fontSize = 12.sp,
            color = c.inkMuted,
        )
        val u = LocalUnits.current
        // Ends in line with the item calories, which stop short of the remove buttons.
        ValueUnit(u.energyText(total.kcal), u.energyLabel, 18.sp, Modifier.padding(end = if (pending) 40.dp else 0.dp))
    }
}

@Composable
private fun SimpleBody(title: String, dateLabel: String?, status: ActionStatus, value: @Composable () -> Unit) {
    val c = KiloTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        dateLabel?.let { Text(it, fontSize = 13.sp, color = c.inkMuted) }
        Box(Modifier.weight(1f))
        StatusChip(status)
    }
    value()
}

@Composable
private fun StatusChip(status: ActionStatus) {
    val c = KiloTheme.colors
    val (bg, fg) = when (status) {
        ActionStatus.PENDING -> c.warningBg to c.warningText
        ActionStatus.CONFIRMED -> c.limeSoft to c.ink
        ActionStatus.UNDONE, ActionStatus.CANCELLED -> c.line to c.inkMuted
    }
    Row(
        Modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(bg).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (status == ActionStatus.CONFIRMED) Icon(KiloIcons.Check, null, Modifier.size(12.dp), tint = fg)
        Text(status.label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = fg)
    }
}

@Composable
private fun Buttons(action: AiAction, callbacks: CardCallbacks) {
    val c = KiloTheme.colors
    when (action.status) {
        ActionStatus.PENDING -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(tr("取消", "Cancel"), { callbacks.onCancel(action) }, Modifier.weight(1f).height(44.dp))
            PrimaryButton(tr("确认记录", "Confirm"), { callbacks.onConfirm(action) }, Modifier.weight(1f).height(44.dp))
        }
        ActionStatus.CONFIRMED -> Row(
            Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .border(1.5.dp, c.border, RoundedCornerShape(18.dp))
                .clickable(role = Role.Button) { callbacks.onUndo(action) }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(KiloIcons.Undo, null, Modifier.size(14.dp), tint = c.ink)
            Text(tr("撤销", "Undo"), fontSize = 13.sp, color = c.ink)
        }
        ActionStatus.UNDONE, ActionStatus.CANCELLED -> Unit
    }
}

private fun dateLabel(epochDay: Int, today: Int): String? =
    if (epochDay == today) null else DateText.monthDay(LocalDate.fromEpochDays(epochDay))
