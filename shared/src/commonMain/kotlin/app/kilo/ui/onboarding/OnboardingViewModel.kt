package app.kilo.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.Goal
import app.kilo.data.ProfileRepository
import app.kilo.data.UserProfile
import app.kilo.data.today
import app.kilo.domain.ActivityLevel
import app.kilo.domain.Energy
import app.kilo.domain.EnergyPlan
import app.kilo.domain.GoalType
import app.kilo.domain.PlanInput
import app.kilo.domain.Sex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.roundToInt

data class OnboardingState(
    val editing: Boolean = false,
    val step: Int = 0,
    val sex: Sex? = null,
    val birthYear: String = "",
    val heightCm: String = "",
    val weightKg: String = "",
    val activity: ActivityLevel? = null,
    val goal: GoalType? = null,
    val targetWeightKg: String = "",
    val ratePerWeekKg: Double = 0.5,
    val originalWeightKg: Double? = null,
    val originalTargetKg: Double? = null,
    val saving: Boolean = false,
    val currentYear: Int = 2026,
    /** Weights are typed in this unit and kept in kg. */
    val units: app.kilo.domain.Units = app.kilo.domain.Units(),
    /** When editing: the fields as loaded, to tell whether anything changed, and the saved budget. */
    val initial: List<Any?>? = null,
    val originalBudget: Int? = null,
    val originalGoal: GoalType? = null,
    val originalStartKg: Double? = null,
) {
    /**
     * The goal's starting weight to save. Editing other things (activity, height, the weekly rate)
     * keeps the goal's progress where it was; a new goal type or target starts from today's weight.
     */
    fun startWeight(weight: Double, goal: GoalType, target: Double): Double {
        val start = originalStartKg ?: return weight
        val sameTarget = originalTargetKg != null && abs(originalTargetKg - target) < 0.05
        return if (editing && goal == originalGoal && sameTarget) start else weight
    }

    internal val fields: List<Any?> get() = listOf(sex, birthYear, heightCm, weightKg, activity, goal, targetWeightKg, ratePerWeekKg)
    val dirty: Boolean get() = initial != null && fields != initial

    /** A typed weight in kg; an unchanged pre-filled value keeps its exact saved kg. */
    private fun kgOf(text: String, original: Double?): Double? {
        val kg = text.toDoubleOrNull()?.let(units::kg) ?: return null
        return if (original != null && abs(original - kg) < 0.05) original else kg
    }

    val birthYearValue: Int? get() = birthYear.toIntOrNull()?.takeIf { it in (currentYear - 90)..(currentYear - 12) }
    val heightValue: Double? get() = heightCm.toDoubleOrNull()?.takeIf { it in 120.0..230.0 }
    val weightValue: Double? get() = kgOf(weightKg, originalWeightKg)?.takeIf { it in 30.0..250.0 }
    val targetValue: Double?
        get() {
            val target = kgOf(targetWeightKg, originalTargetKg)?.takeIf { it in 30.0..250.0 } ?: return null
            val weight = weightValue ?: return target
            return when (goal) {
                GoalType.LOSE -> target.takeIf { it < weight }
                GoalType.GAIN -> target.takeIf { it > weight }
                else -> target
            }
        }

    val canContinue: Boolean
        get() = when (step) {
            0 -> sex != null && birthYearValue != null && heightValue != null && weightValue != null
            1 -> activity != null
            2 -> goal != null && (goal == GoalType.MAINTAIN || targetValue != null)
            else -> plan != null
        }

    val plan: EnergyPlan?
        get() {
            val sex = sex ?: return null
            val year = birthYearValue ?: return null
            val height = heightValue ?: return null
            val weight = weightValue ?: return null
            val activity = activity ?: return null
            val goal = goal ?: return null
            val target = if (goal == GoalType.MAINTAIN) weight else targetValue ?: return null
            return Energy.plan(
                PlanInput(
                    sex = sex,
                    ageYears = currentYear - year,
                    heightCm = height,
                    weightKg = weight,
                    activity = activity,
                    goal = goal,
                    ratePerWeekKg = if (goal == GoalType.MAINTAIN) 0.0 else ratePerWeekKg,
                    targetWeightKg = target,
                ),
            )
        }
}

