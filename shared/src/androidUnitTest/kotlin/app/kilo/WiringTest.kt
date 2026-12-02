package app.kilo

import app.kilo.data.SecretStore
import app.kilo.data.db.KiloDatabase
import app.kilo.di.commonModule
import app.kilo.ui.theme.KiloIcons
import io.ktor.client.engine.HttpClientEngine
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import kotlin.test.Test
import kotlin.test.assertTrue

class WiringTest {
    /** Every ViewModel's constructor parameters must be provided by the graph (platform types aside). */
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun koinGraphResolves() {
        commonModule.verify(
            extraTypes = listOf(
                KiloDatabase::class, SecretStore::class, HttpClientEngine::class, app.kilo.data.PhotoStore::class,
                app.kilo.sources.HealthConnectGateway::class, app.kilo.sources.OpenScaleGateway::class,
                app.kilo.sources.ScaleScanner::class, app.kilo.sources.Reminders::class, app.kilo.sources.SystemActions::class,
                app.kilo.training.WorkoutNotifier::class,
            ),
        )
    }

    @Test
    fun everyIconParses() {
        val icons = listOf(
            KiloIcons.Home, KiloIcons.Dumbbell, KiloIcons.Sparkle, KiloIcons.Bowl, KiloIcons.Scale,
            KiloIcons.Calendar, KiloIcons.User, KiloIcons.Camera, KiloIcons.Mic, KiloIcons.Plus,
            KiloIcons.Minus, KiloIcons.Check, KiloIcons.ChevronRight, KiloIcons.ChevronLeft,
            KiloIcons.ChevronDown, KiloIcons.Close, KiloIcons.ArrowDown, KiloIcons.ArrowUp,
            KiloIcons.Key, KiloIcons.Trash, KiloIcons.Undo, KiloIcons.Play,
            KiloIcons.Bluetooth, KiloIcons.Pulse, KiloIcons.Refresh, KiloIcons.Bell,
            KiloIcons.Trophy, KiloIcons.More, KiloIcons.ArrowRight, KiloIcons.Search,
        )
        assertTrue(icons.all { it.viewportWidth == 24f })
    }
}
