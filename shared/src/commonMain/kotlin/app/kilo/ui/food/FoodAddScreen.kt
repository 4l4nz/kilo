package app.kilo.ui.food

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.data.Food
import app.kilo.data.FoodSuggestion
import app.kilo.data.Meal
import app.kilo.domain.FoodMath
import app.kilo.ui.components.LocalUnits
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Divider
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.components.TextFieldCard
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

const val FOOD_FLOW_KEY = "food-flow"

private enum class SuggestTab(val label: String) { RECENT(tr("最近", "Recent")), FREQUENT(tr("常吃", "Frequent")), LIBRARY(tr("食物库", "Library")), MINE(tr("我的", "Mine")) }

@Composable
fun FoodAddScreen(
    token: Long,
    meal: Meal,
    epochDay: Int,
    start: AddStart,
    onClose: () -> Unit,
    onRecognized: () -> Unit,
    onOpenAiSettings: () -> Unit,
) {
    val vm: FoodFlowViewModel = koinViewModel(key = FOOD_FLOW_KEY)
    val state by vm.state.collectAsState()
    val query by vm.queryText.collectAsState()
    val results by vm.results.collectAsState()
    val recent by vm.recent.collectAsState()
    val frequent by vm.frequent.collectAsState()
    val custom by vm.custom.collectAsState()
    val library by vm.library.collectAsState()
    val libraryCategory by vm.libraryCategory.collectAsState()
    var tab by remember { mutableStateOf(SuggestTab.RECENT) }
    var portionFor by remember { mutableStateOf<Food?>(null) }
    var suggestionFor by remember { mutableStateOf<FoodSuggestion?>(null) }
    var quickOpen by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf<String?>(null) }
    val capture = rememberPhotoCapture { bytes -> if (bytes != null) vm.recognizePhoto(bytes, onRecognized) }

    // A route token runs the opening action once: coming back from the confirm page keeps the screen as it was.
    LaunchedEffect(token) {
        if (!vm.begin(token, meal, epochDay)) return@LaunchedEffect
        when (start) {
            AddStart.CAMERA -> capture.takePhoto()
            AddStart.GALLERY -> capture.pickFromGallery()
            AddStart.TEXT -> vm.setDescribing(true)
            AddStart.QUICK -> quickOpen = true
            AddStart.SEARCH, AddStart.NONE -> Unit
        }
    }
    LaunchedEffect(state.notice) {
        val shown = state.notice ?: return@LaunchedEffect
        delay(if (state.noticeIds.isNotEmpty()) 4_000 else 2_200)
        vm.clearNotice(shown)
    }

    val c = KiloTheme.colors
    Box(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CircleIconButton(KiloIcons.Close, tr("关闭", "Close"), onClose, container = c.background, iconSize = 22.dp)
                Text(tr("添加到", "Add to"), style = KiloType.title)
                MealPicker(state.meal, vm::setMeal)
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SearchField(query, vm::setQuery)
                if (query.isNotBlank()) {
                    SearchResults(results, query, onPick = { portionFor = it }, onCreate = { customName = query.trim() })
                } else {
                    ModeGrid(
                        describing = state.describing,
                        onCamera = capture::takePhoto,
                        onGallery = capture::pickFromGallery,
                        onText = { vm.setDescribing(!state.describing) },
                        onQuick = { quickOpen = true },
                    )
                    if (state.describing) {
                        DescribeCard(state.description, vm::setDescription, enabled = state.ai !is AiPhase.Working) { vm.recognizeText(onRecognized) }
                    }
                    when (val ai = state.ai) {
                        is AiPhase.Working -> WorkingCard(ai.photo, vm::cancelAi)
                        is AiPhase.Failed -> FailedCard(ai, onSetup = onOpenAiSettings, onDismiss = vm::dismissError)
                        AiPhase.Idle -> Unit
                    }
                    SegmentedControl(SuggestTab.entries.map { it.label }, tab.ordinal, { tab = SuggestTab.entries[it] })
                    when (tab) {
                        SuggestTab.RECENT -> SuggestionList(recent, tr("还没有记录过食物", "Nothing logged yet"), onOpen = { suggestionFor = it }, onAdd = { vm.addSuggestion(it) })
                        SuggestTab.FREQUENT -> SuggestionList(frequent, tr("记录两次以上的食物会出现在这里", "Foods you log twice or more show up here"), onOpen = { suggestionFor = it }, onAdd = { vm.addSuggestion(it) })
                        SuggestTab.LIBRARY -> {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                app.kilo.data.FoodCategory.entries.forEach { cat ->
                                    app.kilo.ui.training.ChoicePill(cat.label, cat == libraryCategory, { vm.libraryCategory.value = cat })
                                }
                            }
                            FoodList(library, null, onPick = { portionFor = it }, onCreate = null)
                        }
                        SuggestTab.MINE -> FoodList(custom, tr("还没有自定义食物", "No custom foods yet"), onPick = { portionFor = it }, onCreate = { customName = "" })
                    }
                }
            }
        }
        state.notice?.let { notice ->
            app.kilo.ui.components.UndoBar(
                notice,
                if (state.noticeIds.isNotEmpty()) vm::undoAdd else null,
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 10.dp),
            )
        }
    }

    suggestionFor?.let { item ->
        SuggestionDialog(item, onDismiss = { suggestionFor = null }) { grams ->
            vm.addSuggestion(item, grams)
            suggestionFor = null
        }
    }
    portionFor?.let { food ->
        PortionDialog(food, onDismiss = { portionFor = null }) { grams, label ->
            vm.addFood(food, grams, label)
            portionFor = null
        }
    }
    if (quickOpen) {
        QuickEntryDialog(tr("快速记热量", "Quick calories"), withGrams = false, onDismiss = { quickOpen = false }) { name, _, nutrition ->
            vm.addQuick(name, nutrition)
            quickOpen = false
        }
    }
    customName?.let { initial ->
        CustomFoodDialog(initial, onDismiss = { customName = null }) { name, per100, unit, grams ->
            customName = null
            vm.createCustomFood(name, per100, unit, grams) { portionFor = it }
        }
    }
}

