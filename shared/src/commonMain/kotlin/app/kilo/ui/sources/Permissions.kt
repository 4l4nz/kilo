package app.kilo.ui.sources

import androidx.compose.runtime.Composable

/** Asks for runtime permissions; reports true when every one was granted. */
@Composable
expect fun rememberPermissionRequest(onResult: (Boolean) -> Unit): (List<String>) -> Unit

/** Opens Health Connect's own permission sheet; reports the permissions granted afterwards. */
@Composable
expect fun rememberHealthConnectRequest(onResult: (Set<String>) -> Unit): (Set<String>) -> Unit
