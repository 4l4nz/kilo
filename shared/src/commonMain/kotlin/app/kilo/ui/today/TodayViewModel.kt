package app.kilo.ui.today

import app.kilo.i18n.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.ActivityRepository
import app.kilo.data.AppClock
import app.kilo.data.MeasurementSource
import app.kilo.data.SourceSettings
import app.kilo.domain.ActivityEnergy
import app.kilo.domain.DayActivity
import app.kilo.data.BodyMeasurement
import app.kilo.data.BodyRepository
import app.kilo.data.DiaryRepository
import app.kilo.data.FoodEntry
import app.kilo.data.Goal
import app.kilo.data.Meal
import app.kilo.data.ProfileRepository
import app.kilo.data.SettingsRepository
import app.kilo.data.UserProfile
import app.kilo.data.localDateOf
import app.kilo.data.localNow
import app.kilo.data.startOf
import app.kilo.data.today
import kotlinx.datetime.plus
import app.kilo.domain.DateText
import app.kilo.domain.DayEnergy
import app.kilo.domain.DayEnergyCalculator
import app.kilo.domain.DayEnergyInput
import app.kilo.domain.Energy
import app.kilo.domain.MealPlanner
import app.kilo.domain.MealSlot
import app.kilo.domain.Nutrition
import app.kilo.data.toSlot
import app.kilo.domain.WeightTrend
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt

data class MacroProgress(val current: Int, val target: Int)

enum class TaskAction { WEIGH, ADD_WATER, ADD_FOOD, ACTIVITY, TRAINING }

data class TodayTask(
    val key: String,
    val title: String,
    val subtitle: String?,
    val done: Boolean,
    val trailingValue: String?,
    val trailingUnit: String?,
    val action: TaskAction,
    val meal: Meal? = null,
    /** Suggested macros for a meal not logged yet, shown under the subtitle. */
    val recommended: Nutrition? = null,
)

data class WeightSummary(
    val latestKg: Double,
    val timeLabel: String,
    val sourceLabel: String,
    val isToday: Boolean,
    val trendKg: Double?,
    val weeklyChangeKg: Double?,
    val targetKg: Double,
    val spark: List<Double>,
)

data class TodayUiState(
    val epochDay: Int,
    val isToday: Boolean,
    /** 今日 / 昨天 / 前天 / 11月20日. */
    val title: String,
    val dateLabel: String,
    val budget: Int,
    val intake: Int,
    val exercise: Int,
    val energy: DayEnergy,
    val protein: MacroProgress,
    val carbs: MacroProgress,
    val fat: MacroProgress,
    val tasks: List<TodayTask>,
    val weight: WeightSummary?,
    val waterMl: Int,
    val waterGoalMl: Int,
    val currentMeal: Meal,
    val units: app.kilo.domain.Units = app.kilo.domain.Units(),
) {
    val doneCount: Int get() = tasks.count { it.done }
}

private data class DayData(
    val date: LocalDate,
    val isToday: Boolean,
    val food: List<FoodEntry>,
    val waterMl: Int,
    val waterGoalMl: Int,
    val activity: DayActivity?,
    val stepGoal: Int,
    /** Workouts logged in Kilo that day. */
    val workouts: List<app.kilo.data.db.WorkoutEntity> = emptyList(),
    /** The routine planned for the day, if any. */
    val due: app.kilo.domain.training.Routine? = null,
    /** The last weigh-in up to the end of the day, and the weeks before it. */
    val latest: BodyMeasurement? = null,
    val history: List<BodyMeasurement> = emptyList(),
)

