package app.kilo.ui.diet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.AppClock
import app.kilo.data.DiaryRepository
import app.kilo.data.FoodEntry
import app.kilo.data.Meal
import app.kilo.data.ProfileRepository
import app.kilo.data.SettingsRepository
import app.kilo.data.localNow
import app.kilo.data.toMeal
import app.kilo.data.today
import app.kilo.domain.DateText
import app.kilo.domain.FoodMath
import app.kilo.domain.MealPlanner
import app.kilo.domain.Nutrition
import app.kilo.data.toSlot
import app.kilo.ui.today.MacroProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt

data class WeekDay(
    val epochDay: Int,
    val weekday: String,
    val dayOfMonth: Int,
    /** intake / budget; null for days without entries. */
    val ratio: Float?,
    val selected: Boolean,
    val isToday: Boolean,
    val isFuture: Boolean,
)

data class MealGroup(
    val meal: Meal,
    val entries: List<FoodEntry>,
    val kcal: Int,
    val timeLabel: String?,
    val photoPath: String?,
    /** This meal's share of the daily target. */
    val planned: Nutrition,
    /** Today, for a meal with nothing logged: its share of what is left. */
    val recommended: Nutrition?,
)

data class DietUiState(
    val week: List<WeekDay> = emptyList(),
    val selectedDay: Int = 0,
    val dateLabel: String = "",
    val isToday: Boolean = true,
    val budget: Int = 0,
    val intake: Int = 0,
    val protein: MacroProgress = MacroProgress(0, 0),
    val carbs: MacroProgress = MacroProgress(0, 0),
    val fat: MacroProgress = MacroProgress(0, 0),
    val meals: List<MealGroup> = emptyList(),
    /** The meal to expand with quick actions: the current one when viewing today. */
    val focusMeal: Meal? = null,
    val waterMl: Int = 0,
    val waterGoalMl: Int = 2000,
) {
    val remaining: Int get() = budget - intake
}

