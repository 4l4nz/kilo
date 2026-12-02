package app.kilo.ui.food

import app.kilo.i18n.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.DraftItem
import app.kilo.domain.DraftOrigin
import app.kilo.ui.components.LocalUnits
import app.kilo.ui.components.SwipeToDelete
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

@Composable
fun FoodConfirmScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val vm: FoodFlowViewModel = koinViewModel(key = FOOD_FLOW_KEY)
    val state by vm.state.collectAsState()
    val photo = rememberImage(state.photo)
    var gramsFor by remember { mutableStateOf<DraftItem?>(null) }
    var editFor by remember { mutableStateOf<DraftItem?>(null) }
    var addOpen by remember { mutableStateOf(false) }
    val c = KiloTheme.colors

    Box(Modifier.fillMaxSize().background(c.surface)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (photo != null) {
                    Box(Modifier.fillMaxWidth().height(300.dp).background(c.hero)) {
                        Image(photo, contentDescription = tr("餐食照片", "Meal photo"), modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                } else {
                    Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(64.dp))
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .offset(y = if (photo != null) (-24).dp else 0.dp)
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .background(c.surface)
                        .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (state.drafts.isEmpty()) tr("没有食物", "No foods") else tr("识别到 ${state.drafts.size} 种食物", "Found ${state.drafts.size} ${if (state.drafts.size == 1) "food" else "foods"}"),
                            Modifier.weight(1f),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        MealPicker(state.meal, vm::setMeal)
                    }
                    state.drafts.forEach { item ->
                        androidx.compose.runtime.key(item.key) {
                            SwipeToDelete(onDelete = { vm.removeDraft(item.key) }, actionInset = 0.dp) {
                                DraftCard(
                                    item = item,
                                    onStep = { up -> vm.stepDraft(item.key, up) },
                                    onEditGrams = { gramsFor = item },
                                    onEdit = { editFor = item },
                                )
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).clickable(role = Role.Button) { addOpen = true },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(KiloIcons.Plus, null, Modifier.size(16.dp), tint = c.ink)
                        Text(tr("  添加遗漏的食物", "  Add a missed food"), fontSize = 14.sp)
                    }
                }
            }
            ReviseBar(state.ai, onSend = vm::revise, onDismissError = vm::dismissError)
            ConfirmBar(
                kcal = state.total.kcal.roundToInt(),
                macros = tr("蛋白质 ${state.total.proteinG.roundToInt()} · 碳水 ${state.total.carbsG.roundToInt()} · 脂肪 ${state.total.fatG.roundToInt()}", "Protein ${state.total.proteinG.roundToInt()} · carbs ${state.total.carbsG.roundToInt()} · fat ${state.total.fatG.roundToInt()}"),
                mealLabel = state.meal.label,
                enabled = state.drafts.isNotEmpty() && !state.saving && state.ai !is AiPhase.Working,
                onConfirm = { vm.confirm(onSaved) },
            )
        }
        Row(
            Modifier.windowInsetsPadding(WindowInsets.statusBars).fillMaxWidth().height(64.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val overPhoto = photo != null
            CircleIconButton(
                KiloIcons.ChevronLeft, tr("返回", "Back"), onBack,
                container = if (overPhoto) Color(0x8C14161A) else c.surface,
                tint = if (overPhoto) Color.White else c.ink,
                iconSize = 22.dp,
            )
            Text(tr("识别结果", "Result"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (overPhoto) Color.White else c.ink)
        }
    }

    gramsFor?.let { item ->
        GramsDialog(item.name, item.grams, onDismiss = { gramsFor = null }) {
            vm.setDraftGrams(item.key, it)
            gramsFor = null
        }
    }
    editFor?.let { item ->
        DraftEditDialog(item, onDismiss = { editFor = null }) { name, grams, nutrition ->
            vm.replaceDraft(item.key, name, grams, nutrition)
            editFor = null
        }
    }
    if (addOpen) {
        QuickEntryDialog(tr("添加食物", "Add food"), withGrams = true, onDismiss = { addOpen = false }) { name, grams, nutrition ->
            vm.addManualDraft(name, grams, nutrition)
            addOpen = false
        }
    }
}