/** Builds the Today page from the repositories; shared by the page and the home-screen widget. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayModel(
    profiles: ProfileRepository,
    private val body: BodyRepository,
    private val diary: DiaryRepository,
    private val settings: SettingsRepository,
    private val activity: ActivityRepository,
    private val sources: SourceSettings,
    private val programs: app.kilo.data.ProgramRepository,
    private val workouts: app.kilo.data.WorkoutRepository,
    private val clock: AppClock,
) {
    /** (shown day, today): a selection that is not in the past falls back to today. */
    private fun days(selected: Flow<Int?>, ticker: Flow<LocalDateTime>): Flow<Pair<LocalDate, LocalDate>> = combine(ticker.map { it.date }.distinctUntilChanged(), selected) { today, sel ->
        (sel?.let { LocalDate.fromEpochDays(it) }?.takeIf { it < today } ?: today) to today
    }.distinctUntilChanged()

    private fun dayData(selected: Flow<Int?>, ticker: Flow<LocalDateTime>): Flow<DayData> = days(selected, ticker).flatMapLatest { (date, today) ->
        val day = date.toEpochDays()
        val isToday = date == today
        val base = combine(diary.food(day), diary.waterMl(day), settings.waterGoalMl, activity.day(day), sources.stepGoal) { food, water, goal, act, steps ->
            DayData(date, isToday, food, water, goal, act, steps)
        }
        val logged = workouts.doneBetween(clock.startOf(date), clock.startOf(date.plus(1, DateTimeUnit.DAY)))
        // Only today shows the planned training; a past day shows what was logged.
        val plan = if (!isToday) flowOf(null) else combine(programs.active, workouts.recent(30), programs.dayPlans(day, day + 1)) { program, recent, overrides ->
            program?.let { p -> app.kilo.domain.training.Schedule.dueOn(p, date, recent.firstOrNull { it.programId == p.id }?.routineId, overrides) }
        }
        val weights = date.plus(1, DateTimeUnit.DAY).let { next ->
            combine(body.latestBefore(clock.startOf(next)), body.between(clock.startOf(date.minus(WEIGHT_HISTORY_DAYS, DateTimeUnit.DAY)), clock.startOf(next))) { l, h -> l to h }
        }
        combine(base, logged, plan, weights) { d, w, due, (latest, history) -> d.copy(workouts = w, due = due, latest = latest, history = history) }
    }

    private val profileGoal: Flow<Pair<UserProfile?, Goal?>> = combine(profiles.profile, profiles.goal) { p, g -> p to g }

    /** The page for the selected day (null = today); [ticker] drives the clock-dependent parts. */
    fun state(selected: Flow<Int?>, ticker: Flow<LocalDateTime>): Flow<TodayUiState?> =
        combine(profileGoal, dayData(selected, ticker), ticker, settings.units) { (profile, goal), day, now, units ->
            if (profile == null || goal == null) null else build(profile, goal, day.latest, day.history, day, now, units)
        }

    private fun build(
        profile: UserProfile,
        goal: Goal,
        latest: BodyMeasurement?,
        history: List<BodyMeasurement>,
        day: DayData,
        now: LocalDateTime,
        units: app.kilo.domain.Units,
    ): TodayUiState {
        val ago = now.date.toEpochDays() - day.date.toEpochDays()
        val weightKg = latest?.weightKg ?: goal.startWeightKg
        val bmr = Energy.bmr(profile.sex, weightKg, profile.heightCm, now.year - profile.birthYear)
        val intake = day.food.sumOf { it.kcal }.roundToInt()
        // Kilo's own workouts replace Health Connect's training for a day that has any.
        val activityToday = ActivityEnergy.withWorkouts(
            day.activity,
            day.date.toEpochDays(),
            day.workouts.map { app.kilo.domain.LoggedWorkout(it.name, it.kcal ?: 0.0, (((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000).toInt()) },
        )
        val moved = ActivityEnergy.compute(activityToday, weightKg, bmr, profile.activity, goal.budgetKcal)
        val plannedKcal = day.due?.takeIf { day.workouts.isEmpty() }?.let {
            app.kilo.domain.training.WorkoutMath.kcal(weightKg, app.kilo.domain.training.WorkoutMath.estimatedMinutes(it).toDouble()).roundToInt()
        } ?: 0
        val exercise = moved.exerciseKcal
        val energy = DayEnergyCalculator.compute(
            DayEnergyInput(
                budget = goal.budgetKcal,
                intakeKcal = intake,
                exerciseKcal = exercise,
                bmr = bmr,
                expenditure = bmr * profile.activity.factor,
                trainingKcal = moved.trainingKcal,
            ),
        )
        val targets = MealPlanner.targets(
            daily = Nutrition(goal.budgetKcal.toDouble(), goal.proteinG.toDouble(), goal.carbsG.toDouble(), goal.fatG.toDouble()),
            eaten = day.food.groupBy { it.meal.toSlot() }.mapValues { (_, items) ->
                items.fold(Nutrition.ZERO) { acc, e -> acc + Nutrition(e.kcal, e.proteinG, e.carbsG, e.fatG) }
            },
            recommend = day.isToday,
        )
        return TodayUiState(
            epochDay = day.date.toEpochDays(),
            isToday = day.isToday,
            title = when (ago) {
                0 -> tr("今日", "Today")
                1 -> tr("昨天", "Yesterday")
                2 -> tr("前天", "2 days ago")
                else -> DateText.monthDay(day.date)
            },
            dateLabel = DateText.monthDayWeekday(day.date),
            budget = goal.budgetKcal,
            intake = intake,
            exercise = exercise,
            energy = energy,
            protein = MacroProgress(day.food.sumOf { it.proteinG }.roundToInt(), goal.proteinG),
            carbs = MacroProgress(day.food.sumOf { it.carbsG }.roundToInt(), goal.carbsG),
            fat = MacroProgress(day.food.sumOf { it.fatG }.roundToInt(), goal.fatG),
            tasks = tasks(latest, day.copy(activity = activityToday), targets, plannedKcal, units),
            weight = latest?.let { weightSummary(it, history, goal, day.date) },
            waterMl = day.waterMl,
            waterGoalMl = day.waterGoalMl,
            currentMeal = app.kilo.domain.FoodMath.mealForHour(now.hour).let { Meal.valueOf(it.name) },
            units = units,
        )
    }

    private fun tasks(latest: BodyMeasurement?, day: DayData, targets: Map<MealSlot, MealPlanner.MealTarget>, plannedKcal: Int, units: app.kilo.domain.Units): List<TodayTask> {
        // The setup weight is a starting point; it doesn't tick off the morning weigh-in.
        val weighedToday = latest != null && latest.source != MeasurementSource.SETUP && clock.localDateOf(latest.at) == day.date
        val list = mutableListOf(
            TodayTask(
                key = "weigh",
                title = tr("晨起称重", "Morning weigh-in"),
                subtitle = if (weighedToday) "${timeOf(latest!!.at)} · ${latest.source.label}" else null,
                done = weighedToday,
                trailingValue = if (weighedToday) units.weightText(latest!!.weightKg) else null,
                trailingUnit = if (weighedToday) units.weightLabel else null,
                action = TaskAction.WEIGH,
            ),
        )
        listOf(Meal.BREAKFAST, Meal.LUNCH).forEach { meal -> list += mealTask(meal, day.food, targets, units) }
        list += TodayTask(
            key = "water",
            title = tr("喝水", "Water"),
            subtitle = "${app.kilo.domain.NumberText.grouped(day.waterMl)} / ${app.kilo.domain.NumberText.grouped(day.waterGoalMl)} ml",
            done = day.waterMl >= day.waterGoalMl,
            trailingValue = null,
            trailingUnit = null,
            action = TaskAction.ADD_WATER,
        )
        list += mealTask(Meal.DINNER, day.food, targets, units)
        day.activity?.takeIf { it.sessions > 0 }?.let { a ->
            list += TodayTask(
                key = "training",
                title = tr("训练", "Training"),
                subtitle = (a.sessionTitles.distinct().take(2) + tr("${a.trainingMinutes} 分钟", "${a.trainingMinutes} min")).joinToString(" · "),
                done = true,
                trailingValue = "+" + units.energyText(a.trainingKcal),
                trailingUnit = units.energyLabel,
                action = if (day.workouts.isNotEmpty()) TaskAction.TRAINING else TaskAction.ACTIVITY,
            )
        } ?: day.due?.let { r ->
            list += TodayTask(
                key = "training",
                title = tr("训练", "Training"),
                subtitle = listOf(r.name, r.focus.takeIf { it.isNotBlank() }, tr("约 ${app.kilo.domain.training.WorkoutMath.estimatedMinutes(r)} 分钟", "About ${app.kilo.domain.training.WorkoutMath.estimatedMinutes(r)} min")).filterNotNull().joinToString(" · "),
                done = false,
                trailingValue = if (plannedKcal > 0) "≈" + units.energyText(plannedKcal) else null,
                trailingUnit = if (plannedKcal > 0) units.energyLabel else null,
                action = TaskAction.TRAINING,
            )
        }
        day.activity?.steps?.let { steps ->
            list += TodayTask(
                key = "steps",
                title = tr("步数", "Steps"),
                subtitle = tr("目标 ${app.kilo.domain.NumberText.grouped(day.stepGoal)}", "Goal ${app.kilo.domain.NumberText.grouped(day.stepGoal)}"),
                done = steps >= day.stepGoal,
                trailingValue = app.kilo.domain.NumberText.grouped(steps),
                trailingUnit = tr("步", "steps"),
                action = TaskAction.ACTIVITY,
            )
        }
        return list
    }

    private fun mealTask(meal: Meal, food: List<FoodEntry>, targets: Map<MealSlot, MealPlanner.MealTarget>, units: app.kilo.domain.Units): TodayTask {
        val items = food.filter { it.meal == meal }
        val done = items.isNotEmpty()
        val recommended = targets[meal.toSlot()]?.recommended
        val emptyHint = recommended?.let { r ->
            // Calories plus protein, the one macro worth chasing per meal; the diet page has all three.
            if (r.kcal < 1) tr("今日预算已用完", "Today's budget is used up") else tr("建议 ${units.energyWithUnit(MealPlanner.roundKcal(r.kcal))} · 蛋白质 ${kotlin.math.round(r.proteinG).toInt()} g", "Try ${units.energyWithUnit(MealPlanner.roundKcal(r.kcal))} · protein ${kotlin.math.round(r.proteinG).toInt()} g")
        }
        return TodayTask(
            key = meal.name,
            title = meal.label,
            subtitle = if (done) tr("${timeOf(items.first().createdAt)} · ${items.size} 项", "${timeOf(items.first().createdAt)} · ${items.size} ${if (items.size == 1) "item" else "items"}") else emptyHint,
            done = done,
            trailingValue = if (done) units.energyText(items.sumOf { it.kcal }) else null,
            trailingUnit = if (done) units.energyLabel else null,
            action = TaskAction.ADD_FOOD,
            meal = meal,
            recommended = recommended?.takeIf { !done && it.kcal >= 1 },
        )
    }

    private fun weightSummary(latest: BodyMeasurement, history: List<BodyMeasurement>, goal: Goal, today: LocalDate): WeightSummary {
        val daily = WeightTrend.dailyLast(history.map { Triple(clock.localDateOf(it.at).toEpochDays(), it.at.toEpochMilliseconds(), it.weightKg) })
        val todayDay = today.toEpochDays()
        return WeightSummary(
            latestKg = latest.weightKg,
            timeLabel = timeOf(latest.at),
            sourceLabel = latest.source.label,
            isToday = clock.localDateOf(latest.at) == today,
            trendKg = WeightTrend.trendAt(daily, todayDay),
            weeklyChangeKg = WeightTrend.weeklyChange(daily, todayDay),
            targetKg = goal.targetWeightKg,
            spark = daily.takeLast(14).map { it.kg },
        )
    }

    private fun timeOf(instant: kotlinx.datetime.Instant): String = DateText.clock(instant.toLocalDateTime(clock.zone).time)

    private companion object {
        const val WEIGHT_HISTORY_DAYS = 21
    }
}

class TodayViewModel(
    model: TodayModel,
    private val body: BodyRepository,
    private val diary: DiaryRepository,
    private val clock: AppClock,
    tips: app.kilo.ai.DailyTipService,
    settings: SettingsRepository,
) : ViewModel() {

    private val ticker: Flow<LocalDateTime> = flow {
        while (true) {
            emit(clock.localNow())
            delay(30_000)
        }
    }

    /** The day being looked at as an epoch day, or null to follow today. */
    private val selected = MutableStateFlow<Int?>(null)

    val state: StateFlow<TodayUiState?> = model.state(selected, ticker).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** AI 每日一句 for today; asked again only when the day's record changes (see [app.kilo.ai.TipFacts.key]). */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val tip: StateFlow<String?> = combine(
        state.filterNotNull().filter { it.isToday }.map { tipFacts(it) }.distinctUntilChangedBy { it.key }.debounce(1_500),
        settings.dailyTip,
    ) { facts, on -> facts.takeIf { on } }
        .mapLatest { facts -> facts?.let { tips.tip(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun tipFacts(s: TodayUiState): app.kilo.ai.TipFacts {
        val training = s.tasks.firstOrNull { it.key == "training" }
        return app.kilo.ai.TipFacts(
            epochDay = s.epochDay,
            clock = DateText.clock(clock.localNow().time),
            budget = s.budget,
            intake = s.intake,
            exercise = s.exercise,
            proteinG = s.protein.current,
            proteinTargetG = s.protein.target,
            carbsG = s.carbs.current,
            carbsTargetG = s.carbs.target,
            fatG = s.fat.current,
            fatTargetG = s.fat.target,
            mealsLogged = s.tasks.filter { it.meal != null && it.done }.map { it.title },
            waterMl = s.waterMl,
            waterGoalMl = s.waterGoalMl,
            trained = training?.done == true,
            plannedTraining = training?.takeIf { !it.done }?.subtitle,
            weighed = s.tasks.firstOrNull { it.key == "weigh" }?.done == true,
            units = s.units,
        )
    }

    /** Look at [epochDay]; null, today or a future day go back to today. */
    fun select(epochDay: Int?) {
        selected.value = epochDay?.takeIf { it < clock.today().toEpochDays() }
    }

    /** One day back (-1) or forward (+1); never past today. */
    fun shift(delta: Int) {
        val current = selected.value ?: clock.today().toEpochDays()
        select(current + delta)
    }

    /** A weigh-in for the shown day: now for today, this time of day on a past day. */
    /** Where the weigh-in dialog starts: now, or this time of day on the past day being viewed. */
    fun weighInDefault(): LocalDateTime? = selected.value?.let { LocalDateTime(LocalDate.fromEpochDays(it), clock.localNow().time) }

    fun addWeight(kg: Double, at: kotlinx.datetime.Instant) {
        viewModelScope.launch { body.addManual(kg, at = at) }
    }

    fun addWater(ml: Int = WATER_STEP_ML) {
        val day = selected.value
        viewModelScope.launch { diary.addWater(ml, day) }
    }

    companion object {
        const val WATER_STEP_ML = 250
    }
}
