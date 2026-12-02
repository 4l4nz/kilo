package app.kilo.ui.settings

import app.kilo.i18n.tr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.ReminderKind
import app.kilo.data.ReminderRepository
import app.kilo.domain.DateText
import app.kilo.sources.Reminders
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.KiloSwitch
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.sources.ReminderTimeDialog
import app.kilo.ui.sources.rememberPermissionRequest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalTime
import org.koin.compose.viewmodel.koinViewModel

class RemindersViewModel(private val repo: ReminderRepository, private val reminders: Reminders) : ViewModel() {
    val times = repo.times.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun permission(): String? = reminders.notificationPermission()?.takeIf { !reminders.canNotify() }

    fun set(kind: ReminderKind, time: LocalTime?) {
        viewModelScope.launch { repo.set(kind, time) }
    }
}

/** 提醒 (PRD NT-02): each reminder on or off, with its own time. */
@Composable
fun RemindersScreen(onBack: () -> Unit, vm: RemindersViewModel = koinViewModel()) {
    val times by vm.times.collectAsState()
    var editing by remember { mutableStateOf<ReminderKind?>(null) }
    var pendingOn by remember { mutableStateOf<ReminderKind?>(null) }
    val request = rememberPermissionRequest { granted ->
        pendingOn?.let { if (granted) vm.set(it, it.default) }
        pendingOn = null
    }
    DetailScreen(title = tr("提醒", "Reminders"), onBack = onBack) {
        SettingGroup {
            ReminderKind.entries.forEachIndexed { i, kind ->
                val time = times[kind]
                SettingRow(
                    title = kind.label,
                    value = time?.let { DateText.clock(it) },
                    showDivider = i > 0,
                    chevron = false,
                    onClick = if (time != null) ({ editing = kind }) else null,
                ) {
                    KiloSwitch(time != null) { on ->
                        if (!on) {
                            vm.set(kind, null)
                        } else {
                            val p = vm.permission()
                            if (p != null) {
                                pendingOn = kind
                                request(listOf(p))
                            } else {
                                vm.set(kind, kind.default)
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { kind ->
        ReminderTimeDialog(times[kind] ?: kind.default, onDismiss = { editing = null }, title = tr("${kind.label}提醒", "${kind.label} reminder")) {
            vm.set(kind, it)
            editing = null
        }
    }
}
