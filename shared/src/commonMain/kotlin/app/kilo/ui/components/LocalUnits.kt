package app.kilo.ui.components

import androidx.compose.runtime.compositionLocalOf
import app.kilo.domain.Units

/** The user's display units, provided at the app root from settings. */
val LocalUnits = compositionLocalOf { Units() }