@Composable
fun MealPicker(meal: Meal, onPick: (Meal) -> Unit) {
    val c = KiloTheme.colors
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(c.primaryButton)
                .clickable(role = Role.Button) { open = true }
                .padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(meal.label, color = c.onPrimaryButton, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Icon(KiloIcons.ChevronDown, null, Modifier.size(16.dp), tint = c.onPrimaryButton)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = c.surface) {
            Meal.entries.forEach { m ->
                DropdownMenuItem(text = { Text(m.label) }, onClick = {
                    onPick(m)
                    open = false
                })
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val c = KiloTheme.colors
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(18.dp)).background(c.surface).padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(KiloIcons.Search, null, Modifier.size(20.dp), tint = c.inkMuted)
        BasicTextField(
            value = query,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = c.ink),
            cursorBrush = SolidColor(c.ink),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) Text(tr("搜索食物", "Search foods"), fontSize = 15.sp, color = c.inkMuted)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) CircleIconButton(KiloIcons.Close, tr("清除", "Clear"), { onChange("") }, size = 40.dp, iconSize = 18.dp, container = c.surface)
    }
}

@Composable
private fun ModeGrid(describing: Boolean, onCamera: () -> Unit, onGallery: () -> Unit, onText: () -> Unit, onQuick: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ModeTile(tr("拍照识别", "Camera"), KiloIcons.Camera, highlighted = true, selected = false, onClick = onCamera, modifier = Modifier.weight(1f))
        ModeTile(tr("相册", "Gallery"), KiloIcons.Image, highlighted = false, selected = false, onClick = onGallery, modifier = Modifier.weight(1f))
        ModeTile(tr("文字描述", "Describe"), KiloIcons.Pencil, highlighted = false, selected = describing, onClick = onText, modifier = Modifier.weight(1f))
        ModeTile(tr("快速热量", "Quick calories"), KiloIcons.Flame, highlighted = false, selected = false, onClick = onQuick, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ModeTile(label: String, icon: ImageVector, highlighted: Boolean, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = KiloTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .height(80.dp)
            .clip(shape)
            .background(if (highlighted) c.hero else c.surface)
            .then(if (selected) Modifier.border(2.dp, c.ink, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (highlighted) c.lime else c.ink)
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 12.sp, color = if (highlighted) c.onHero else c.ink, maxLines = 1)
    }
}

@Composable
private fun DescribeCard(text: String, onChange: (String) -> Unit, enabled: Boolean, onParse: () -> Unit) {
    val c = KiloTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surface).border(2.dp, c.ink, RoundedCornerShape(22.dp)).padding(bottom = 12.dp, end = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextFieldCard(tr("吃了什么", "What did you eat?"), text, onChange, placeholder = tr("鸡胸肉 150 g，糙米饭半碗，一份蔬菜沙拉", "150 g chicken breast, half a bowl of brown rice, a side salad"), singleLine = false)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PrimaryButton(tr("AI 拆解", "Break down with AI"), onParse, Modifier.height(44.dp), enabled = enabled && text.isNotBlank(), leading = KiloIcons.Sparkle)
        }
    }
}

