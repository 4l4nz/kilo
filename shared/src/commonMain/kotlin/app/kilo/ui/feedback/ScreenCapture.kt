package app.kilo.ui.feedback

import androidx.compose.runtime.Composable

/** Takes a JPEG of what is on screen right now, or null when it cannot. */
@Composable
expect fun rememberScreenCapture(): suspend () -> ByteArray?