@Composable
private fun DraftCard(item: DraftItem, onStep: (Boolean) -> Unit, onEditGrams: () -> Unit, onEdit: () -> Unit) {
    val c = KiloTheme.colors
    val low = item.lowConfidence
    val shape = RoundedCornerShape(18.dp)
    val n = item.nutrition
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (low) c.warningBg else c.surfaceMuted)
            .then(if (low) Modifier.border(2.dp, c.carbs, shape) else Modifier)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Nutrition on top: the name has the whole line next to the calories, macros underneath.
        // Tapping it opens the full edit (name, weight, nutrition).
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = tr("修改", "Edit"), onClick = onEdit),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FoodThumb(item.image, size = 44.dp)
            Column(Modifier.weight(1f).alignByBaseline(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    tr("蛋白质 ${n.proteinG.roundToInt()} · 碳水 ${n.carbsG.roundToInt()} · 脂肪 ${n.fatG.roundToInt()}", "Protein ${n.proteinG.roundToInt()} · carbs ${n.carbsG.roundToInt()} · fat ${n.fatG.roundToInt()}"),
                    style = KiloType.caption,
                    color = c.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val u = LocalUnits.current
            ValueUnit(u.energyText(n.kcal), u.energyLabel, 17.sp, Modifier.alignByBaseline())
        }
        // Portion below: status tag and the natural amount next to the gram stepper.
        if (item.grams > 0 || item.amountLabel != null || low || item.origin == DraftOrigin.ESTIMATE) Row(
            Modifier.padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tag(item)
                item.amountLabel?.let {
                    Text(it, Modifier.weight(1f, fill = false), fontSize = 14.sp, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (item.grams > 0) {
                Row(Modifier.height(40.dp).clip(RoundedCornerShape(12.dp)).background(c.surface), verticalAlignment = Alignment.CenterVertically) {
                    CircleIconButton(KiloIcons.Minus, tr("减少", "Less"), { onStep(false) }, size = 40.dp, iconSize = 16.dp, container = Color.Transparent)
                    Box(Modifier.width(60.dp).clickable(role = Role.Button, onClick = onEditGrams), contentAlignment = Alignment.Center) {
                        NumText("${item.grams.roundToInt()} ${if (item.liquid) "ml" else "g"}", 15.sp)
                    }
                    CircleIconButton(KiloIcons.Plus, tr("增加", "More"), { onStep(true) }, size = 40.dp, iconSize = 16.dp, container = Color.Transparent)
                }
            }
        }
    }
}

@Composable
private fun Tag(item: DraftItem) {
    val c = KiloTheme.colors
    val (text, bg, fg) = when {
        item.lowConfidence -> Triple(tr("份量待确认", "Check amount"), c.carbs.copy(alpha = 0.35f), c.warningText)
        item.origin == DraftOrigin.ESTIMATE -> Triple(tr("估算", "Estimate"), c.line, c.inkMuted)
        else -> return
    }
    Box(Modifier.height(20.dp).clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
    }
}

/** "Tell the AI what's wrong": the correction is sent with the photo and the current list. */
@Composable
private fun ReviseBar(ai: AiPhase, onSend: (String) -> Unit, onDismissError: () -> Unit) {
    val c = KiloTheme.colors
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().background(c.surface).padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ai is AiPhase.Failed) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.warningBg).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(ai.message, fontSize = 14.sp, color = c.warningText, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    app.kilo.ui.components.CopyButton(ai.message, color = c.warningText)
                    Spacer(Modifier.weight(1f))
                    Text(tr("关闭", "Close"), Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onDismissError).padding(8.dp), fontSize = 13.sp, color = c.warningText)
                }
            }
        }
        val working = ai is AiPhase.Working
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(c.surfaceMuted).padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (working) {
                    Text(tr("AI 正在修改…", "AI is revising…"), fontSize = 15.sp, color = c.inkMuted)
                } else {
                    androidx.compose.foundation.text.BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, color = c.ink),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(c.ink),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = {
                            if (text.isNotBlank()) { onSend(text); text = "" }
                        }),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (text.isEmpty()) Text(tr("哪里不对？告诉 AI", "Something off? Tell the AI"), fontSize = 15.sp, color = c.inkMuted)
                            inner()
                        },
                    )
                }
            }
            if (working) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 10.dp).size(20.dp), color = c.ink, strokeWidth = 2.dp, trackColor = c.line)
            } else {
                CircleIconButton(
                    KiloIcons.ArrowUp, tr("发送", "Send"), { if (text.isNotBlank()) { onSend(text); text = "" } },
                    size = 40.dp, iconSize = 18.dp,
                    container = if (text.isBlank()) c.line else c.primaryButton,
                    tint = if (text.isBlank()) c.inkMuted else c.onPrimaryButton,
                )
            }
        }
    }
}

@Composable
private fun ConfirmBar(kcal: Int, macros: String, mealLabel: String, enabled: Boolean, onConfirm: () -> Unit) {
    val c = KiloTheme.colors
    Column(Modifier.fillMaxWidth().background(c.surface)) {
        app.kilo.ui.components.Divider(c.line)
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val u = LocalUnits.current
                ValueUnit(u.energyText(kcal), u.energyLabel, 24.sp, unitSize = 13.sp)
                Text(macros, style = KiloType.caption, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PrimaryButton(tr("记录到$mealLabel", "Log to $mealLabel"), onConfirm, enabled = enabled, leading = KiloIcons.Check)
        }
    }
}
