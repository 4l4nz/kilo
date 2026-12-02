package app.kilo.domain.training

import app.kilo.i18n.tr
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

/** One date's change to the plan: another routine, a rest day, and / or a note. */
data class DayPlan(val epochDay: Int, val routineId: Long?, val rest: Boolean, val note: String?)

/** Which routine is due (PRD WO-03). A date's override wins over the weekly plan (openGym dayPlan). */
object Schedule {
    /** Rotation: the routine after the one done last; the first one before anything is done. */
    fun nextInRotation(program: Program, lastRoutineId: Long?): Routine? {
        val list = program.routines.sortedBy { it.position }
        if (list.isEmpty()) return null
        val i = list.indexOfFirst { it.id == lastRoutineId }
        return if (i < 0) list.first() else list[(i + 1) % list.size]
    }

    /** The routine due on [date]: an override, the weekday's in week mode (null on a rest day), the next one in a rotation. */
    fun dueOn(program: Program, date: LocalDate, lastRoutineId: Long?, overrides: Map<Int, DayPlan> = emptyMap()): Routine? {
        overrides[date.toEpochDays()]?.let { o ->
            if (o.rest) return null
            program.routine(o.routineId)?.let { return it }
        }
        return when (program.mode) {
            ScheduleMode.WEEK -> program.routine(program.days[date.dayOfWeek.isoDayNumber])
            ScheduleMode.ROTATION -> nextInRotation(program, lastRoutineId)
        }
    }

    /** Whether [date] is planned as training (weekday plan or override); rotations count every day as open. */
    fun plannedOn(program: Program, date: LocalDate, overrides: Map<Int, DayPlan> = emptyMap()): Routine? {
        overrides[date.toEpochDays()]?.let { o -> return if (o.rest) null else program.routine(o.routineId) }
        return if (program.mode == ScheduleMode.WEEK) program.routine(program.days[date.dayOfWeek.isoDayNumber]) else null
    }

    /** The next training day after [today] and its routine. */
    fun upcoming(program: Program, today: LocalDate, lastRoutineId: Long?, overrides: Map<Int, DayPlan> = emptyMap()): Pair<LocalDate, Routine>? = when (program.mode) {
        ScheduleMode.WEEK -> (1..7).asSequence()
            .map { today.plus(it, DateTimeUnit.DAY) }
            .mapNotNull { d -> plannedOn(program, d, overrides)?.takeIf { it.exercises.isNotEmpty() }?.let { d to it } }
            .firstOrNull()
        ScheduleMode.ROTATION -> (1..7).asSequence()
            .map { today.plus(it, DateTimeUnit.DAY) }
            .firstOrNull { d -> overrides[d.toEpochDays()]?.rest != true }
            ?.let { d -> (plannedOn(program, d, overrides) ?: nextInRotation(program, lastRoutineId))?.let { d to it } }
    }
}

data class TemplateExercise(
    val exerciseId: String,
    val sets: Int,
    val repsMin: Int?,
    val repsMax: Int?,
    val restSec: Int,
    val progression: ProgressionPolicy = ProgressionPolicy.DOUBLE,
    val failure: Boolean = false,
    val warmups: Int = 0,
    val config: ExerciseConfig = ExerciseConfig(),
)

data class TemplateRoutine(val name: String, val focus: String, val exercises: List<TemplateExercise>)

data class ProgramTemplate(
    val key: String,
    val name: String,
    val summary: String,
    val mode: ScheduleMode,
    val perWeek: Int,
    val routines: List<TemplateRoutine>,
    /** Week mode: weekday (1 = Monday) → index into [routines]. */
    val days: Map<Int, Int> = emptyMap(),
    /** The rule slots following their training day use. */
    val progression: ProgressionPolicy = ProgressionPolicy.LINEAR,
    /** One short line on who the plan suits, shown when choosing one. */
    val intro: String = "",
)

/** Built-in plans (PRD WO-04). Exercise ids are openGym catalogue ids. */
object Templates {
    private fun ex(id: String, sets: Int, min: Int, max: Int, rest: Int = 90, warmups: Int = 0) =
        TemplateExercise(id, sets, min, max, rest, ProgressionPolicy.DOUBLE, warmups = warmups)

    private fun linear(id: String, sets: Int, reps: Int, rest: Int = 180, warmups: Int = 2) =
        TemplateExercise(id, sets, reps, reps, rest, ProgressionPolicy.LINEAR, warmups = warmups)

    private fun toFailure(id: String, sets: Int, rest: Int = 90) =
        TemplateExercise(id, sets, null, null, rest, ProgressionPolicy.OFF, failure = true)

