package app.kilo.ui

import app.kilo.i18n.tr
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.kilo.data.AppClock
import app.kilo.data.Meal
import app.kilo.data.today
import app.kilo.ui.body.BodyScreen
import app.kilo.ui.diet.DietScreen
import app.kilo.ui.food.AddStart
import app.kilo.ui.food.FoodAddScreen
import app.kilo.ui.food.FoodConfirmScreen
import org.koin.compose.koinInject
import app.kilo.ui.components.KiloBottomBar
import app.kilo.ui.components.MainTab
import app.kilo.ui.onboarding.OnboardingScreen
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import app.kilo.ui.chat.ChatScreen
import androidx.compose.runtime.LaunchedEffect
import app.kilo.ui.root.NavRequests
import app.kilo.ui.training.ExerciseLibraryScreen
import app.kilo.ui.training.PickTarget
import app.kilo.ui.training.ProgramScreen
import app.kilo.ui.training.RoutineScreen
import app.kilo.ui.training.TemplatePickerScreen
import app.kilo.ui.training.TrainingScreen
import app.kilo.ui.training.WorkoutEditScreen
import app.kilo.ui.training.WorkoutHistoryScreen
import app.kilo.ui.training.WorkoutScreen
import app.kilo.ui.training.WorkoutSummaryScreen
import app.kilo.ui.root.RootState
import app.kilo.ui.root.RootViewModel
import app.kilo.ui.settings.AiSettingsScreen
import app.kilo.ui.settings.SettingsScreen
import app.kilo.ui.sources.DataSourcesScreen
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.today.TodayScreen
import org.koin.compose.viewmodel.koinViewModel

@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** [feedback]: the beta-only button for noting problems (on in debug and beta builds). */
@Composable
fun KiloApp(feedback: Boolean = false, version: String = "") {
    KiloTheme {
        val root: RootViewModel = koinViewModel()
        val state by root.state.collectAsState()
        val units by koinInject<app.kilo.data.SettingsRepository>().units.collectAsState(app.kilo.domain.Units())
        androidx.compose.runtime.CompositionLocalProvider(
            app.kilo.ui.components.LocalUnits provides units,
            app.kilo.ui.feedback.LocalFeedbackEnabled provides feedback,
            app.kilo.ui.settings.LocalAppVersion provides version,
        ) {
            Box(Modifier.fillMaxSize().background(KiloTheme.colors.background)) {
                when (state) {
                    RootState.Loading -> Unit
                    RootState.NeedsOnboarding -> {
                        androidx.compose.runtime.SideEffect { app.kilo.ui.feedback.CurrentScreen.name = tr("首次设置", "Setup") }
                        OnboardingScreen(editing = false, onDone = {}, onCancel = null)
                    }
                    RootState.Ready -> MainNavHost()
                }
                if (feedback && state != RootState.Loading) app.kilo.ui.feedback.FeedbackOverlay()
            }
        }
    }
}

private sealed interface Route {
    data object Main : Route
    data object Settings : Route
    data object AiSettings : Route
    data object EditGoal : Route
    data class FoodAdd(val token: Long, val meal: Meal, val epochDay: Int, val start: AddStart) : Route
    data object FoodConfirm : Route
    data object DataSources : Route
    data class Library(val target: PickTarget?) : Route
    data object Program : Route
    data class RoutineEdit(val id: Long) : Route
    data object TemplatePicker : Route
    data object Workout : Route
    data class Summary(val id: Long) : Route
    data object History : Route
    data class WorkoutEdit(val id: Long) : Route
    data class ExerciseConfig(val itemId: Long) : Route
    data object TrainingSettings : Route
    data object OpenGymImport : Route
    data object Progress : Route
    data object Reminders : Route
    data object Backup : Route
    data class LiftProgress(val exerciseId: String) : Route
    data class ExerciseDetail(val exerciseId: String) : Route
    data object Feedback : Route
    data object About : Route
}

