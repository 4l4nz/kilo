package app.kilo.ui.chat

import app.kilo.i18n.tr
import app.kilo.ui.sources.ConfirmDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.data.AiAction
import app.kilo.data.AppClock
import app.kilo.data.ChatRole
import app.kilo.data.FoodItemPayload
import app.kilo.data.MessageStatus
import app.kilo.data.today
import app.kilo.domain.DateText
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Dot
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.food.GramsDialog
import app.kilo.ui.food.rememberImage
import app.kilo.ui.food.rememberPhotoCapture
import app.kilo.ui.food.rememberStoredPhoto
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private val quickAsks = listOf(
    tr("还能吃多少", "Calories left") to tr("今天还能吃多少？", "How many calories do I have left today?"),
    tr("下一餐吃什么", "What to eat next") to tr("下一餐吃什么比较合适？", "What should I eat for my next meal?"),
    tr("蛋白质够吗", "Enough protein?") to tr("今天蛋白质够吗？", "Am I getting enough protein today?"),
    tr("最近体重", "Recent weight") to tr("最近体重怎么样？", "How's my weight been lately?"),
)

private val starters = listOf(tr("早餐两个鸡蛋一杯无糖豆浆", "Two eggs and a glass of unsweetened soy milk for breakfast"), tr("喝了一杯水", "Drank a glass of water"), tr("今天体重 72.4", "Weighed 72.4 today"), tr("今天还能吃多少？", "How many calories do I have left today?"))

@Composable
fun ChatScreen(onOpenAiSettings: () -> Unit) {
    val vm: ChatViewModel = koinViewModel()
    val s by vm.state.collectAsState()
    val clock = koinInject<AppClock>()
    var input by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Triple<AiAction, Int, FoodItemPayload>?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val capture = rememberPhotoCapture { vm.attach(it) }
    val listState = rememberLazyListState()
    val last = s.items.lastOrNull()
    LaunchedEffect(s.items.size, last?.message?.status, last?.actions?.size) {
        if (s.items.isNotEmpty()) listState.animateScrollToItem(s.items.lastIndex)
    }
    val callbacks = CardCallbacks(
        onConfirm = vm::confirm,
        onCancel = vm::cancel,
        onUndo = vm::undo,
        onEditGrams = { action, index, item -> editing = Triple(action, index, item) },
        onRemoveItem = vm::removeFoodItem,
        onMeal = vm::setFoodMeal,
    )
    val today = clock.today().toEpochDays()
    val c = KiloTheme.colors

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
        val presetId = if (s.config.isComplete) app.kilo.ai.AiPresets.match(s.config).id else null
        Header(
            presetId = presetId,
            modelLabel = if (s.config.isComplete) app.kilo.ui.components.modelDisplayName(s.config.model) else null,
            canClear = s.items.isNotEmpty(),
            onClear = { confirmClear = true },
            onSettings = onOpenAiSettings,
        )
        Box(Modifier.weight(1f)) {
            if (s.items.isEmpty()) {
                EmptyState(presetId = presetId, onPick = vm::send, onSetup = onOpenAiSettings)
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(s.items, key = { it.message.id }) { item ->
                        // New messages fade in and the list glides to make room.
                        Box(Modifier.animateItem(fadeInSpec = androidx.compose.animation.core.tween(260), fadeOutSpec = androidx.compose.animation.core.tween(160))) {
                            if (item.message.role == ChatRole.USER) {
                                UserBubble(item.message.text, item.message.imagePath, timeOf(clock, item))
                            } else {
                                AssistantTurn(item, today, callbacks, presetId)
                            }
                        }
                    }
                }
            }
        }
        if (s.items.isNotEmpty() && !s.sending) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickAsks.forEach { (label, ask) -> Chip(label) { vm.send(ask) } }
            }
        }
        s.attachment?.let { AttachmentPreview(it, onRemove = { vm.attach(null) }) }
        InputBar(
            text = input,
            onText = { input = it },
            canSend = !s.sending && (input.isNotBlank() || s.attachment != null),
            onSend = {
                vm.send(input)
                input = ""
            },
            onCamera = capture::takePhoto,
            onGallery = capture::pickFromGallery,
        )
    }

    editing?.let { (action, index, item) ->
        GramsDialog(item.name, item.grams, onDismiss = { editing = null }) {
            vm.setFoodGrams(action, index, it)
            editing = null
        }
    }
    if (confirmClear) {
        ConfirmDialog(tr("清空对话？", "Clear the chat?"), tr("清空", "Clear"), danger = true, body = tr("对话记录会被删除，已经确认的记录不受影响。", "The messages will be deleted. Entries you already confirmed stay."), onDismiss = { confirmClear = false }) {
            confirmClear = false
            vm.clearChat()
        }
    }
}