    private val push = TemplateRoutine(
        tr("推", "Push"), tr("胸 肩 三头", "Chest, shoulders, triceps"),
        listOf(
            ex("0025", 4, 6, 8, rest = 150, warmups = 2), // 杠铃卧推
            ex("0314", 3, 8, 10, rest = 120), // 哑铃上斜卧推
            ex("0603", 3, 8, 10), // 杠杆肩部推举
            ex("0334", 4, 12, 15, rest = 60), // 哑铃侧平举
            ex("0200", 3, 10, 12, rest = 60), // 绳索下压(用绳)
            toFailure("0251", 3), // 胸部双杠臂屈伸
        ),
    )
    private val pull = TemplateRoutine(
        tr("拉", "Pull"), tr("背 二头", "Back, biceps"),
        listOf(
            ex("0150", 4, 8, 10, rest = 120, warmups = 1), // 绳索杠高位下拉
            ex("0027", 4, 6, 8, rest = 150, warmups = 1), // 杠铃俯身划船
            ex("0861", 3, 10, 12), // 绳索坐姿划船
            ex("5656", 3, 12, 15, rest = 60), // 绳索站姿面拉(用绳)
            ex("0031", 3, 8, 10, rest = 75), // 杠铃弯举
            ex("0313", 3, 10, 12, rest = 60), // 哑铃锤式弯举
        ),
    )
    private val legs = TemplateRoutine(
        tr("腿", "Legs"), tr("股四 腘绳 臀 小腿", "Quads, hamstrings, glutes, calves"),
        listOf(
            ex("3593", 4, 5, 8, rest = 180, warmups = 2), // 杠铃深蹲
            ex("0085", 3, 8, 10, rest = 150), // 杠铃罗马尼亚硬拉
            ex("0739", 3, 10, 12, rest = 120), // 滑车45度腿举
            ex("0586", 3, 10, 12, rest = 75), // 杠杆俯卧腿弯举
            ex("0585", 3, 12, 15, rest = 75), // 杠杆腿屈伸
            ex("0108", 4, 12, 15, rest = 60), // 杠铃站姿提踵
        ),
    )
    private val upper = TemplateRoutine(
        tr("上", "Upper"), tr("胸 背 肩 手臂", "Chest, back, shoulders, arms"),
        listOf(
            ex("0025", 4, 6, 8, rest = 150, warmups = 2),
            ex("0027", 4, 6, 8, rest = 150),
            ex("0405", 3, 8, 10), // 哑铃坐姿肩部推举
            ex("0150", 3, 10, 12),
            ex("0294", 3, 10, 12, rest = 60), // 哑铃二头弯举
            ex("0201", 3, 10, 12, rest = 60), // 绳索下压
        ),
    )
    private val lower = TemplateRoutine(
        tr("下", "Lower"), tr("股四 腘绳 臀 小腿", "Quads, hamstrings, glutes, calves"),
        listOf(
            ex("3593", 4, 5, 8, rest = 180, warmups = 2),
            ex("0085", 3, 8, 10, rest = 150),
            ex("0739", 3, 10, 12, rest = 120),
            ex("0586", 3, 10, 12, rest = 75),
            ex("0108", 4, 12, 15, rest = 60),
        ),
    )
    private val full = TemplateRoutine(
        tr("全身", "Full body"), tr("全身", "Full body"),
        listOf(
            ex("3593", 3, 6, 8, rest = 150, warmups = 2),
            ex("0289", 3, 8, 10, rest = 120), // 哑铃卧推
            ex("0292", 3, 8, 10, rest = 90), // 哑铃单臂俯身划船
            ex("0405", 3, 8, 10),
            ex("0586", 3, 10, 12, rest = 75),
        ),
    )
    private val fiveA = TemplateRoutine(
        "A", tr("深蹲 卧推 划船", "Squat, bench, row"),
        listOf(linear("3593", 5, 5), linear("0025", 5, 5), linear("0027", 5, 5, warmups = 1)),
    )
    private val fiveB = TemplateRoutine(
        "B", tr("深蹲 推举 硬拉", "Squat, press, deadlift"),
        listOf(linear("3593", 5, 5), linear("1162", 5, 5), linear("0032", 1, 5, warmups = 3)),
    )

    val all: List<ProgramTemplate> = listOf(
        ProgramTemplate("ppl", tr("推拉腿", "Push / pull / legs"), tr("轮换 · 每周 4 次", "Rotation · 4× a week"), ScheduleMode.ROTATION, 4, listOf(push, pull, legs), intro = tr("推、拉、腿分开练，适合有基础", "Push, pull and legs on separate days, for lifters with a base")),
        ProgramTemplate("upper-lower", tr("上下肢", "Upper / lower"), tr("周一 周二 周四 周五", "Mon Tue Thu Fri"), ScheduleMode.WEEK, 4, listOf(upper, lower), mapOf(1 to 0, 2 to 1, 4 to 0, 5 to 1), intro = tr("上下半身隔天练，力量和肌肉兼顾", "Upper and lower body on alternating days, for strength and size")),
        ProgramTemplate("full-body", tr("全身", "Full body"), tr("周一 周三 周五", "Mon Wed Fri"), ScheduleMode.WEEK, 3, listOf(full), mapOf(1 to 0, 3 to 0, 5 to 0), intro = tr("每次练全身，适合新手或时间少", "Whole body each time, for beginners or busy weeks")),
        ProgramTemplate("5x5", "5×5", tr("轮换 · 每周 3 次", "Rotation · 3× a week"), ScheduleMode.ROTATION, 3, listOf(fiveA, fiveB), intro = tr("大重量复合动作，主攻力量", "Heavy compound lifts, built for strength")),
    )
}
