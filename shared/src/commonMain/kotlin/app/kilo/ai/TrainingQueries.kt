package app.kilo.ai

import app.kilo.i18n.tr
import app.kilo.data.AiTraining
import app.kilo.data.AppClock
import app.kilo.data.ProgramRepository
import app.kilo.data.TrainingSettingsRepository
import app.kilo.data.WorkoutRepository
import app.kilo.data.localNow
import app.kilo.domain.DateText
import app.kilo.domain.NumberText
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.Schedule
import app.kilo.domain.training.SetPlan
import app.kilo.domain.training.Slot
import app.kilo.domain.training.StatItem
import app.kilo.domain.training.TrainingStats
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus

/** Answers the chat's training questions from the logged workouts and the plan. */
class TrainingQueries(
    private val workouts: WorkoutRepository,
    private val programs: ProgramRepository,
    private val training: AiTraining,
    private val settings: TrainingSettingsRepository,
    private val clock: AppClock,
) {
    private fun n(v: Double) = NumberText.oneDecimalTrim(v)

    private fun setsText(i: StatItem): String = i.work.joinToString(", ") { s ->
        when (i.mode) {
            LogMode.TIME -> tr("${s.sec ?: 0}秒", "${s.sec ?: 0}s")
            LogMode.CARDIO -> tr("${(s.sec ?: 0) / 60}分钟", "${(s.sec ?: 0) / 60} min")
            LogMode.REPS -> if ((s.weight ?: 0.0) > 0) "${n(s.weight!!)}kg×${s.reps ?: 0}" else tr("${s.reps ?: 0}次", "${s.reps ?: 0} reps")
        }
    }

    /** Workouts of the last [days] days, or one exercise's sessions when [exercise] is named. */
    suspend fun recent(days: Int, exercise: String?): String {
        val today = clock.localNow().date
        val all = workouts.statWorkouts(clock.zone).first()
        if (!exercise.isNullOrBlank()) return progress(exercise, all)
        val from = today.minus(days.coerceIn(1, 365), DateTimeUnit.DAY)
        val list = all.filter { it.day > from }
        if (list.isEmpty()) return tr("最近 $days 天没有训练记录。", "No workouts in the last $days days.")
        val weeks = TrainingStats.weeks(all, today, 4)
        val lines = mutableListOf(tr("最近 $days 天共 ${list.size} 次训练,总容量 ${n(list.sumOf { it.volume } / 1000)} 吨。", "${list.size} workouts in the last $days days, total volume ${n(list.sumOf { it.volume } / 1000)} t."))
        lines += tr("近 4 周每周次数:", "Workouts per week over the last 4 weeks: ") + weeks.joinToString(" / ") { "${it.sessions}" }
        list.asReversed().take(15).forEach { w ->
            lines += tr("${w.day}(${DateText.weekday(w.day.dayOfWeek)}) ${w.minutes} 分钟:", "${w.day} (${DateText.weekday(w.day.dayOfWeek)}) ${w.minutes} min: ") +
                w.items.filter { it.work.isNotEmpty() }.joinToString(";") { "${it.exercise?.name ?: it.exerciseId} ${setsText(it)}" }
        }
        return lines.joinToString("\n")
    }

    private suspend fun progress(name: String, all: List<app.kilo.domain.training.StatWorkout>): String {
        val ex = training.resolve(name) ?: return tr("动作库里没有找到「$name」。", "“$name” isn't in the exercise library.")
        val series = TrainingStats.lifts(all).firstOrNull { it.exerciseId == ex.id } ?: return tr("还没有练过${ex.name}。", "Hasn't done ${ex.name} yet.")
        val today = clock.localNow().date
        val lines = mutableListOf(tr("${ex.name}:共 ${series.sessions} 次训练,最近一次 ${series.lastDay}。", "${ex.name}: ${series.sessions} sessions, most recent ${series.lastDay}."))
        series.current?.let { lines += tr("估算 1RM 最近 ${n(series.recentBest(today) ?: it)} kg,历史最好 ${n(series.e1rm.maxOf { p -> p.value })} kg", "Estimated 1RM recently ${n(series.recentBest(today) ?: it)} kg, all-time best ${n(series.e1rm.maxOf { p -> p.value })} kg") + (series.change(today)?.let { d -> tr(",近 4 周变化 ${if (d >= 0) "+" else ""}${n(d)} kg", ", change over the last 4 weeks ${if (d >= 0) "+" else ""}${n(d)} kg") } ?: "") }
        series.bestWeight.maxByOrNull { it.value }?.let { lines += tr("最大重量 ${n(it.value)} kg(${it.day})", "Heaviest ${n(it.value)} kg (${it.day})") }
        all.filter { w -> w.items.any { it.exerciseId == ex.id && it.work.isNotEmpty() } }.takeLast(5).asReversed().forEach { w ->
            lines += "${w.day}:" + w.items.filter { it.exerciseId == ex.id }.joinToString(";") { setsText(it) }
        }
        nextTarget(ex.id)?.let { lines += it }
        return lines.joinToString("\n")
    }

    /** What the plan asks for next time, with the reason. */
    private suspend fun nextTarget(exerciseId: String): String? {
        val program = programs.activeNow() ?: return null
        val routine = program.routines.firstOrNull { r -> r.exercises.any { it.exerciseId == exerciseId } } ?: return null
        val re = routine.exercises.first { it.exerciseId == exerciseId }
        val history = workouts.history(listOf(exerciseId))[exerciseId].orEmpty()
        val built = SetPlan.build(Slot.of(re, null, routine), history, settings.current())
        val t = built.target
        val firstWork = built.units.firstOrNull { !it.first().warmup }?.first()
        val what = listOfNotNull(firstWork?.weight?.takeIf { it > 0 }?.let { "${n(it)} kg" }, tr("${t.sets} 组", "${t.sets} sets"), t.reps?.let { tr("$it 次", "$it reps") }).joinToString(" · ")
        return tr("下次计划(${routine.name}):$what", "Next time (${routine.name}): $what") + (t.why?.let { tr("。$it", ". $it") } ?: "")
    }

    /** The current plan, its days and what is due today. */
    suspend fun plan(): String {
        val program = programs.activeNow() ?: return tr("还没有训练计划。", "No training plan yet.")
        val today = clock.localNow().date
        val lines = mutableListOf(tr("计划:${program.name}(${program.mode.label},每周 ${program.sessionsPerWeek} 次)", "Plan: ${program.name} (${program.mode.label}, ${program.sessionsPerWeek}× a week)"))
        val known = program.routines.flatMap { r -> r.exercises.map { it.exerciseId } }.distinct().associateWith { nameOf(it) }
        program.routines.forEach { r ->
            val days = program.days.filterValues { it == r.id }.keys.sorted().joinToString(app.kilo.i18n.tr("", "/")) { DateText.weekdayShort(kotlinx.datetime.DayOfWeek(it)) }
            lines += "· ${r.name}" + (if (days.isNotEmpty()) tr("(周$days)", " ($days)") else "") + ":" +
                r.exercises.joinToString(",") { e -> "${known[e.exerciseId] ?: e.exerciseId} ${e.sets}×" + (if (e.failure) tr("力竭", "to failure") else "${e.repsMin?.let { m -> if (e.repsMax != null && m < e.repsMax) "$m–" else "" } ?: ""}${e.repsMax ?: e.repsMin ?: ""}") }
        }
        val last = workouts.lastOfProgram(program.id)?.routineId
        val overrides = programs.dayPlans(today.toEpochDays(), today.toEpochDays() + 1).first()
        val due = Schedule.dueOn(program, today, last, overrides)
        lines += if (due != null) tr("今天:${due.name}", "Today: ${due.name}") else tr("今天:休息", "Today: rest")
        return lines.joinToString("\n")
    }

    private val names = mutableMapOf<String, String>()

    private suspend fun nameOf(id: String): String = names.getOrPut(id) { training.resolveId(id)?.name ?: id }
}