private fun timeOf(clock: AppClock, item: ChatItem): String =
    DateText.clock(item.message.createdAt.toLocalDateTime(clock.zone).time)

@Composable
private fun Header(presetId: String?, modelLabel: String?, canClear: Boolean, onClear: () -> Unit, onSettings: () -> Unit) {
    val c = KiloTheme.colors
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Who you're talking to: the provider's mark, and the model under the title.
        app.kilo.ui.components.ProviderAvatar(presetId, 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(tr("AI 助手", "AI"), style = KiloType.title.copy(fontSize = 19.sp), maxLines = 1)
            Text(modelLabel ?: tr("未设置模型", "No model set"), fontSize = 12.sp, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (canClear) CircleIconButton(KiloIcons.Trash, tr("清空对话", "Clear chat"), onClear)
        CircleIconButton(KiloIcons.Key, tr("AI 设置", "AI settings"), onSettings)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EmptyState(presetId: String?, onPick: (String) -> Unit, onSetup: () -> Unit) {
    val configured = presetId != null
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(0.7f))
        app.kilo.ui.components.ProviderAvatar(presetId, 64.dp)
        Spacer(Modifier.height(16.dp))
        Text(if (configured) tr("今天想记点什么？", "What would you like to log?") else tr("先设置一个 AI 模型", "Set up an AI model first"), style = KiloType.title)
        Spacer(Modifier.height(20.dp))
        if (configured) {
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                starters.forEach { text -> Chip(text) { onPick(text) } }
            }
        } else {
            app.kilo.ui.components.SecondaryButton(tr("设置模型", "Set up model"), onSetup, Modifier.width(180.dp).height(48.dp))
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun UserBubble(text: String, imagePath: String?, time: String) {
    val c = KiloTheme.colors
    val photo = rememberStoredPhoto(imagePath)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (photo != null) {
            Image(photo, tr("照片", "Photo"), Modifier.size(width = 176.dp, height = 132.dp).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Crop)
        } else if (imagePath != null) {
            Text(tr("[照片]", "[Photo]"), fontSize = 13.sp, color = c.inkMuted)
        }
        if (text.isNotBlank()) {
            Box(
                Modifier
                    .widthIn(max = 280.dp)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp))
                    .background(c.primaryButton)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(text, color = c.onPrimaryButton, fontSize = 15.sp, lineHeight = 22.sp)
            }
        }
        NumText(time, 11.sp, color = c.inkMuted, weight = FontWeight.Medium)
    }
}

@Composable
private fun AssistantTurn(item: ChatItem, today: Int, callbacks: CardCallbacks, presetId: String?) {
    val c = KiloTheme.colors
    val m = item.message
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        app.kilo.ui.components.ProviderAvatar(presetId, 30.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val bubbleShape = RoundedCornerShape(topStart = 4.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
            when {
                m.status == MessageStatus.PENDING && item.actions.isEmpty() -> Box(
                    Modifier.clip(bubbleShape).background(c.surface).padding(horizontal = 16.dp, vertical = 15.dp),
                ) {
                    TypingDots()
                }
                m.text.isNotBlank() -> Box(
                    Modifier
                        .clip(bubbleShape)
                        .background(if (m.status == MessageStatus.ERROR) c.warningBg else c.surface)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    if (m.status == MessageStatus.ERROR) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(m.text, fontSize = 15.sp, lineHeight = 23.sp, color = c.warningText)
                            app.kilo.ui.components.CopyButton(m.text, color = c.warningText)
                        }
                    } else {
                        Text(m.text, fontSize = 15.sp, lineHeight = 23.sp, color = c.ink)
                    }
                }
            }
            item.actions.forEach { ActionCard(it, today, callbacks) }
        }
    }
}