@OptIn(ExperimentalCoroutinesApi::class)
class DietViewModel(
    private val profiles: ProfileRepository,
    private val diary: DiaryRepository,
    private val settings: SettingsRepository,
    private val clock: AppClock,
    private val todayModel: app.kilo.ui.today.TodayModel,
) : ViewModel() {
    private val selected = MutableStateFlow(clock.today().toEpochDays())

    private val ticker = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(clock.localNow())
            kotlinx.coroutines.delay(60_000)
        }
    }

    /** The day's budget including what training and extra movement earned, the same number Today shows. */
    private fun earnedBudget(day: Int): kotlinx.coroutines.flow.Flow<Int?> =
        todayModel.state(kotlinx.coroutines.flow.flowOf(day.takeIf { it != clock.today().toEpochDays() }), ticker)
            .map { it?.energy?.budgetNow }

    val state: StateFlow<DietUiState> = selected.flatMapLatest { day -> dayState(day).combine(earnedBudget(day)) { st, earned -> if (earned != null) st.copy(budget = earned) else st } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DietUiState())

    private fun dayState(day: Int): kotlinx.coroutines.flow.Flow<DietUiState> = run {
        val date = LocalDate.fromEpochDays(day)
        val monday = date.minus(date.dayOfWeek.ordinal, DateTimeUnit.DAY) // DayOfWeek.MONDAY.ordinal == 0
        val sunday = monday.plus(6, DateTimeUnit.DAY)
        combine(
            profiles.goal,
            diary.food(day),
            diary.dayTotals(monday.toEpochDays(), sunday.toEpochDays()),
            diary.waterMl(day),
            settings.waterGoalMl,
        ) { goal, food, totals, water, waterGoal ->
            val today = clock.today()
            val budget = goal?.budgetKcal ?: 0
            val targets = MealPlanner.targets(
                daily = Nutrition(budget.toDouble(), (goal?.proteinG ?: 0).toDouble(), (goal?.carbsG ?: 0).toDouble(), (goal?.fatG ?: 0).toDouble()),
                eaten = food.groupBy { it.meal.toSlot() }.mapValues { (_, items) ->
                    items.fold(Nutrition.ZERO) { acc, e -> acc + Nutrition(e.kcal, e.proteinG, e.carbsG, e.fatG) }
                },
                recommend = date == today,
            )
            DietUiState(
                week = (0..6).map { offset ->
                    val d = monday.plus(offset, DateTimeUnit.DAY)
                    val e = d.toEpochDays()
                    WeekDay(
                        epochDay = e,
                        weekday = DateText.weekdayInitial(d.dayOfWeek),
                        dayOfMonth = d.dayOfMonth,
                        ratio = totals[e]?.let { if (budget > 0) (it / budget).toFloat() else null },
                        selected = e == day,
                        isToday = d == today,
                        isFuture = d > today,
                    )
                },
                selectedDay = day,
                dateLabel = DateText.monthDayWeekday(date),
                isToday = date == today,
                budget = budget,
                intake = food.sumOf { it.kcal }.roundToInt(),
                protein = MacroProgress(food.sumOf { it.proteinG }.roundToInt(), goal?.proteinG ?: 0),
                carbs = MacroProgress(food.sumOf { it.carbsG }.roundToInt(), goal?.carbsG ?: 0),
                fat = MacroProgress(food.sumOf { it.fatG }.roundToInt(), goal?.fatG ?: 0),
                meals = Meal.entries.map { meal ->
                    val items = food.filter { it.meal == meal }
                    val target = targets.getValue(meal.toSlot())
                    MealGroup(
                        meal = meal,
                        entries = items,
                        kcal = items.sumOf { it.kcal }.roundToInt(),
                        timeLabel = items.firstOrNull()?.createdAt?.let { DateText.clock(it.toLocalDateTime(clock.zone).time) },
                        photoPath = items.firstNotNullOfOrNull { it.photoPath },
                        planned = target.planned,
                        recommended = target.recommended,
                    )
                },
                focusMeal = if (date == today) FoodMath.mealForHour(clock.localNow().hour).toMeal() else null,
                waterMl = water,
                waterGoalMl = waterGoal,
            )
        }
    }

    fun select(epochDay: Int) {
        if (epochDay <= clock.today().toEpochDays()) selected.value = epochDay
    }

    fun shiftWeek(weeks: Int) {
        val target = selected.value + weeks * 7
        selected.value = target.coerceAtMost(clock.today().toEpochDays())
    }

    fun goToday() {
        selected.value = clock.today().toEpochDays()
    }

    fun addWater(ml: Int = 250) {
        viewModelScope.launch { diary.addWater(ml, selected.value) }
    }

    fun removeWater() {
        viewModelScope.launch { diary.undoLastWater(selected.value) }
    }

    fun updateEntry(id: Long, grams: Double?, meal: Meal) {
        viewModelScope.launch { diary.updateEntry(id, grams, meal) }
    }

    private val _undo = kotlinx.coroutines.flow.MutableStateFlow<DeletedEntry?>(null)
    /** The entry just deleted, while it can still be put back. */
    val undo: kotlinx.coroutines.flow.StateFlow<DeletedEntry?> = _undo

    fun deleteEntry(entry: FoodEntry) {
        viewModelScope.launch {
            val restore = diary.deleteEntryUndoable(entry.id) ?: return@launch
            _undo.value = DeletedEntry(entry.id, entry.name, restore)
        }
    }

    fun undoDelete() {
        val deleted = _undo.value ?: return
        _undo.value = null
        viewModelScope.launch { deleted.restore() }
    }

    fun dismissUndo(deleted: DeletedEntry) {
        _undo.compareAndSet(deleted, null)
    }
}

class DeletedEntry(val id: Long, val name: String, val restore: suspend () -> Unit)
