package app.kilo.ui.sources

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.data.AppClock
import app.kilo.data.MeasurementSource
import app.kilo.data.localDateOf
import app.kilo.data.today
import app.kilo.domain.DateText
import app.kilo.sources.BluetoothState
import app.kilo.sources.HealthConnectAvailability
import app.kilo.sources.OpenScaleState
import app.kilo.sources.OpenScaleUser
import app.kilo.sources.ScaleAdvert
import app.kilo.sources.ScaleEvent
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.Divider
import app.kilo.ui.components.Dot
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.KiloSwitch
import app.kilo.ui.components.NumText
import app.kilo.ui.components.PillButton
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun DataSourcesScreen(onBack: () -> Unit) {
    val vm: DataSourcesViewModel = koinViewModel()
    val state by vm.state.collectAsState()
    val clock = koinInject<AppClock>()
    val p = state.platform
    val c = KiloTheme.colors

    LaunchedEffect(Unit) { vm.pollWhileVisible() }

    var pickUser by remember { mutableStateOf(false) }
    var bindTarget by remember { mutableStateOf<BindTarget?>(null) }
    var pickWindow by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmUnbind by remember { mutableStateOf(false) }

    val requestOpenScale = rememberPermissionRequest { granted -> if (granted) vm.setOpenScaleEnabled(true) else vm.refresh() }
    val requestHealth = rememberHealthConnectRequest(vm::onHealthGranted)
    val requestScan = rememberPermissionRequest { granted -> if (granted) vm.startDiscovery() else vm.refresh() }
    val requestNotify = rememberPermissionRequest { granted -> if (granted) pickTime = true else vm.refresh() }

    fun timeLabel(at: Instant): String {
        val local = at.toLocalDateTime(clock.zone)
        val time = DateText.clock(local.time)
        return if (clock.localDateOf(at) == clock.today()) time else "${DateText.monthDay(local.date)} $time"
    }

    DetailScreen(
        title = tr("体重秤与数据源", "Scales & data sources"),
        onBack = onBack,
        trailing = {
            if (state.sync.running) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = c.ink, strokeWidth = 2.dp)
                }
            } else {
                CircleIconButton(KiloIcons.Refresh, tr("立即同步", "Sync now"), vm::syncNow, container = c.background, iconSize = 20.dp)
            }
        },
    ) {
        // openScale
        val os = state.toggles
        SourceCard(
            icon = KiloIcons.Scale,
            highlighted = os.openScaleEnabled && p.openScale == OpenScaleState.READY,
            title = "openScale",
            status = when {
                p.openScale == OpenScaleState.NOT_INSTALLED -> StatusLine(tr("未安装", "Not installed"), c.inkMuted)
                p.openScale == OpenScaleState.NO_PERMISSION -> StatusLine(tr("未授权", "No permission"), c.warningText)
                !os.openScaleEnabled -> StatusLine(tr("已关闭", "Off"), c.inkMuted)
                !p.openScaleReachable -> StatusLine(tr("未运行", "Not running"), c.warningText)
                state.sync.openScaleError != null -> StatusLine(tr("同步失败", "Sync failed"), c.danger)
                os.openScaleLastSync != null -> StatusLine(tr("最近同步 ${timeLabel(os.openScaleLastSync)}", "Synced ${timeLabel(os.openScaleLastSync)}"), c.positive)
                else -> StatusLine(tr("等待同步", "Waiting to sync"), c.inkMuted)
            },
            checked = os.openScaleEnabled && p.openScale == OpenScaleState.READY,
            enabled = p.openScale != OpenScaleState.NOT_INSTALLED,
            onCheckedChange = { on ->
                when {
                    !on -> vm.setOpenScaleEnabled(false)
                    p.openScale == OpenScaleState.NO_PERMISSION -> p.openScalePermission?.let { requestOpenScale(listOf(it)) }
                    else -> vm.setOpenScaleEnabled(true)
                }
            },
        ) {
            Chips(listOf(tr("体重", "Weight"), tr("体脂", "Body fat"), tr("肌肉", "Muscle"), tr("水分", "Water"), tr("骨量", "Bone mass"), tr("基础代谢", "BMR")))
            if (os.openScaleEnabled && p.openScale == OpenScaleState.READY && !p.openScaleReachable) {
                CardRow(title = tr("打开 openScale", "Open openScale"), value = null, onClick = vm::openOpenScale)
            } else if (os.openScaleEnabled && p.openScale == OpenScaleState.READY) {
                val user = p.openScaleUsers.firstOrNull { it.id == os.openScaleUserId }
                CardRow(
                    title = tr("openScale 用户", "openScale user"),
                    value = user?.name ?: if (p.openScaleUsers.isEmpty()) tr("无用户", "No users") else tr("选择", "Choose"),
                    valueColor = if (user == null) c.warningText else c.inkMuted,
                    onClick = if (p.openScaleUsers.isNotEmpty()) ({ pickUser = true }) else null,
                )
            }
        }

        // Health Connect
        val hcGranted = p.healthLabels.isNotEmpty()
        val hcLastSync = state.toggles.healthLastSync
        val hcOn = state.toggles.healthEnabled && hcGranted
        SourceCard(
            icon = KiloIcons.Pulse,
            highlighted = hcOn,
            title = "Health Connect",
            status = when {
                p.health == HealthConnectAvailability.UNAVAILABLE -> StatusLine(tr("不可用", "Unavailable"), c.inkMuted)
                p.health == HealthConnectAvailability.NEEDS_UPDATE -> StatusLine(tr("需要更新", "Needs an update"), c.warningText)
                !hcGranted -> StatusLine(tr("未授权", "No permission"), c.warningText)
                !state.toggles.healthEnabled -> StatusLine(tr("已关闭", "Off"), c.inkMuted)
                state.sync.healthConnectError != null -> StatusLine(tr("同步失败", "Sync failed"), c.danger)
                hcLastSync != null -> StatusLine(tr("最近同步 ${timeLabel(hcLastSync)}", "Synced ${timeLabel(hcLastSync)}"), c.positive)
                else -> StatusLine(tr("已授权", "Allowed"), c.positive)
            },
            checked = hcOn,
            enabled = p.health != HealthConnectAvailability.UNAVAILABLE,
            onCheckedChange = { on ->
                when {
                    !on -> vm.setHealthEnabled(false)
                    p.health == HealthConnectAvailability.NEEDS_UPDATE -> vm.installHealthConnect()
                    !hcGranted -> requestHealth(p.healthRequested)
                    else -> vm.setHealthEnabled(true)
                }
            },
        ) {
            if (hcGranted) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr("读取", "Reads"), Modifier.width(56.dp), fontSize = 13.sp, color = c.inkMuted)
                    Text(p.healthLabels.joinToString(" · "), Modifier.weight(1f), fontSize = 13.sp, color = c.ink)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr("后台同步", "Background"), Modifier.width(56.dp), fontSize = 13.sp, color = c.inkMuted)
                    Text(if (p.healthBackground) tr("已开启", "On") else tr("未开启", "Off"), Modifier.weight(1f), fontSize = 13.sp, color = c.ink)
                }
            }
            if (p.health == HealthConnectAvailability.AVAILABLE) {
                CardRow(title = tr("管理权限", "Manage permissions"), value = null, onClick = vm::manageHealthPermissions)
            }
        }

        // Bluetooth scale
        val bound = state.scale.bound
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("蓝牙体重秤", "Bluetooth scale"), Modifier.weight(1f), style = KiloType.label.copy(fontWeight = FontWeight.Medium), color = c.inkMuted)
            if (state.discovery.running) {
                CircularProgressIndicator(Modifier.size(12.dp), color = c.inkMuted, strokeWidth = 1.5.dp)
                Text(tr("搜索中", "Searching"), Modifier.padding(start = 6.dp), fontSize = 12.sp, color = c.inkMuted)
            }
        }
        if (bound != null) {
            val u = app.kilo.ui.components.LocalUnits.current
            val last = when (val e = state.scaleEvent) {
                is ScaleEvent.Recorded -> "${timeLabel(e.at)} · ${u.weightText(e.weightKg)} ${u.weightLabel}"
                else -> state.scale.lastAt?.let { tr("最近 ${timeLabel(it)}", "Last ${timeLabel(it)}") }
            }
            SourceCard(
                icon = KiloIcons.Bluetooth,
                highlighted = p.bluetooth == BluetoothState.READY,
                title = bound.name,
                status = when (p.bluetooth) {
                    BluetoothState.OFF -> StatusLine(tr("蓝牙已关闭", "Bluetooth is off"), c.warningText)
                    BluetoothState.NO_PERMISSION -> StatusLine(tr("未授权扫描", "No scan permission"), c.warningText)
                    BluetoothState.UNSUPPORTED -> StatusLine(tr("不支持蓝牙", "No Bluetooth"), c.inkMuted)
                    BluetoothState.READY -> StatusLine(last ?: tr("等待称重", "Waiting for a weigh-in"), if (last != null) c.positive else c.inkMuted)
                },
                checked = null,
                onCheckedChange = {},
                subtitle = bound.mac,
            ) {
                when (p.bluetooth) {
                    BluetoothState.OFF -> CardRow(tr("打开蓝牙", "Turn on Bluetooth"), null, onClick = vm::openBluetoothSettings)
                    BluetoothState.NO_PERMISSION -> CardRow(tr("授权蓝牙扫描", "Allow Bluetooth scanning"), null, onClick = { requestScan(p.scanPermissions) })
                    else -> Unit
                }
                state.scale.ignored?.let { raw ->
                    val (kg, at) = raw.split('|', limit = 2).let { it[0] to it.getOrNull(1)?.let { s -> runCatching { Instant.parse(s) }.getOrNull() } }
                    CardRow(
                        title = tr("已忽略 ${kg.toDoubleOrNull()?.let(u::weightText) ?: kg} ${u.weightLabel}", "Ignored ${kg.toDoubleOrNull()?.let(u::weightText) ?: kg} ${u.weightLabel}"),
                        value = at?.let(::timeLabel),
                        valueColor = c.inkMuted,
                        trailingIcon = KiloIcons.Close,
                        onClick = vm::clearIgnored,
                    )
                }
                CardRow(tr("绑定密钥", "Bind key"), tr("已设置", "Set"), onClick = { bindTarget = BindTarget(bound.mac, bound.name, editMac = false) })
                CardRow(tr("解除绑定", "Unbind"), null, titleColor = c.danger, onClick = { confirmUnbind = true })
            }
        } else {
            SettingGroup {
                if (state.discovery.found.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            when (p.bluetooth) {
                                BluetoothState.OFF -> tr("蓝牙已关闭", "Bluetooth is off")
                                BluetoothState.UNSUPPORTED -> tr("不支持蓝牙", "No Bluetooth")
                                else -> if (state.discovery.running) tr("正在搜索", "Searching") else tr("未发现体重秤", "No scale found")
                            },
                            fontSize = 14.sp,
                            color = c.inkMuted,
                        )
                    }
                }
                state.discovery.found.forEachIndexed { i, device ->
                    DeviceRow(device, showDivider = i > 0) { bindTarget = BindTarget(device.mac, device.name ?: DataSourcesViewModel.DEFAULT_SCALE_NAME, editMac = false) }
                }
                Divider()
                Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        text = if (state.discovery.running) tr("停止", "Stop") else tr("搜索", "Search"),
                        onClick = {
                            when {
                                state.discovery.running -> vm.stopDiscovery()
                                p.bluetooth == BluetoothState.NO_PERMISSION -> requestScan(p.scanPermissions)
                                p.bluetooth == BluetoothState.OFF -> vm.openBluetoothSettings()
                                else -> vm.startDiscovery()
                            }
                        },
                    )
                    PillButton(tr("手动添加", "Add manually"), { bindTarget = BindTarget("", DataSourcesViewModel.DEFAULT_SCALE_NAME, editMac = true) }, filled = false)
                }
            }
        }

        // Priority and merge window
        GroupLabel(tr("来源优先级", "Source priority"))
        SettingGroup {
            // Drag a row by its handle; the list moves locally first so it does not snap back.
            var order by remember(state.rules.priority) { mutableStateOf(state.rules.priority) }
            val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
            sh.calvin.reorderable.ReorderableColumn(
                list = order,
                onSettle = { from, to ->
                    order = order.toMutableList().apply { add(to, removeAt(from)) }
                    vm.setPriority(order)
                },
                onMove = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick) },
            ) { i, source, dragging ->
                androidx.compose.runtime.key(source) {
                    PriorityRow(
                        index = i,
                        label = sourceLabel(source),
                        showDivider = i > 0 && !dragging,
                        dragging = dragging,
                        handle = Modifier.draggableHandle(
                            onDragStarted = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate) },
                            onDragStopped = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureEnd) },
                        ),
                    )
                }
            }
        }
        SettingGroup {
            SettingRow(tr("合并时间窗", "Merge window"), tr("${state.rules.mergeWindow} 分钟", "${state.rules.mergeWindow} min"), showDivider = false, onClick = { pickWindow = true })
        }

        // Reminder
        GroupLabel(tr("提醒", "Reminders"))
        SettingGroup {
            val reminder = state.rules.reminder
            SettingRow(tr("称重提醒", "Weigh-in reminder"), null, showDivider = false, chevron = false) {
                KiloSwitch(reminder != null) { on ->
                    when {
                        !on -> vm.setReminder(null)
                        !p.canNotify && p.notificationPermission != null -> requestNotify(listOf(p.notificationPermission))
                        else -> pickTime = true
                    }
                }
            }
            if (reminder != null) {
                SettingRow(tr("时间", "Time"), DateText.clock(reminder), onClick = { pickTime = true })
                if (!p.canNotify) SettingRow(tr("通知已关闭", "Notifications are off"), null, titleColor = c.warningText, onClick = vm::openAppSettings)
            }
        }
    }

    if (pickUser) {
        OptionDialog(
            title = tr("openScale 用户", "openScale user"),
            options = p.openScaleUsers,
            label = OpenScaleUser::name,
            selected = p.openScaleUsers.firstOrNull { it.id == state.toggles.openScaleUserId },
            onDismiss = { pickUser = false },
            onPick = {
                pickUser = false
                vm.selectOpenScaleUser(it)
            },
        )
    }
    if (pickWindow) {
        OptionDialog(
            title = tr("合并时间窗", "Merge window"),
            options = app.kilo.data.SourceSettings.MERGE_WINDOW_CHOICES,
            label = { tr("$it 分钟", "$it min") },
            selected = state.rules.mergeWindow,
            onDismiss = { pickWindow = false },
            onPick = {
                pickWindow = false
                vm.setMergeWindow(it)
            },
        )
    }
    if (pickTime) {
        ReminderTimeDialog(
            initial = state.rules.reminder ?: LocalTime(7, 30),
            onDismiss = { pickTime = false },
            onSave = {
                pickTime = false
                vm.setReminder(it)
            },
        )
    }
    bindTarget?.let { target ->
        BindScaleDialog(
            target = target,
            onDismiss = { bindTarget = null },
            onBind = { mac, key -> vm.bindScale(mac, target.name, key).also { ok -> if (ok) bindTarget = null } },
        )
    }
    if (confirmUnbind) {
        ConfirmDialog(
            title = tr("解除绑定？", "Unbind the scale?"),
            confirm = tr("解除", "Unbind"),
            danger = true,
            onDismiss = { confirmUnbind = false },
            onConfirm = {
                confirmUnbind = false
                vm.unbindScale()
            },
        )
    }
}

