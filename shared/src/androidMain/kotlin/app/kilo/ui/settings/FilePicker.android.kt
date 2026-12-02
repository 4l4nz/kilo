package app.kilo.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

@Composable
actual fun rememberBackupPicker(onResult: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deliver by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            deliver(null)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                    if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) jsonInZip(bytes) else bytes.decodeToString()
                }.getOrNull()
            }
            deliver(text)
        }
    }
    return { launcher.launch(arrayOf("application/json", "application/zip", "text/plain", "application/octet-stream", "*/*")) }
}

/** openGym's "with photos & videos" export: the same JSON as opengym-backup.json inside a zip. */
private fun jsonInZip(bytes: ByteArray): String? {
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        var entry = zip.nextEntry
        var fallback: String? = null
        while (entry != null) {
            if (!entry.isDirectory && entry.name.endsWith(".json")) {
                val text = zip.readBytes().decodeToString()
                if (entry.name.substringAfterLast('/') == "opengym-backup.json") return text
                if (fallback == null) fallback = text
            }
            entry = zip.nextEntry
        }
        return fallback
    }
}

@Composable
actual fun rememberFilePicker(onResult: (ByteArray?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deliver by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            deliver(null)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            deliver(withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() })
        }
    }
    return { launcher.launch(arrayOf("application/zip", "application/json", "application/octet-stream", "*/*")) }
}

@Composable
actual fun rememberFileSaver(mime: String, onResult: (Boolean) -> Unit): (name: String, bytes: ByteArray) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deliver by rememberUpdatedState(onResult)
    var pending by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<ByteArray?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        val bytes = pending
        pending = null
        if (uri == null || bytes == null) {
            deliver(false)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null }.getOrDefault(false) }
            deliver(ok)
        }
    }
    return { name, bytes ->
        pending = bytes
        launcher.launch(name)
    }
}
