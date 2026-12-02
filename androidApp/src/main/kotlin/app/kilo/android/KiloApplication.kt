package app.kilo.android

import android.app.Application
import app.kilo.di.androidPlatformModule
import app.kilo.di.kiloModules
import app.kilo.i18n.AndroidLanguage
import app.kilo.i18n.Lang
import app.kilo.sources.BackgroundSetup
import app.kilo.widget.TodayWidgetSync
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class KiloApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before anything builds text: the widget, notifications and every screen read it.
        Lang.init(AndroidLanguage.resolve(this))
        val koin = startKoin {
            androidContext(this@KiloApplication)
            modules(kiloModules(androidPlatformModule()))
        }.koin
        koin.get<BackgroundSetup>().ensure()
        koin.get<TodayWidgetSync>().start()
    }
}
