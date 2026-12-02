package app.kilo.ui.root

import kotlinx.coroutines.flow.MutableStateFlow

/** Screens other parts of the app ask to open, e.g. the workout from its notification. */
object NavRequests {
    const val WORKOUT = "workout"
    const val TODAY = "today"
    val open = MutableStateFlow<String?>(null)
}
