package app.kilo.ui.settings

import androidx.compose.runtime.Composable

/** Opens the system file picker for a backup; delivers its text (a .json, or the JSON inside a .zip), null when cancelled or unreadable. */
@Composable
expect fun rememberBackupPicker(onResult: (String?) -> Unit): () -> Unit

/** Opens the system file picker; delivers the file's bytes, null when cancelled or unreadable. */
@Composable
expect fun rememberFilePicker(onResult: (ByteArray?) -> Unit): () -> Unit

/** Asks where to save a new file and writes [bytes] there; reports whether it was saved. */
@Composable
expect fun rememberFileSaver(mime: String, onResult: (Boolean) -> Unit): (name: String, bytes: ByteArray) -> Unit
