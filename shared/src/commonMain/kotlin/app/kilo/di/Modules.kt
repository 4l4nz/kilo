package app.kilo.di

import app.kilo.ai.ChatAgent
import app.kilo.ai.ChatContext
import app.kilo.ai.ChatTools
import app.kilo.ai.FoodAi
import app.kilo.data.ChatRepository
import app.kilo.ui.chat.ChatViewModel
import app.kilo.ai.OpenAiCompatibleClient
import app.kilo.data.FoodRepository
import app.kilo.ui.diet.DietViewModel
import app.kilo.ui.food.FoodFlowViewModel
import app.kilo.ai.createHttpClient
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.DataResetter
import app.kilo.data.DiaryRepository
import app.kilo.data.ProfileRepository
import app.kilo.data.SettingsRepository
import app.kilo.data.SystemAppClock
import app.kilo.data.db.KiloDatabase
import app.kilo.ui.body.BodyViewModel
import app.kilo.ui.onboarding.OnboardingViewModel
import app.kilo.ui.root.RootViewModel
import app.kilo.ui.settings.AiSettingsViewModel
import app.kilo.ui.settings.SettingsViewModel
import app.kilo.ui.today.TodayViewModel
import app.kilo.data.ActivityRepository
import app.kilo.data.MeasurementImporter
import app.kilo.data.SourceSettings
import app.kilo.sources.AppScope
import app.kilo.sources.BackgroundSetup
import app.kilo.sources.ForegroundSession
import app.kilo.sources.ScaleReadingProcessor
import app.kilo.sources.SyncService
import app.kilo.ui.sources.DataSourcesViewModel
import app.kilo.data.ExerciseRepository
import app.kilo.data.ProgramRepository
import app.kilo.data.WorkoutRepository
import app.kilo.training.WorkoutController
import app.kilo.data.TrainingSettingsRepository
import app.kilo.ui.training.ExerciseLibraryViewModel
import app.kilo.ui.training.ProgramViewModel
import app.kilo.ui.training.TrainingViewModel
import app.kilo.ui.training.WorkoutEditViewModel
import app.kilo.ui.training.WorkoutHistoryViewModel
import app.kilo.ui.training.WorkoutSummaryViewModel
import app.kilo.ui.training.WorkoutViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import app.kilo.ui.training.TrainingSettingsViewModel
import app.kilo.ui.settings.OpenGymImportViewModel
import app.kilo.ui.training.ProgressViewModel
import app.kilo.ui.settings.RemindersViewModel
import app.kilo.ui.settings.BackupViewModel
import org.koin.dsl.module

val commonModule: Module = module {
    single<AppClock> { SystemAppClock }
    single { get<KiloDatabase>().profileDao() }
    single { get<KiloDatabase>().bodyDao() }
    single { get<KiloDatabase>().diaryDao() }
    single { get<KiloDatabase>().foodDao() }
    single { get<KiloDatabase>().chatDao() }
    single { get<KiloDatabase>().settingDao() }
    single { get<KiloDatabase>().maintenanceDao() }
    single { get<KiloDatabase>().activityDao() }
    single { get<KiloDatabase>().exerciseDao() }
    single { get<KiloDatabase>().programDao() }
    single { get<KiloDatabase>().workoutDao() }
    single { get<KiloDatabase>().backupDao() }
    single { app.kilo.data.BackupService(get(), get(), get(), get()) }
    single { createHttpClient(get()) }

    single { BodyRepository(get(), get()) }
    single { ProfileRepository(get(), get(), get()) }
    single { DiaryRepository(get(), get()) }
    single { SettingsRepository(get(), get()) }
    single { DataResetter(get(), get()) }
    single { FoodRepository(get(), get(), get(), get()) }
    single { OpenAiCompatibleClient(get()) }
    single { FoodAi(get(), get(), get()) }
    single { ChatRepository(get(), get(), get(), get(), get()) }
    single { app.kilo.data.AiTraining(get(), get(), get(), get(), get(), get()) }
    single { app.kilo.ai.TrainingQueries(get(), get(), get(), get(), get()) }
    single { ChatAgent(get()) }
    single { ChatContext(get(), get(), get(), get(), get(), get(), get(), get()) }
    single { ChatTools(get(), get(), get(), get(), get(), get()) }

    single { AppScope() }
    single { SourceSettings(get(), get()) }
    single { MeasurementImporter(get(), get()) }
    single { ActivityRepository(get(), get()) }
    single { SyncService(get(), get(), get(), get(), get(), get(), get()) }
    single { ScaleReadingProcessor(get(), get(), get(), get(), get(), get()) }
    single { ForegroundSession(get(), get(), get(), get(), get()) }
    single { BackgroundSetup(get(), get()) }

    single { ExerciseRepository(get(), get(), get(), get()) }
    single { ProgramRepository(get(), get()) }
    single { WorkoutRepository(get(), get()) }
    single { TrainingSettingsRepository(get(), get()) }
    single { app.kilo.data.ReminderRepository(get(), get(), get()) }
    single { app.kilo.data.ReminderDayReader(get(), get(), get(), get(), get(), get(), get()) }
    single { app.kilo.data.OpenGymImporter(get(), get(), get(), get(), get(), get(), get()) }
    single { WorkoutController(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { app.kilo.ui.today.TodayModel(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { app.kilo.ai.DailyTipService(get(), get(), get()) }

    viewModelOf(::RootViewModel)
    viewModelOf(::OnboardingViewModel)
    viewModelOf(::TodayViewModel)
    viewModelOf(::TrainingSettingsViewModel)
    viewModelOf(::OpenGymImportViewModel)
    viewModelOf(::ProgressViewModel)
    viewModelOf(::RemindersViewModel)
    viewModelOf(::BackupViewModel)
    viewModelOf(::BodyViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::AiSettingsViewModel)
    viewModelOf(::DietViewModel)
    viewModelOf(::FoodFlowViewModel)
    viewModelOf(::ChatViewModel)
    viewModelOf(::DataSourcesViewModel)
    viewModelOf(::TrainingViewModel)
    viewModelOf(::ExerciseLibraryViewModel)
    viewModelOf(::ProgramViewModel)
    viewModelOf(::WorkoutViewModel)
    viewModelOf(::WorkoutSummaryViewModel)
    viewModelOf(::WorkoutHistoryViewModel)
    viewModelOf(::WorkoutEditViewModel)
}

fun kiloModules(platform: Module): List<Module> = listOf(platform, commonModule)
