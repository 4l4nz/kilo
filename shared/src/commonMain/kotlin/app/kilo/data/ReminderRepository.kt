package app.kilo.data

import app.kilo.i18n.tr
import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import app.kilo.domain.training.Schedule
import app.kilo.domain.training.ScheduleMode
import app.kilo.sources.Reminders
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json

/** Daily reminders (PRD NT-02, BD-08), each with its own time or off. */
enum class ReminderKind(val label: String, val default: LocalTime) {
    WEIGH(tr("称重", "Weigh-in"), LocalTime(7, 30)),
    BREAKFAST(tr("早餐", "Breakfast"), LocalTime(9, 30)),
    LUNCH(tr("午餐", "Lunch"), LocalTime(13, 30)),
    DINNER(tr("晚餐", "Dinner"), LocalTime(20, 0)),
    TRAINING(tr("训练", "Training"), LocalTime(18, 0)),
    WATER(tr("饮水", "Water"), LocalTime(16, 0)),
}

/** What the day looks like when a reminder fires. */
data class ReminderDay(
    val weighed: Boolean,
    val meals: Set<Meal>,
    val waterMl: Int,
    val waterGoalMl: Int,
    val trainedToday: Boolean,
    val trainingActive: Boolean,
    /** The routine due today, or null on a rest day. */
    val dueRoutine: String?,
    val dueExercises: Int,
    val scaleBound: Boolean,
)

/** Whether a reminder has anything to say, and what (pure, for tests). */
object ReminderCheck {
    fun message(kind: ReminderKind, day: ReminderDay): Pair<String, String>? = when (kind) {
        ReminderKind.WEIGH -> if (day.weighed) null else tr("晨起称重", "Morning weigh-in") to (if (day.scaleBound) tr("站上体重秤即可自动记录", "Step on the scale and it logs itself") else tr("记录今天的体重", "Log today's weight"))
        ReminderKind.BREAKFAST -> meal(Meal.BREAKFAST, day)
        ReminderKind.LUNCH -> meal(Meal.LUNCH, day)
        ReminderKind.DINNER -> meal(Meal.DINNER, day)
        ReminderKind.TRAINING -> when {
            day.trainedToday || day.trainingActive || day.dueRoutine == null -> null
            else -> tr("今天练${day.dueRoutine}", "${day.dueRoutine} today") to tr("${day.dueExercises} 个动作，准备好了就开始", "${day.dueExercises} exercises, start when you're ready")
        }
        ReminderKind.WATER -> if (day.waterMl >= day.waterGoalMl) null else tr("喝点水", "Have some water") to tr("今天 ${day.waterMl} / ${day.waterGoalMl} ml", "Today ${day.waterMl} / ${day.waterGoalMl} ml")
    }

    private fun meal(meal: Meal, day: ReminderDay) = if (meal in day.meals) null else tr("记录${meal.label}", "Log ${meal.label.lowercase()}") to tr("还没有记录${meal.label}", "No ${meal.label.lowercase()} logged yet")
}

class ReminderRepository(
    private val dao: SettingDao,
    private val sources: SourceSettings,
    private val reminders: Reminders,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Kind → time, or absent when off. The weigh-in time lives with the scale settings, as before. */
    val times: Flow<Map<ReminderKind, LocalTime>> = combine(dao.observe(KEY).map(::decode), sources.weighReminder) { others, weigh ->
        others + listOfNotNull(weigh?.let { ReminderKind.WEIGH to it })
    }

    suspend fun timesNow(): Map<ReminderKind, LocalTime> = times.first()

    suspend fun set(kind: ReminderKind, time: LocalTime?) {
        if (kind == ReminderKind.WEIGH) {
            sources.setWeighReminder(time)
            reminders.scheduleWeighReminder(time)
            return
        }
        val cur = decode(dao.get(KEY)).toMutableMap()
        if (time == null) cur.remove(kind) else cur[kind] = time
        dao.put(SettingEntity(KEY, json.encodeToString(cur.mapKeys { it.key.name }.mapValues { it.value.toString() })))
        reminders.scheduleReminder(kind.name, time)
    }

    /** Books every reminder again (after a reboot or an update). */
    suspend fun rescheduleAll() {
        val all = timesNow()
        ReminderKind.entries.forEach { k ->
            if (k == ReminderKind.WEIGH) reminders.scheduleWeighReminder(all[k]) else reminders.scheduleReminder(k.name, all[k])
        }
    }

    private fun decode(s: String?): Map<ReminderKind, LocalTime> =
        s?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty().mapNotNull { (k, v) ->
            val kind = runCatching { ReminderKind.valueOf(k) }.getOrNull() ?: return@mapNotNull null
            val t = runCatching { LocalTime.parse(v) }.getOrNull() ?: return@mapNotNull null
            if (kind == ReminderKind.WEIGH) null else kind to t
        }.toMap()

    companion object {
        const val KEY = "reminder.times"
    }
}

/** Reads today for a reminder that is about to fire. */
class ReminderDayReader(
    private val body: BodyRepository,
    private val diary: DiaryRepository,
    private val settings: SettingsRepository,
    private val workouts: WorkoutRepository,
    private val programs: ProgramRepository,
    private val sources: SourceSettings,
    private val clock: AppClock,
) {
    suspend fun read(): ReminderDay {
        val today = clock.today()
        val day = today.toEpochDays()
        val latest = body.latest.first()
        val done = workouts.doneBetweenNow(clock.startOf(today), clock.startOf(today.plus(1, DateTimeUnit.DAY)))
        val program = programs.activeNow()
        val due = program?.let { p ->
            val overrides = programs.dayPlans(day, day + 1).first()
            when (p.mode) {
                ScheduleMode.WEEK -> Schedule.dueOn(p, today, null, overrides)
                ScheduleMode.ROTATION -> {
                    // A rotation trains on any day: remind while this week is short of its sessions.
                    val monday = today.minus(today.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
                    val week = workouts.doneBetweenNow(clock.startOf(monday), clock.startOf(today)).size
                    if (overrides[day]?.rest == true || week >= p.perWeek) null
                    else Schedule.dueOn(p, today, workouts.lastOfProgram(p.id)?.routineId, overrides)
                }
            }
        }
        return ReminderDay(
            weighed = latest != null && clock.localDateOf(latest.at) == today,
            meals = diary.food(day).first().map { it.meal }.toSet(),
            waterMl = diary.waterMl(day).first(),
            waterGoalMl = settings.waterGoalMl.first(),
            trainedToday = done.isNotEmpty(),
            trainingActive = workouts.activeEntity() != null,
            dueRoutine = due?.name,
            dueExercises = due?.exercises?.size ?: 0,
            scaleBound = sources.scaleNow() != null,
        )
    }
}
