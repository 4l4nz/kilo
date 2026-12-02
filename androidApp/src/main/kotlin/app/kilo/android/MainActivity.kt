package app.kilo.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.kilo.i18n.AndroidLanguage
import app.kilo.i18n.Lang
import app.kilo.sources.ForegroundSession
import app.kilo.training.AndroidWorkoutNotifier
import app.kilo.ui.root.NavRequests
import app.kilo.ui.KiloApp
import app.kilo.widget.TodayWidget
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {
    private val foreground: ForegroundSession by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The phone's language, or Kilo's language in system Settings, changed while Kilo was running.
        if (AndroidLanguage.resolve(this) != Lang.current) {
            AndroidLanguage.restart(this)
            return
        }
        setContent { KiloApp(feedback = BuildConfig.FEEDBACK, version = BuildConfig.VERSION_NAME) }
        handle(intent)
        // Sync, openScale change events and listening for the scale run only while Kilo is on screen.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { foreground.run() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** The workout notification opens the workout screen; the home-screen widget opens Today. */
    private fun handle(intent: Intent?) {
        val request = when (intent?.getStringExtra(AndroidWorkoutNotifier.EXTRA_OPEN)) {
            AndroidWorkoutNotifier.OPEN_WORKOUT -> NavRequests.WORKOUT
            TodayWidget.OPEN_TODAY -> NavRequests.TODAY
            else -> return
        }
        NavRequests.open.value = request
        intent.removeExtra(AndroidWorkoutNotifier.EXTRA_OPEN)
    }
}
