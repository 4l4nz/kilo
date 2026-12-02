package app.kilo.ui.food

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.data.Food
import app.kilo.data.FoodEntry
import app.kilo.data.Meal
import app.kilo.domain.FoodMath
import app.kilo.domain.Nutrition
import app.kilo.ui.components.LocalUnits
import app.kilo.ui.components.NumberFieldRow
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlin.math.roundToInt
import kotlinx.datetime.toLocalDateTime

@Composable
fun KiloDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    dismissText: String = tr("取消", "Cancel"),
    /** A small action beside the title, such as delete, kept away from the two main buttons. */
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    app.kilo.ui.components.DialogFrame(onDismiss, Modifier.heightIn(max = 640.dp), spacing = 14.dp, scrollable = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = KiloType.title, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            headerAction?.invoke()
        }
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(dismissText, onDismiss, Modifier.weight(1f).height(52.dp))
            PrimaryButton(confirmText, onConfirm, Modifier.weight(1f).height(52.dp), enabled = confirmEnabled)
        }
    }
}

@Composable
private fun NutritionPreview(n: Nutrition) {
    val c = KiloTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceMuted).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            tr("蛋白质 ${n.proteinG.roundToInt()} · 碳水 ${n.carbsG.roundToInt()} · 脂肪 ${n.fatG.roundToInt()}", "Protein ${n.proteinG.roundToInt()} · carbs ${n.carbsG.roundToInt()} · fat ${n.fatG.roundToInt()}"),
            Modifier.weight(1f),
            style = KiloType.caption,
            color = c.inkMuted,
        )
        val u = LocalUnits.current
        ValueUnit(u.energyText(n.kcal), u.energyLabel, 18.sp)
    }
}

private fun String.num(): Double? = toDoubleOrNull()?.takeIf { it >= 0 }

private fun trim(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else ((value * 10).roundToInt() / 10.0).toString()

/** Pick an amount of a library food. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PortionDialog(food: Food, onDismiss: () -> Unit, onAdd: (grams: Double, label: String?) -> Unit) {
    val first = food.units.firstOrNull()
    var grams by remember { mutableStateOf(trim(first?.grams ?: 100.0)) }
    var label by remember { mutableStateOf(first?.label) }
    val g = grams.num()?.takeIf { it > 0 && it <= 3000 }
    KiloDialog(
        title = food.name,
        onDismiss = onDismiss,
        confirmText = tr("添加", "Add"),
        confirmEnabled = g != null,
        onConfirm = { g?.let { onAdd(it, label) } },
    ) {
        if (food.image != null || food.note != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (food.image != null) FoodThumb(food.image, size = 64.dp)
                food.note?.let { Text(it, Modifier.weight(1f), style = KiloType.caption, color = KiloTheme.colors.inkMuted) }
            }
        }
        val choices = portionChoices(food.units)
        if (choices.isNotEmpty()) {
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                choices.forEach { choice ->
                    Chip(
                        text = choice.label,
                        selected = label == choice.label && grams.num() == choice.grams,
                        onClick = {
                            grams = trim(choice.grams)
                            label = choice.label
                        },
                    )
                }
            }
        }
        NumberFieldRow(tr("重量", "Amount"), grams, { grams = it; label = null }, food.unitSuffix, container = KiloTheme.colors.surfaceMuted, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
        NutritionPreview(FoodMath.forGrams(food.per100, g ?: 0.0))
    }
}

/**
 * The servings to offer: each of the food's own, then half and double of the default one when its
 * label reads "1 <量词>" ("1 碗" → "半碗", "2 碗"); "1 份(2 片)" and "半个" get no multiples.
 */
internal fun portionChoices(units: List<app.kilo.data.FoodUnit>): List<app.kilo.data.FoodUnit> {
    val own = units.distinctBy { it.label }
    val default = own.firstOrNull() ?: return emptyList()
    val word = Regex("^1 (\\S+)$").find(default.label)?.groupValues?.get(1)
    // The labels come from the food's data, so they follow its language rather than the app's.
    val chinese = word != null && word.any { it.code in 0x4E00..0x9FFF }
    val multiples = when {
        word == null -> emptyList()
        chinese -> listOf(
            app.kilo.data.FoodUnit("半$word", default.grams / 2), // i18n: zh only
            app.kilo.data.FoodUnit("2 $word", default.grams * 2),
        )
        else -> listOf(
            app.kilo.data.FoodUnit("½ $word", default.grams / 2),
            app.kilo.data.FoodUnit("2 ${englishPlural(word)}", default.grams * 2),
        )
    }
    return own + multiples.filter { m -> own.none { it.label == m.label } }
}

/** "slice" → "slices", "glass" → "glasses", "patty" → "patties". */
internal fun englishPlural(word: String): String = when {
    word.endsWith("s") || word.endsWith("x") || word.endsWith("ch") || word.endsWith("sh") -> word + "es"
    word.endsWith("y") && word.length > 1 && word[word.length - 2] !in "aeiou" -> word.dropLast(1) + "ies"
    else -> word + "s"
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = KiloTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .height(36.dp)
            .clip(shape)
            .then(if (selected) Modifier.background(c.primaryButton) else Modifier.border(1.5.dp, c.border, shape))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (selected) c.onPrimaryButton else c.ink)
    }
}