data class BindTarget(val mac: String, val name: String, val editMac: Boolean)

data class StatusLine(val text: String, val color: Color)

private fun sourceLabel(source: MeasurementSource): String = when (source) {
    MeasurementSource.BLUETOOTH -> tr("蓝牙直连", "Bluetooth")
    MeasurementSource.OPENSCALE -> "openScale"
    MeasurementSource.HEALTH_CONNECT -> "Health Connect"
    MeasurementSource.OPENGYM -> "openGym"
    MeasurementSource.MANUAL, MeasurementSource.AI, MeasurementSource.SETUP -> tr("手动录入", "Manual")
}

@Composable
private fun SourceCard(
    icon: ImageVector,
    highlighted: Boolean,
    title: String,
    status: StatusLine,
    checked: Boolean?,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    subtitle: String? = null,
    content: @Composable () -> Unit = {},
) {
    val c = KiloTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(if (highlighted) c.hero else c.background),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(22.dp), tint = if (highlighted) c.lime else c.ink)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let { NumText(it, 12.sp, color = c.inkMuted, weight = FontWeight.Normal) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dot(status.color, size = 6.dp)
                    Text(status.text, fontSize = 12.sp, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (checked != null && enabled) KiloSwitch(checked, onCheckedChange)
        }
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(labels: List<String>) {
    val c = KiloTheme.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEach {
            Box(Modifier.height(26.dp).clip(RoundedCornerShape(13.dp)).background(c.background).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(it, fontSize = 12.sp, color = c.ink)
            }
        }
    }
}