class OnboardingViewModel(
    private val profiles: ProfileRepository,
    private val body: BodyRepository,
    private val clock: AppClock,
    private val settings: app.kilo.data.SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state

    /** Called each time the screen opens; editing pre-fills from the saved profile and goal. */
    fun start(editing: Boolean) {
        val year = clock.today().year
        _state.value = OnboardingState(editing = editing, currentYear = year)
        viewModelScope.launch {
            val units = settings.units.first()
            _state.update { it.copy(units = units) }
            if (!editing) return@launch
            val profile = profiles.profile.first()
            val goal = profiles.goal.first()
            val latest = body.latest.first()
            val weight = latest?.weightKg ?: goal?.startWeightKg
            _state.update {
                it.copy(
                    sex = profile?.sex,
                    birthYear = profile?.birthYear?.toString().orEmpty(),
                    heightCm = profile?.heightCm?.let(::trimNumber).orEmpty(),
                    weightKg = weight?.let { kg -> trimNumber(units.weight(kg)) }.orEmpty(),
                    activity = profile?.activity,
                    goal = goal?.type,
                    targetWeightKg = goal?.targetWeightKg?.let { kg -> trimNumber(units.weight(kg)) }.orEmpty(),
                    ratePerWeekKg = goal?.ratePerWeekKg?.takeIf { r -> r > 0 } ?: 0.5,
                    originalWeightKg = weight,
                    originalTargetKg = goal?.targetWeightKg,
                    originalBudget = goal?.budgetKcal,
                    originalGoal = goal?.type,
                    originalStartKg = goal?.startWeightKg,
                )
            }
            _state.update { it.copy(initial = it.fields) }
        }
    }

    fun setSex(value: Sex) = _state.update { it.copy(sex = value) }
    fun setBirthYear(value: String) = _state.update { it.copy(birthYear = value) }
    fun setHeight(value: String) = _state.update { it.copy(heightCm = value) }
    fun setWeight(value: String) = _state.update { it.copy(weightKg = value) }
    fun setActivity(value: ActivityLevel) = _state.update { it.copy(activity = value) }
    /** Picking lose or gain fills in a suggested target when there is none yet. */
    fun setGoal(value: GoalType) = _state.update { s ->
        val suggestion = if (s.targetWeightKg.isBlank()) {
            val height = s.heightValue
            val weight = s.weightValue
            if (height != null && weight != null) Energy.suggestedTarget(height, weight, value)?.let { kg -> trimNumber(s.units.weight(kg)) } else null
        } else {
            null
        }
        s.copy(goal = value, targetWeightKg = suggestion ?: s.targetWeightKg)
    }
    fun setTarget(value: String) = _state.update { it.copy(targetWeightKg = value) }
    fun setRate(value: Double) = _state.update { it.copy(ratePerWeekKg = value) }

    fun next() = _state.update { if (it.canContinue && it.step < LAST_STEP) it.copy(step = it.step + 1) else it }
    fun back() = _state.update { if (it.step > 0) it.copy(step = it.step - 1) else it }
    fun goTo(step: Int) = _state.update { it.copy(step = step.coerceIn(0, LAST_STEP)) }

    fun goalDate(state: OnboardingState): LocalDate? {
        val weeks = state.plan?.weeksToGoal ?: return null
        return clock.today().plus((weeks * 7).roundToInt(), DateTimeUnit.DAY)
    }

    /** [budgetOverride] is the floor when the user accepted it in the low-budget dialog. */
    fun save(budgetOverride: Int?, onSaved: () -> Unit) {
        val s = _state.value
        val plan = s.plan ?: return
        val sex = s.sex ?: return
        val weight = s.weightValue ?: return
        val goalType = s.goal ?: return
        if (s.saving) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val budget = budgetOverride ?: plan.budget
            val macros = if (budget == plan.budget) plan.macros else Energy.macrosFor(budget, weight, goalType)
            val target = if (goalType == GoalType.MAINTAIN) weight else s.targetValue!!
            profiles.save(
                profile = UserProfile(sex, s.birthYearValue!!, s.heightValue!!, s.activity!!),
                goal = Goal(
                    type = goalType,
                    startWeightKg = s.startWeight(weight, goalType, target),
                    targetWeightKg = target,
                    ratePerWeekKg = if (goalType == GoalType.MAINTAIN) 0.0 else s.ratePerWeekKg,
                    budgetKcal = budget,
                    proteinG = macros.proteinG,
                    carbsG = macros.carbsG,
                    fatG = macros.fatG,
                ),
                currentWeightKg = weight,
                recordWeight = !s.editing || s.originalWeightKg == null || abs(s.originalWeightKg - weight) > 0.049,
                firstRun = !s.editing,
            )
            _state.update { it.copy(saving = false) }
            onSaved()
        }
    }

    private fun trimNumber(value: Double): String {
        val rounded = (value * 10).roundToInt() / 10.0
        return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
    }

    companion object {
        const val LAST_STEP = 3
    }
}
