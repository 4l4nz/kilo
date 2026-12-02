package app.kilo.ui.settings

import app.kilo.i18n.tr
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.AppClock
import app.kilo.data.BackupService
import app.kilo.data.BackupSummary
import app.kilo.data.db.KiloBackup
import app.kilo.domain.DateText
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow
import app.kilo.ui.sources.ConfirmDialog
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.toLocalDateTime

class BackupViewModel(private val backups: BackupService, private val clock: AppClock) : ViewModel() {
    val message = MutableStateFlow<String?>(null)
    val pending = MutableStateFlow<Pair<KiloBackup, BackupSummary>?>(null)
    val busy = MutableStateFlow(false)

    fun export(save: (String, ByteArray) -> Unit) {
        busy.value = true
        viewModelScope.launch {
            val bytes = runCatching { withContext(Dispatchers.Default) { backups.exportZip() } }.getOrNull()
            busy.value = false
            if (bytes == null) message.value = tr("导出失败", "Export failed") else save(backups.fileName(), bytes)
        }
    }

    fun saved(ok: Boolean) {
        message.value = if (ok) tr("已导出", "Exported") else null
    }

    fun read(bytes: ByteArray?) {
        if (bytes == null) return
        viewModelScope.launch {
            val b = withContext(Dispatchers.Default) { backups.read(bytes) }
            if (b == null) message.value = tr("不是 Kilo 的备份文件", "Not a Kilo backup file") else pending.value = b to backups.summary(b)
        }
    }

    fun restore() {
        val (b, _) = pending.value ?: return
        pending.value = null
        busy.value = true
        viewModelScope.launch {
            message.value = runCatching { backups.restore(b) }.fold({ tr("已恢复", "Restored") }, { tr("恢复失败", "Restore failed") })
            busy.value = false
        }
    }

    fun cancel() {
        pending.value = null
    }

    fun when_(s: BackupSummary): String {
        val t = s.exportedAt.toLocalDateTime(clock.zone)
        return "${DateText.monthDay(t.date)} ${DateText.clock(t.time)}"
    }
}

/** 导出与备份 (PRD ST-05, ST-06). */
@Composable
fun BackupScreen(onBack: () -> Unit, vm: BackupViewModel = org.koin.compose.viewmodel.koinViewModel()) {
    val message by vm.message.collectAsState()
    val pending by vm.pending.collectAsState()
    val busy by vm.busy.collectAsState()
    val save = rememberFileSaver("application/zip") { vm.saved(it) }
    val pick = rememberFilePicker { vm.read(it) }
    val c = KiloTheme.colors
    DetailScreen(title = tr("导出与备份", "Export & backup"), onBack = onBack) {
        SettingGroup {
            SettingRow(tr("导出全部数据", "Export all data"), if (busy) tr("请稍候", "Please wait") else null, showDivider = false, onClick = { if (!busy) vm.export(save) })
            SettingRow(tr("从备份恢复", "Restore from backup"), null, onClick = { if (!busy) pick() })
        }
        message?.let { Text(it, style = KiloType.label, color = c.inkMuted) }
    }
    pending?.let { (_, s) ->
        var confirm by remember { mutableStateOf(true) }
        if (confirm) {
            ConfirmDialog(
                tr("替换当前数据？", "Replace your current data?"),
                tr("替换", "Replace"),
                danger = true,
                body = tr("${vm.when_(s)} 的备份 · ${s.workouts} 次训练 · ${s.foodEntries} 条饮食 · ${s.weighIns} 条体重", "Backup from ${vm.when_(s)} · ${s.workouts} workouts · ${s.foodEntries} food entries · ${s.weighIns} weigh-ins"),
                onDismiss = { confirm = false; vm.cancel() },
            ) { confirm = false; vm.restore() }
        }
    }
}