@Composable
private fun CardRow(
    title: String,
    value: String?,
    valueColor: Color = KiloTheme.colors.inkMuted,
    titleColor: Color = KiloTheme.colors.ink,
    trailingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = KiloTheme.colors
    Column {
        Divider()
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, Modifier.weight(1f), fontSize = 14.sp, color = titleColor)
            value?.let { Text(it, fontSize = 14.sp, color = valueColor, maxLines = 1) }
            trailing?.invoke()
            when {
                trailingIcon != null -> Icon(trailingIcon, null, Modifier.size(14.dp), tint = c.inkMuted)
                onClick != null && trailing == null -> Icon(KiloIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.inkMuted)
            }
        }
    }
}

@Composable
private fun DeviceRow(device: ScaleAdvert, showDivider: Boolean, onBind: () -> Unit) {
    val c = KiloTheme.colors
    Column {
        if (showDivider) Divider()
        Row(Modifier.fillMaxWidth().height(68.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(KiloIcons.Bluetooth, null, Modifier.size(22.dp), tint = c.ink)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(device.name ?: tr("小米设备", "Xiaomi device"), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                NumText("${device.mac} · ${device.rssi} dBm", 12.sp, color = c.inkMuted, weight = FontWeight.Normal)
            }
            PillButton(tr("绑定", "Bind"), onBind)
        }
    }
}

@Composable
private fun PriorityRow(index: Int, label: String, showDivider: Boolean, dragging: Boolean, handle: Modifier) {
    val c = KiloTheme.colors
    Column(
        Modifier.fillMaxWidth().then(
            if (dragging) Modifier.shadow(8.dp, RoundedCornerShape(16.dp)).background(c.surface, RoundedCornerShape(16.dp)) else Modifier,
        ),
    ) {
        if (showDivider) Divider()
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (index == 0) c.hero else c.background),
                contentAlignment = Alignment.Center,
            ) {
                NumText("${index + 1}", 12.sp, color = if (index == 0) c.lime else c.ink)
            }
            Text(label, Modifier.weight(1f), fontSize = 15.sp)
            Box(Modifier.size(36.dp).then(handle), contentAlignment = Alignment.Center) {
                Icon(KiloIcons.GripVertical, tr("拖动排序", "Drag to reorder"), Modifier.size(18.dp), tint = c.inkMuted)
            }
        }
    }
}
