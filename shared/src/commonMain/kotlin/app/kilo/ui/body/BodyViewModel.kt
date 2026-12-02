package app.kilo.ui.body

import app.kilo.i18n.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.AppClock
import app.kilo.data.BodyMeasurement
import app.kilo.data.BodyRepository
import app.kilo.data.Goal
import app.kilo.data.ProfileRepository
import app.kilo.data.UserProfile
import app.kilo.data.localDateOf
import app.kilo.data.today
import app.kilo.domain.BmiClass
import app.kilo.domain.BodyMetrics
import app.kilo.domain.DateText
import app.kilo.domain.DayWeight
import app.kilo.domain.Energy
import app.kilo.domain.GoalType
import app.kilo.domain.Sex
import app.kilo.domain.WeightTrend
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ChartRange(val label: String, val days: Int) {
    WEEK(tr("周", "Week"), 7),
    MONTH(tr("月", "Month"), 30),
    QUARTER(tr("3 月", "3 mo"), 90),
    ALL(tr("全部", "All"), 3650),
}

data class BodyRecord(val id: Long, val dateLabel: String, val timeLabel: String, val source: String, val kg: Double, val bodyFatPct: Double?)

data class GoalProgress(
    val typeLabel: String,
    val startKg: Double,
    val targetKg: Double,
    val currentKg: Double,
    /** current − start; negative means lost. */
    val changeKg: Double,
    val toGoKg: Double,
    /** 0..1 along start → target. */
    val fraction: Float,
    val etaLabel: String?,
    val basisLabel: String?,
)

/** Latest scale composition (PRD BD-06), with where and when it was measured. */
data class CompositionUi(
    val sourceLabel: String,
    val dateLabel: String,
    val bodyFatPct: Double?,
    val muscleKg: Double?,
    val waterPct: Double?,
    val boneKg: Double?,
    val visceralFat: Double?,
    val bmrKcal: Int?,
)