/** Calories only, macros optional (PRD FD-06); also used for "add a missed food" on the confirm page. */
@Composable
fun QuickEntryDialog(
    title: String,
    withGrams: Boolean,
    onDismiss: () -> Unit,
    onAdd: (name: String, grams: Double?, nutrition: Nutrition) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var grams by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    val u = LocalUnits.current
    // Typed in the display unit, kept in kcal.
    val k = kcal.num()?.let(u::kcal)?.takeIf { it > 0 && it < 10_000 }
    val muted = KiloTheme.colors.surfaceMuted
    KiloDialog(
        title = title,
        onDismiss = onDismiss,
        confirmText = tr("添加", "Add"),
        confirmEnabled = k != null && (!withGrams || name.isNotBlank()),
        onConfirm = {
            k?.let { onAdd(name.trim(), grams.num(), Nutrition(it, protein.num() ?: 0.0, carbs.num() ?: 0.0, fat.num() ?: 0.0)) }
        },
    ) {
        if (withGrams) {
            TextFieldCard(tr("名称", "Name"), name, { name = it }, placeholder = tr("食物名", "Food name"), container = muted)
            NumberFieldRow(tr("重量", "Amount"), grams, { grams = it }, "g", container = muted)
            NumberFieldRow(tr("热量", "Calories"), kcal, { kcal = it }, u.energyLabel, container = muted)
        } else {
            // Calories are what this dialog is for: start there, the name is optional.
            NumberFieldRow(tr("热量", "Calories"), kcal, { kcal = it }, u.energyLabel, container = muted, autoFocus = true)
            TextFieldCard(tr("名称", "Name"), name, { name = it }, placeholder = tr("快速记录", "Quick entry"), container = muted)
        }
        NumberFieldRow(tr("蛋白质", "Protein"), protein, { protein = it }, "g", container = muted)
        NumberFieldRow(tr("碳水", "Carbs"), carbs, { carbs = it }, "g", container = muted)
        NumberFieldRow(tr("脂肪", "Fat"), fat, { fat = it }, "g", container = muted, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
    }
}

/** A food of the user's own, described per 100 g (PRD FD-07). */
@Composable
fun CustomFoodDialog(initialName: String, onDismiss: () -> Unit, onCreate: (String, Nutrition, String?, Double?) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("") }
    var unitGrams by remember { mutableStateOf("") }
    val u = LocalUnits.current
    val k = kcal.num()?.let(u::kcal)?.takeIf { it < 1_000 }
    val muted = KiloTheme.colors.surfaceMuted
    KiloDialog(
        title = tr("自定义食物", "Custom food"),
        onDismiss = onDismiss,
        confirmText = tr("保存", "Save"),
        confirmEnabled = name.isNotBlank() && k != null,
        onConfirm = {
            k?.let {
                onCreate(name, Nutrition(it, protein.num() ?: 0.0, carbs.num() ?: 0.0, fat.num() ?: 0.0), unit.takeIf { u -> u.isNotBlank() }, unitGrams.num())
            }
        },
    ) {
        TextFieldCard(tr("名称", "Name"), name, { name = it }, placeholder = tr("食物名", "Food name"), container = muted)
        Text(tr("每 100 g", "Per 100 g"), Modifier.padding(start = 4.dp, top = 4.dp), style = KiloType.label, color = KiloTheme.colors.inkMuted)
        NumberFieldRow(tr("热量", "Calories"), kcal, { kcal = it }, u.energyLabel, container = muted)
        NumberFieldRow(tr("蛋白质", "Protein"), protein, { protein = it }, "g", container = muted)
        NumberFieldRow(tr("碳水", "Carbs"), carbs, { carbs = it }, "g", container = muted)
        NumberFieldRow(tr("脂肪", "Fat"), fat, { fat = it }, "g", container = muted)
        Text(tr("常用份量", "Usual serving"), Modifier.padding(start = 4.dp, top = 4.dp), style = KiloType.label, color = KiloTheme.colors.inkMuted)
        TextFieldCard(tr("单位", "Unit"), unit, { unit = it }, placeholder = tr("1 碗", "1 bowl"), container = muted)
        NumberFieldRow(tr("每份重量", "Grams per serving"), unitGrams, { unitGrams = it }, "g", container = muted, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
    }
}

/** Log a recent or frequent food again, at the same or another weight. */
@Composable
fun SuggestionDialog(item: app.kilo.data.FoodSuggestion, onDismiss: () -> Unit, onAdd: (grams: Double?) -> Unit) {
    val base = item.grams?.takeIf { it > 0 }
    var grams by remember { mutableStateOf(base?.let(::trim).orEmpty()) }
    val g = grams.num()?.takeIf { it > 0 && it <= 3000 }
    KiloDialog(
        title = item.name,
        onDismiss = onDismiss,
        confirmText = tr("添加", "Add"),
        confirmEnabled = base == null || g != null,
        onConfirm = { onAdd(if (base != null) g else null) },
    ) {
        if (base != null) {
            val same = g != null && kotlin.math.abs(g - base) < 0.5
            NumberFieldRow(item.amountLabel?.takeIf { same } ?: tr("重量", "Amount"), grams, { grams = it }, "g", container = KiloTheme.colors.surfaceMuted, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
            NutritionPreview(item.nutrition.scaled((g ?: 0.0) / base))
        } else {
            item.amountLabel?.let { Text(it, style = KiloType.caption, color = KiloTheme.colors.inkMuted) }
            NutritionPreview(item.nutrition)
        }
    }
}

/** Type an exact weight for a draft on the confirm page. */
@Composable
fun GramsDialog(name: String, grams: Double, onDismiss: () -> Unit, onSet: (Double) -> Unit) {
    var text by remember { mutableStateOf(trim(grams)) }
    val g = text.num()?.takeIf { it > 0 && it <= 3000 }
    KiloDialog(title = name, onDismiss = onDismiss, confirmText = tr("确定", "OK"), confirmEnabled = g != null, onConfirm = { g?.let(onSet) }) {
        NumberFieldRow(tr("重量", "Amount"), text, { text = it }, "g", container = KiloTheme.colors.surfaceMuted, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
    }
}

/** Edit or delete a logged food. */
@Composable
fun EntryEditDialog(entry: FoodEntry, onDismiss: () -> Unit, onSave: (Double?, Meal) -> Unit, onDelete: () -> Unit) {
    var grams by remember { mutableStateOf(entry.grams?.let(::trim).orEmpty()) }
    var meal by remember { mutableStateOf(entry.meal) }
    val g = grams.num()?.takeIf { it > 0 && it <= 3000 }
    val factor = if (entry.grams != null && entry.grams > 0 && g != null) g / entry.grams else 1.0
    KiloDialog(
        title = entry.name,
        onDismiss = onDismiss,
        confirmText = tr("保存", "Save"),
        confirmEnabled = entry.grams == null || g != null,
        onConfirm = { onSave(g, meal) },
        // Delete sits by the title, not where 取消 usually is, so a dismissing tap never deletes.
        headerAction = {
            app.kilo.ui.components.CircleIconButton(
                app.kilo.ui.theme.KiloIcons.Trash, tr("删除", "Delete"), onDelete,
                size = 40.dp, iconSize = 18.dp, container = KiloTheme.colors.surfaceMuted, tint = KiloTheme.colors.danger,
            )
        },
    ) {
        SegmentedControl(
            options = Meal.entries.map { it.label },
            selectedIndex = Meal.entries.indexOf(meal),
            onSelect = { meal = Meal.entries[it] },
        )
        if (entry.grams != null) NumberFieldRow(tr("重量", "Amount"), grams, { grams = it }, "g", container = KiloTheme.colors.surfaceMuted, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
        NutritionPreview(Nutrition(entry.kcal, entry.proteinG, entry.carbsG, entry.fatG).scaled(factor))
        val time = entry.createdAt.toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).time
        Text(tr("${app.kilo.domain.DateText.clock(time)} 记录 · 来自${entry.source.label}", "Logged ${app.kilo.domain.DateText.clock(time)} · via ${entry.source.label}"), style = KiloType.caption, color = KiloTheme.colors.inkMuted)
    }
}

/** Correct a recognized food by hand: name, weight and what this portion contains. */
@Composable
fun DraftEditDialog(item: app.kilo.domain.DraftItem, onDismiss: () -> Unit, onSave: (name: String, grams: Double, nutrition: Nutrition) -> Unit) {
    val n = item.nutrition
    val u = LocalUnits.current
    var name by remember { mutableStateOf(item.name) }
    var grams by remember { mutableStateOf(if (item.grams > 0) trim(item.grams) else "") }
    var kcal by remember { mutableStateOf(trim(u.energy(n.kcal).toDouble())) }
    var protein by remember { mutableStateOf(trim(n.proteinG.roundToInt().toDouble())) }
    var carbs by remember { mutableStateOf(trim(n.carbsG.roundToInt().toDouble())) }
    var fat by remember { mutableStateOf(trim(n.fatG.roundToInt().toDouble())) }
    val g = grams.num()?.takeIf { it <= 3000 } ?: 0.0
    val k = kcal.num()?.let(u::kcal)?.takeIf { it < 10_000 }
    val muted = KiloTheme.colors.surfaceMuted
    KiloDialog(
        title = tr("修改食物", "Edit food"),
        onDismiss = onDismiss,
        confirmText = tr("保存", "Save"),
        confirmEnabled = name.isNotBlank() && k != null,
        onConfirm = { k?.let { onSave(name, g, Nutrition(it, protein.num() ?: 0.0, carbs.num() ?: 0.0, fat.num() ?: 0.0)) } },
    ) {
        TextFieldCard(tr("名称", "Name"), name, { name = it }, container = muted)
        NumberFieldRow(tr("重量", "Amount"), grams, { grams = it }, if (item.liquid) "ml" else "g", container = muted)
        NumberFieldRow(tr("热量", "Calories"), kcal, { kcal = it }, u.energyLabel, container = muted)
        NumberFieldRow(tr("蛋白质", "Protein"), protein, { protein = it }, "g", container = muted)
        NumberFieldRow(tr("碳水", "Carbs"), carbs, { carbs = it }, "g", container = muted)
        NumberFieldRow(tr("脂肪", "Fat"), fat, { fat = it }, "g", container = muted, imeAction = androidx.compose.ui.text.input.ImeAction.Done)
    }
}