/** What a feedback note says it was written on. */
private fun screenName(route: Route, tab: MainTab): String = when (route) {
    Route.Main -> tab.label
    Route.Settings -> tr("我的", "Me")
    Route.AiSettings -> tr("AI 设置", "AI settings")
    Route.EditGoal -> tr("资料与目标", "Profile & goal")
    is Route.FoodAdd -> tr("添加食物", "Add food")
    Route.FoodConfirm -> tr("识别结果", "Recognition result")
    Route.DataSources -> tr("体重秤与数据源", "Scales & data sources")
    is Route.Library -> tr("动作库", "Exercise library")
    Route.Program -> tr("训练计划", "Training plan")
    is Route.RoutineEdit -> tr("编辑训练日", "Edit training day")
    Route.TemplatePicker -> tr("选择模板", "Choose a template")
    Route.Workout -> tr("训练中", "Workout")
    is Route.Summary -> tr("训练完成", "Workout complete")
    Route.History -> tr("训练记录", "Workout history")
    is Route.WorkoutEdit -> tr("编辑训练", "Edit workout")
    is Route.ExerciseConfig -> tr("动作设置", "Exercise settings")
    Route.TrainingSettings -> tr("训练设置", "Training settings")
    Route.OpenGymImport -> tr("openGym 导入", "openGym import")
    Route.Progress -> tr("进步", "Progress")
    Route.Reminders -> tr("提醒", "Reminders")
    Route.Backup -> tr("导出与备份", "Export & backup")
    is Route.LiftProgress -> tr("动作进步", "Lift progress")
    is Route.ExerciseDetail -> tr("动作详情", "Exercise details")
    Route.Feedback -> tr("问题反馈", "Feedback")
    Route.About -> tr("关于", "About")
}

