package app.kilo.ui.sources

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.health.connect.client.PermissionController

@Composable
actual fun rememberPermissionRequest(onResult: (Boolean) -> Unit): (List<String>) -> Unit {
    val deliver by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        deliver(result.isNotEmpty() && result.values.all { it })
    }
    return { permissions -> if (permissions.isEmpty()) deliver(true) else launcher.launch(permissions.toTypedArray()) }
}

@Composable
actual fun rememberHealthConnectRequest(onResult: (Set<String>) -> Unit): (Set<String>) -> Unit {
    val deliver by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        deliver(granted)
    }
    return { permissions -> launcher.launch(permissions) }
}
