package app.kilo.ui.placeholder

import androidx.compose.runtime.Composable
import app.kilo.ui.components.CenteredNote
import app.kilo.ui.components.TabScreen

/** Tabs whose milestone has not landed yet (PRD §11). */
@Composable
fun PlaceholderScreen(title: String, milestone: String) {
    TabScreen(title = title) {
        CenteredNote(milestone)
    }
}