@Composable
private fun WorkingCard(photo: Boolean, onCancel: () -> Unit) {
    val c = KiloTheme.colors
    KiloCard(padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CircularProgressIndicator(Modifier.size(24.dp), color = c.ink, strokeWidth = 2.5.dp, trackColor = c.line)
            Text(if (photo) tr("正在识别照片…", "Reading the photo…") else tr("正在拆解…", "Breaking it down…"), Modifier.weight(1f), style = KiloType.bodyMedium)
            Text(tr("取消", "Cancel"), Modifier.clickable(role = Role.Button, onClick = onCancel).padding(8.dp), color = c.inkMuted, fontSize = 14.sp)
        }
    }
}

@Composable
private fun FailedCard(ai: AiPhase.Failed, onSetup: () -> Unit, onDismiss: () -> Unit) {
    val c = KiloTheme.colors
    KiloCard(color = c.warningBg, spacing = 12.dp, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        Text(ai.message, color = c.warningText, style = KiloType.body)
        app.kilo.ui.components.CopyButton(ai.message, Modifier.padding(start = 0.dp), color = c.warningText)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (ai.needsSetup) PrimaryButton(tr("去设置模型", "Set up a model"), onSetup, Modifier.weight(1f).height(44.dp))
            SecondaryButton(tr("知道了", "Got it"), onDismiss, Modifier.weight(1f).height(44.dp))
        }
    }
}

@Composable
private fun SearchResults(results: List<Food>, query: String, onPick: (Food) -> Unit, onCreate: () -> Unit) {
    FoodList(results, null, onPick, onCreate = onCreate, createLabel = tr("创建「${query.trim()}」", "Create “${query.trim()}”"))
}

@Composable
private fun FoodList(foods: List<Food>, empty: String?, onPick: (Food) -> Unit, onCreate: (() -> Unit)?, createLabel: String = tr("新建自定义食物", "New custom food")) {
    val c = KiloTheme.colors
    val u = LocalUnits.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surface).padding(start = 16.dp, end = 8.dp)) {
        if (foods.isEmpty() && empty != null) {
            app.kilo.ui.components.EmptyState(KiloIcons.Utensils, empty, compact = true)
        }
        foods.forEachIndexed { index, food ->
            if (index > 0) Divider()
            val unitLine = if (food.unitLabel != null && food.unitGrams != null) {
                "${food.unitLabel} · ${food.unitGrams.roundToInt()} ${food.unitSuffix} · ${u.energyWithUnit(FoodMath.forGrams(food.per100, food.unitGrams).kcal)}"
            } else {
                "100 ${food.unitSuffix} · ${u.energyWithUnit(food.per100.kcal)}"
            }
            ListRow(food.name, unitLine, onOpen = { onPick(food) }, onAdd = { onPick(food) }, image = food.image)
        }
        if (onCreate == null) return@Column
        if (foods.isNotEmpty() || empty != null) Divider()
        Row(
            Modifier.fillMaxWidth().height(52.dp).clickable(role = Role.Button, onClick = onCreate),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(KiloIcons.Plus, null, Modifier.size(18.dp), tint = c.ink)
            Text(createLabel, fontSize = 14.sp, color = c.ink)
        }
    }
}

@Composable
private fun SuggestionList(items: List<FoodSuggestion>, empty: String, onOpen: (FoodSuggestion) -> Unit, onAdd: (FoodSuggestion) -> Unit) {
    val c = KiloTheme.colors
    val u = LocalUnits.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surface).padding(start = 16.dp, end = 8.dp)) {
        if (items.isEmpty()) app.kilo.ui.components.EmptyState(KiloIcons.History, empty, compact = true)
        items.forEachIndexed { index, s ->
            if (index > 0) Divider()
            val amount = listOfNotNull(s.amountLabel, s.grams?.let { "${it.roundToInt()} g" }).joinToString(" · ")
            ListRow(s.name, listOf(amount, u.energyWithUnit(s.nutrition.kcal)).filter { it.isNotEmpty() }.joinToString(" · "), onOpen = { onOpen(s) }, onAdd = { onAdd(s) }, image = s.image)
        }
    }
}

@Composable
private fun ListRow(title: String, subtitle: String, onOpen: () -> Unit, onAdd: () -> Unit, image: String? = null) {
    val c = KiloTheme.colors
    // The row opens the amount first; only the plus logs it in one tap.
    Row(
        Modifier.fillMaxWidth().height(62.dp).clickable(onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FoodThumb(image, size = 42.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = KiloType.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = KiloType.caption, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CircleIconButton(KiloIcons.Plus, tr("添加$title", "Add $title"), onAdd, container = c.surfaceMuted, iconSize = 18.dp)
        Spacer(Modifier.width(0.dp))
    }
}
