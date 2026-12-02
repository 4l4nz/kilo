package app.kilo.di

import app.kilo.data.AndroidPhotoStore
import app.kilo.data.AndroidSecretStore
import app.kilo.data.PhotoStore
import app.kilo.data.SecretStore
import app.kilo.data.buildDatabase
import app.kilo.sources.AndroidHealthConnect
import app.kilo.sources.AndroidOpenScale
import app.kilo.sources.AndroidReminders
import app.kilo.sources.AndroidScaleScanner
import app.kilo.sources.AndroidSystemActions
import app.kilo.sources.HealthConnectGateway
import app.kilo.sources.OpenScaleGateway
import app.kilo.sources.Reminders
import app.kilo.sources.ScaleScanner
import app.kilo.sources.SystemActions
import app.kilo.training.AndroidWorkoutNotifier
import app.kilo.training.WorkoutNotifier
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

fun androidPlatformModule(): Module = module {
    single { buildDatabase(androidContext()) }
    single<SecretStore> { AndroidSecretStore(androidContext()) }
    single<PhotoStore> { AndroidPhotoStore(androidContext()) }
    single { app.kilo.data.FeedbackLog(app.kilo.data.AndroidFeedbackFiles(androidContext()), get(), app.kilo.data.appVersion(androidContext())) }
    single<HttpClientEngine> { OkHttp.create() }
    single<HealthConnectGateway> { AndroidHealthConnect(androidContext()) }
    single<OpenScaleGateway> { AndroidOpenScale(androidContext()) }
    single<ScaleScanner> { AndroidScaleScanner(androidContext()) }
    single<Reminders> { AndroidReminders(androidContext(), get()) }
    single<SystemActions> { AndroidSystemActions(androidContext()) }
    single<WorkoutNotifier> { AndroidWorkoutNotifier(androidContext()) }
    single { app.kilo.widget.TodayWidgetSync(androidContext(), get(), get()) }
    single<app.kilo.i18n.LanguageSettings> { app.kilo.i18n.AndroidLanguageSettings(androidContext()) }
}