@Composable
private fun MainNavHost() {
    val clock = koinInject<AppClock>()
    val stack = remember { mutableStateListOf<Route>(Route.Main) }
    var tab by rememberSaveable { mutableStateOf(MainTab.TODAY) }
    var nextToken by remember { mutableStateOf(1L) }
    fun push(route: Route) {
        stack.add(route)
    }
    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    fun popToMain() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    fun openFoodAdd(meal: Meal, epochDay: Int, start: AddStart) {
        push(Route.FoodAdd(nextToken++, meal, epochDay, start))
    }

    val navRequest by NavRequests.open.collectAsState()
    LaunchedEffect(navRequest) {
        when (navRequest) {
            NavRequests.WORKOUT -> {
                NavRequests.open.value = null
                if (stack.last() != Route.Workout) push(Route.Workout)
            }
            NavRequests.TODAY -> {
                NavRequests.open.value = null
                popToMain()
                tab = MainTab.TODAY
            }
        }
    }

    androidx.compose.runtime.SideEffect { app.kilo.ui.feedback.CurrentScreen.name = screenName(stack.last(), tab) }

    PlatformBackHandler(enabled = stack.size > 1 || tab != MainTab.TODAY) {
        if (stack.size > 1) pop() else tab = MainTab.TODAY
    }

    // Pushed screens slide in from the right and slide back out on return; the one underneath drifts a little.
    androidx.compose.animation.AnimatedContent(
        targetState = stack.size to stack.last(),
        transitionSpec = {
            val forward = targetState.first >= initialState.first
            val spec = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)
            // Opaque pages sliding over each other; no cross-fade, so nothing shows through.
            if (forward) {
                androidx.compose.animation.slideInHorizontally(spec) { it } togetherWith androidx.compose.animation.slideOutHorizontally(spec) { -it / 4 }
            } else {
                (androidx.compose.animation.slideInHorizontally(spec) { -it / 4 } togetherWith androidx.compose.animation.slideOutHorizontally(spec) { it })
                    .apply { targetContentZIndex = -1f }
            }
        },
        contentKey = { it.second },
        label = "routes",
    ) { (_, route) ->
    Box(Modifier.fillMaxSize().background(KiloTheme.colors.background)) {
    when (route) {
        Route.Main -> Column(Modifier.fillMaxSize()) {
            // With the keyboard up (chat input), the bottom bar steps aside so the input sits right on the keyboard.
            val keyboardUp = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            Box(Modifier.weight(1f)) {
                androidx.compose.animation.Crossfade(tab, animationSpec = androidx.compose.animation.core.tween(180), label = "tabs") { shown ->
                when (shown) {
                    MainTab.TODAY -> TodayScreen(
                        onOpenSettings = { push(Route.Settings) },
                        onOpenTab = { tab = it },
                        onAddFood = ::openFoodAdd,
                    )
                    MainTab.TRAINING -> TrainingScreen(
                        onOpenLibrary = { push(Route.Library(null)) },
                        onOpenHistory = { push(Route.History) },
                        onOpenProgram = { push(Route.Program) },
                        onOpenWorkout = { push(Route.Workout) },
                        onOpenSettings = { push(Route.TrainingSettings) },
                        onOpenProgress = { push(Route.Progress) },
                        onOpenSummary = { push(Route.Summary(it)) },
                        onOpenWorkoutEdit = { push(Route.WorkoutEdit(it)) },
                    )
                    MainTab.AI -> ChatScreen(onOpenAiSettings = { push(Route.AiSettings) })
                    MainTab.DIET -> DietScreen(onAddFood = ::openFoodAdd)
                    MainTab.BODY -> BodyScreen(onOpenSources = { push(Route.DataSources) })
                }
                }
            }
            if (!keyboardUp) KiloBottomBar(selected = tab, onSelect = { tab = it })
        }
        is Route.FoodAdd -> FoodAddScreen(
            token = route.token,
            meal = route.meal,
            epochDay = route.epochDay,
            start = route.start,
            onClose = ::pop,
            onRecognized = { push(Route.FoodConfirm) },
            onOpenAiSettings = { push(Route.AiSettings) },
        )
        Route.FoodConfirm -> FoodConfirmScreen(onBack = ::pop, onSaved = ::popToMain)
        Route.Settings -> SettingsScreen(
            onBack = ::pop,
            onOpenAiSettings = { push(Route.AiSettings) },
            onEditGoal = { push(Route.EditGoal) },
            onOpenSources = { push(Route.DataSources) },
            onOpenImport = { push(Route.OpenGymImport) },
            onOpenReminders = { push(Route.Reminders) },
            onOpenBackup = { push(Route.Backup) },
            onOpenFeedback = { push(Route.Feedback) },
            onOpenAbout = { push(Route.About) },
        )
        Route.AiSettings -> AiSettingsScreen(onBack = ::pop)
        Route.DataSources -> DataSourcesScreen(onBack = ::pop)
        Route.EditGoal -> app.kilo.ui.onboarding.ProfileEditScreen(onDone = ::pop, onCancel = ::pop)
        is Route.Library -> ExerciseLibraryScreen(target = route.target, onBack = ::pop, onOpenDetail = { push(Route.ExerciseDetail(it)) })
        is Route.ExerciseDetail -> app.kilo.ui.training.ExerciseDetailScreen(route.exerciseId, onBack = ::pop)
        Route.Feedback -> app.kilo.ui.feedback.FeedbackScreen(onBack = ::pop)
        Route.About -> app.kilo.ui.settings.AboutScreen(onBack = ::pop)
        Route.Program -> ProgramScreen(onBack = ::pop, onOpenRoutine = { push(Route.RoutineEdit(it)) }, onChangeTemplate = { push(Route.TemplatePicker) })
        is Route.RoutineEdit -> RoutineScreen(
            route.id,
            onBack = ::pop,
            onAddExercise = { push(Route.Library(PickTarget.ToRoutine(it))) },
            onOpenConfig = { push(Route.ExerciseConfig(it)) },
            onReplace = { id, like -> push(Route.Library(PickTarget.ReplaceInRoutine(id, like))) },
        )
        is Route.ExerciseConfig -> app.kilo.ui.training.ExerciseConfigScreen(
            route.itemId,
            onBack = ::pop,
            onReplace = { id, like -> push(Route.Library(PickTarget.ReplaceInRoutine(id, like))) },
            onOpenDetail = { push(Route.ExerciseDetail(it)) },
        )
        Route.TrainingSettings -> app.kilo.ui.training.TrainingSettingsScreen(onBack = ::pop, onOpenImport = { push(Route.OpenGymImport) })
        Route.OpenGymImport -> app.kilo.ui.settings.OpenGymImportScreen(onBack = ::pop)
        Route.Reminders -> app.kilo.ui.settings.RemindersScreen(onBack = ::pop)
        Route.Backup -> app.kilo.ui.settings.BackupScreen(onBack = ::pop)
        Route.Progress -> app.kilo.ui.training.ProgressScreen(onBack = ::pop, onOpenLift = { push(Route.LiftProgress(it)) })
        is Route.LiftProgress -> app.kilo.ui.training.LiftProgressScreen(route.exerciseId, onBack = ::pop)
        Route.TemplatePicker -> TemplatePickerScreen(onBack = ::pop)
        Route.Workout -> WorkoutScreen(
            onCollapse = ::pop,
            onFinished = { id ->
                pop()
                push(Route.Summary(id))
            },
            onAddExercise = { push(Route.Library(PickTarget.ToWorkout(it))) },
            onReplaceExercise = { id, like -> push(Route.Library(PickTarget.Replace(id, like))) },
            onOpenDetail = { push(Route.ExerciseDetail(it)) },
            // The workout ended elsewhere (finished, discarded, notification): leave only if still on top.
            onGone = { if (stack.lastOrNull() == Route.Workout) pop() },
        )
        is Route.Summary -> WorkoutSummaryScreen(route.id, onClose = ::pop)
        Route.History -> WorkoutHistoryScreen(onBack = ::pop, onOpen = { push(Route.WorkoutEdit(it)) })
        is Route.WorkoutEdit -> WorkoutEditScreen(
            route.id,
            onBack = ::pop,
            onAddExercise = { push(Route.Library(PickTarget.ToWorkout(it))) },
            onRepeat = {
                popToMain()
                push(Route.Workout)
            },
        )
    }
    }
    }
}