@Composable
private fun Chip(label: String, onClick: () -> Unit) {
    val c = KiloTheme.colors
    Box(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, c.border, RoundedCornerShape(18.dp))
            .background(c.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 13.sp, color = c.ink, maxLines = 1)
    }
}

@Composable
private fun AttachmentPreview(jpeg: ByteArray, onRemove: () -> Unit) {
    val c = KiloTheme.colors
    val image = rememberImage(jpeg)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(c.hero)) {
            if (image != null) Image(image, tr("待发送的照片", "Photo to send"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(tr("已附照片", "Photo attached"), Modifier.weight(1f), fontSize = 13.sp, color = c.inkMuted)
        CircleIconButton(KiloIcons.Close, tr("移除照片", "Remove photo"), onRemove, size = 36.dp, iconSize = 16.dp)
    }
}

@Composable
private fun InputBar(
    text: String,
    onText: (String) -> Unit,
    canSend: Boolean,
    onSend: () -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
) {
    val c = KiloTheme.colors
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(c.surface)
            .heightIn(min = 56.dp)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            CircleIconButton(KiloIcons.Plus, tr("添加照片", "Add photo"), { menu = true }, container = c.surface, iconSize = 22.dp)
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = c.surface) {
                DropdownMenuItem(text = { Text(tr("拍照", "Take photo")) }, onClick = {
                    menu = false
                    onCamera()
                })
                DropdownMenuItem(text = { Text(tr("从相册选择", "Choose from gallery")) }, onClick = {
                    menu = false
                    onGallery()
                })
            }
        }
        BasicTextField(
            value = text,
            onValueChange = onText,
            maxLines = 4,
            textStyle = TextStyle(fontSize = 15.sp, color = c.ink, lineHeight = 22.sp),
            cursorBrush = SolidColor(c.ink),
            modifier = Modifier.weight(1f).padding(vertical = 11.dp),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) Text(tr("记录饮食、饮水、体重，或问问今天的情况", "Log food, water, weight, or ask about your day"), fontSize = 15.sp, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (canSend) (if (c.isDark) c.lime else c.hero) else c.line)
                .clickable(enabled = canSend, role = Role.Button, onClickLabel = tr("发送", "Send"), onClick = onSend),
            contentAlignment = Alignment.Center,
        ) {
            Icon(KiloIcons.ArrowUp, tr("发送", "Send"), Modifier.size(20.dp), tint = if (canSend) (if (c.isDark) c.onLime else c.lime) else c.inkMuted)
        }
    }
}

/** Three dots rising one after another while the assistant thinks. */
@Composable
private fun TypingDots() {
    val c = KiloTheme.colors
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "typing")
    val phase by t.animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.LinearEasing)),
        label = "phase",
    )
    Row(
        Modifier.semantics { contentDescription = tr("思考中", "Thinking") },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            // Each dot lifts during its own third of the cycle.
            val local = ((phase - i * 0.18f + 1f) % 1f)
            val lift = if (local < 0.4f) kotlin.math.sin(local / 0.4f * kotlin.math.PI).toFloat() else 0f
            Box(
                Modifier
                    .size(7.dp)
                    .graphicsLayer {
                        translationY = -lift * 4.dp.toPx()
                        alpha = 0.35f + 0.65f * lift
                    }
                    .clip(CircleShape)
                    .background(c.ink),
            )
        }
    }
}