data class BodyUiState(
    val latest: BodyRecord? = null,
    val composition: CompositionUi? = null,
    val trendKg: Double? = null,
    val weeklyChangeKg: Double? = null,
    val range: ChartRange = ChartRange.MONTH,
    val chartPoints: List<DayWeight> = emptyList(),
    val chartTrend: List<DayWeight> = emptyList(),
    val chartFrom: Int = 0,
    val chartTo: Int = 0,
    val goal: GoalProgress? = null,
    val heightCm: Double? = null,
    val age: Int? = null,
    val sexLabel: String? = null,
    val bmi: Double? = null,
    val bmiClass: BmiClass? = null,
    val bodyFatPct: Double? = null,
    val bodyFatDate: String? = null,
    val bmr: Int? = null,
    val dailyBurn: Int? = null,
    val healthyRange: ClosedFloatingPointRange<Double>? = null,
    val records: List<BodyRecord> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class BodyViewModel(
    profiles: ProfileRepository,
    private val body: BodyRepository,
    private val clock: AppClock,
    settings: app.kilo.data.SettingsRepository,
) : ViewModel() {
    private val range = MutableStateFlow(ChartRange.MONTH)

    private val chartHistory = range.flatMapLatest { r -> body.since(r.days).map { rows -> r to rows } }
    private val profileGoal = combine(profiles.profile, profiles.goal) { p, g -> p to g }
    private val fatAndRecent = combine(body.latestBodyFat, body.recent(60), body.latestComposition) { f, r, comp -> Triple(f, r, comp) }

    val state: StateFlow<BodyUiState> = combine(
        profileGoal,
        fatAndRecent,
        chartHistory,
        body.since(RATE_WINDOW_DAYS),
        settings.units,
    ) { (profile, goal), (fat, recent, comp), (r, chartRows), rateRows, units ->
        build(profile, goal, fat, recent, r, chartRows, rateRows, units).copy(composition = comp?.let(::toComposition))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BodyUiState())

    fun setRange(value: ChartRange) {
        range.value = value
    }

    fun add(kg: Double, bodyFatPct: Double?, at: kotlinx.datetime.Instant) {
        viewModelScope.launch { body.addManual(kg, bodyFatPct, at) }
    }

    private val _undo = kotlinx.coroutines.flow.MutableStateFlow<DeletedRecord?>(null)
    /** The record just deleted, while it can still be put back. */
    val undo: kotlinx.coroutines.flow.StateFlow<DeletedRecord?> = _undo

    fun delete(record: BodyRecord) {
        viewModelScope.launch {
            val restore = body.deleteUndoable(record.id) ?: return@launch
            _undo.value = DeletedRecord(tr("已删除 ${record.dateLabel} 的记录", "Deleted the entry from ${record.dateLabel}"), restore)
        }
    }

    fun undoDelete() {
        val deleted = _undo.value ?: return
        _undo.value = null
        viewModelScope.launch { deleted.restore() }
    }

    fun dismissUndo(deleted: DeletedRecord) {
        _undo.compareAndSet(deleted, null)
    }

    private fun daily(rows: List<BodyMeasurement>): List<DayWeight> =
        WeightTrend.dailyLast(rows.map { Triple(clock.localDateOf(it.at).toEpochDays(), it.at.toEpochMilliseconds(), it.weightKg) })

    private fun build(
        profile: UserProfile?,
        goal: Goal?,
        fat: BodyMeasurement?,
        recent: List<BodyMeasurement>,
        range: ChartRange,
        chartRows: List<BodyMeasurement>,
        rateRows: List<BodyMeasurement>,
        units: app.kilo.domain.Units,
    ): BodyUiState {
        val todayDate = clock.today()
        val today = todayDate.toEpochDays()
        val records = recent.map(::toRecord)
        val latest = recent.firstOrNull()
        val rateDaily = daily(rateRows)
        val rate = BodyMetrics.weeklyRate(rateDaily, today)

        val chartDaily = daily(chartRows)
        val chartFrom = if (range == ChartRange.ALL) (chartDaily.firstOrNull()?.epochDay ?: today).coerceAtMost(today - 7) else today - range.days

        val weight = latest?.weightKg
        val height = profile?.heightCm
        val age = profile?.let { todayDate.year - it.birthYear }
        val bmr = if (profile != null && weight != null && age != null) Energy.bmr(profile.sex, weight, profile.heightCm, age) else null
        val bmi = if (weight != null && height != null) BodyMetrics.bmi(weight, height) else null

        return BodyUiState(
            latest = records.firstOrNull(),
            trendKg = WeightTrend.trendAt(rateDaily, today),
            weeklyChangeKg = WeightTrend.weeklyChange(rateDaily, today),
            range = range,
            chartPoints = chartDaily,
            chartTrend = WeightTrend.movingAverage(chartDaily),
            chartFrom = chartFrom,
            chartTo = today,
            goal = if (goal != null && weight != null) progress(goal, weight, rate, todayDate, units) else null,
            heightCm = height,
            age = age,
            sexLabel = profile?.sex?.let { if (it == Sex.MALE) tr("男", "Male") else tr("女", "Female") },
            bmi = bmi,
            bmiClass = bmi?.let(BodyMetrics::bmiClass),
            bodyFatPct = fat?.bodyFatPct,
            bodyFatDate = fat?.let { DateText.monthDay(clock.localDateOf(it.at)) },
            bmr = bmr?.roundToInt(),
            dailyBurn = if (bmr != null && profile != null) (bmr * profile.activity.factor).roundToInt() else null,
            healthyRange = height?.let(BodyMetrics::healthyRange),
            records = records,
        )
    }

    private fun progress(goal: Goal, current: Double, actualRate: Double?, today: LocalDate, units: app.kilo.domain.Units): GoalProgress {
        val start = goal.startWeightKg
        val target = goal.targetWeightKg
        val total = start - target
        val fraction = if (abs(total) < 0.05) 1f else ((start - current) / total).toFloat().coerceIn(0f, 1f)
        val maintain = goal.type == GoalType.MAINTAIN
        val planRate = when (goal.type) {
            GoalType.LOSE -> -goal.ratePerWeekKg
            GoalType.GAIN -> goal.ratePerWeekKg
            GoalType.MAINTAIN -> 0.0
        }
        val actualWeeks = actualRate?.let { BodyMetrics.weeksToTarget(current, target, it) }
        val (weeks, basis) = when {
            maintain -> null to null
            actualWeeks != null -> actualWeeks to tr("按近 4 周 ${units.weightChange(actualRate)} ${units.weightLabel}/周", "Last 4 weeks: ${units.weightChange(actualRate)} ${units.weightLabel}/wk")
            else -> BodyMetrics.weeksToTarget(current, target, planRate) to tr("按计划每周 ${units.weightChange(planRate)} ${units.weightLabel}", "Plan: ${units.weightChange(planRate)} ${units.weightLabel}/wk")
        }
        val eta = weeks?.let { w ->
            if (w <= 0.0) tr("已达成", "Reached") else DateText.yearMonth(today.plus((w * 7).roundToInt(), DateTimeUnit.DAY))
        }
        return GoalProgress(
            typeLabel = when (goal.type) {
                GoalType.LOSE -> tr("减脂", "Fat loss")
                GoalType.GAIN -> tr("增肌", "Muscle gain")
                GoalType.MAINTAIN -> tr("维持", "Maintenance")
            },
            startKg = start,
            targetKg = target,
            currentKg = current,
            changeKg = current - start,
            toGoKg = abs(current - target),
            fraction = fraction,
            etaLabel = eta,
            basisLabel = basis,
        )
    }

    private fun toComposition(m: BodyMeasurement): CompositionUi {
        val c = m.composition
        return CompositionUi(
            sourceLabel = m.source.label,
            dateLabel = DateText.monthDay(clock.localDateOf(m.at)),
            bodyFatPct = c.bodyFatPct,
            muscleKg = c.muscleKg,
            waterPct = c.waterPct,
            boneKg = c.boneKg,
            visceralFat = c.visceralFat,
            bmrKcal = c.bmrKcal,
        )
    }

    private fun toRecord(m: BodyMeasurement): BodyRecord {
        val local = m.at.toLocalDateTime(clock.zone)
        return BodyRecord(m.id, DateText.monthDay(local.date), DateText.clock(local.time), m.source.label, m.weightKg, m.bodyFatPct)
    }

    private companion object {
        const val RATE_WINDOW_DAYS = 35
    }
}

class DeletedRecord(val text: String, val restore: suspend () -> Unit)
