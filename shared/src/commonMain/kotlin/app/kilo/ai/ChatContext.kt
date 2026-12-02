package app.kilo.ai

import app.kilo.i18n.tr
import app.kilo.data.ActivityRepository
import app.kilo.data.AppClock
import app.kilo.data.startOf
import kotlinx.datetime.plus
import app.kilo.data.BodyRepository
import app.kilo.data.DiaryRepository
import app.kilo.data.Meal
import app.kilo.data.ProfileRepository
import app.kilo.data.SettingsRepository
import app.kilo.data.localDateOf
import app.kilo.data.localNow
import app.kilo.data.toSlot
import app.kilo.data.today
import app.kilo.domain.ActivityEnergy
import app.kilo.domain.BodyMetrics
import app.kilo.domain.Energy
import app.kilo.domain.DateText
import app.kilo.domain.MealPlanner
import app.kilo.domain.NumberText
import app.kilo.domain.Nutrition
import app.kilo.domain.WeightTrend
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt

/** What the model is told about the user's day (PRD AI-07): today's numbers in the prompt, other days via tools. */
class ChatContext(
    private val profiles: ProfileRepository,
    private val body: BodyRepository,
    private val diary: DiaryRepository,
    private val settings: SettingsRepository,
    private val activity: ActivityRepository,
    private val workouts: app.kilo.data.WorkoutRepository,
    private val programs: app.kilo.data.ProgramRepository,
    private val clock: AppClock,
) {
    suspend fun systemPrompt(): String {
        val now = clock.localNow()
        val stamp = "${now.date}(${DateText.weekday(now.date.dayOfWeek)})${DateText.clock(now.time)}"
        return RULES + tr("\n\n当前时间:$stamp\n\n今日数据:\n", "\n\nCurrent time: $stamp\n\nToday's data:\n") + daySummary(now.date.toEpochDays()) + tr("\n\n体重:\n", "\n\nWeight:\n") + weightTrend(30)
    }

    suspend fun daySummary(epochDay: Int): String {
        val goal = profiles.goal.first()
        val food = diary.food(epochDay).first()
        val water = diary.waterMl(epochDay).first()
        val waterGoal = settings.waterGoalMl.first()
        val date = LocalDate.fromEpochDays(epochDay)
        val isToday = date == clock.today()
        val eaten = food.fold(Nutrition.ZERO) { acc, e -> acc + Nutrition(e.kcal, e.proteinG, e.carbsG, e.fatG) }
        val lines = mutableListOf(tr("日期:$date(${DateText.weekday(date.dayOfWeek)})", "Date: $date (${DateText.weekday(date.dayOfWeek)})"))
        if (goal != null) {
            lines += tr("每日预算 ${goal.budgetKcal} 千卡;蛋白质 ${goal.proteinG} g,碳水 ${goal.carbsG} g,脂肪 ${goal.fatG} g", "Daily budget ${goal.budgetKcal} kcal; protein ${goal.proteinG} g, carbs ${goal.carbsG} g, fat ${goal.fatG} g")
        }
        lines += tr("已吃 ${eaten.kcal.roundToInt()} 千卡(蛋白质 ${eaten.proteinG.roundToInt()} g,碳水 ${eaten.carbsG.roundToInt()} g,脂肪 ${eaten.fatG.roundToInt()} g)", "Eaten ${eaten.kcal.roundToInt()} kcal (protein ${eaten.proteinG.roundToInt()} g, carbs ${eaten.carbsG.roundToInt()} g, fat ${eaten.fatG.roundToInt()} g)")
        val logged = workouts.doneBetweenNow(clock.startOf(date), clock.startOf(date.plus(1, kotlinx.datetime.DateTimeUnit.DAY)))
        val moved = ActivityEnergy.withWorkouts(
            activity.dayNow(epochDay),
            epochDay,
            logged.map { app.kilo.domain.LoggedWorkout(listOf(it.name, it.focus).filter { s -> s.isNotBlank() }.joinToString(" "), it.kcal ?: 0.0, (((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000).toInt()) },
        )
        if (isToday && logged.isEmpty()) {
            programs.activeNow()?.let { program ->
                val last = workouts.lastOfProgram(program.id)?.routineId
                val overrides = listOfNotNull(programs.dayPlan(epochDay)).associateBy { it.epochDay }
                app.kilo.domain.training.Schedule.dueOn(program, date, last, overrides)?.let { r ->
                    lines += tr("今日计划训练:${listOf(r.name, r.focus).filter { it.isNotBlank() }.joinToString(" · ")},${r.exercises.size} 个动作", "Training planned today: ${listOf(r.name, r.focus).filter { it.isNotBlank() }.joinToString(" · ")}, ${r.exercises.size} exercises")
                }
            }
        }
        var exercise = 0
        if (moved != null) {
            val profile = profiles.profile.first()
            val weight = body.latest.first()?.weightKg ?: goal?.startWeightKg
            if (profile != null && weight != null && goal != null) {
                val bmr = Energy.bmr(profile.sex, weight, profile.heightCm, date.year - profile.birthYear)
                exercise = ActivityEnergy.compute(moved, weight, bmr, profile.activity, goal.budgetKcal).exerciseKcal
            }
            val parts = listOfNotNull(
                moved.steps?.let { tr("步数 $it", "Steps $it") },
                moved.sessions.takeIf { it > 0 }?.let { tr("训练 ${moved.sessionTitles.distinct().joinToString("、")} ${moved.trainingMinutes} 分钟 ${moved.trainingKcal.roundToInt()} 千卡", "Workouts ${moved.sessionTitles.distinct().joinToString(", ")} ${moved.trainingMinutes} min ${moved.trainingKcal.roundToInt()} kcal") },
                tr("运动加回预算 $exercise 千卡", "Exercise added back to the budget $exercise kcal"),
            )
            lines += tr("运动:", "Activity: ") + parts.joinToString(",")
        }
        if (goal != null) lines += tr("还可以吃 ${goal.budgetKcal - eaten.kcal.roundToInt() + exercise} 千卡", "Left to eat ${goal.budgetKcal - eaten.kcal.roundToInt() + exercise} kcal")
        val byMeal = Meal.entries.mapNotNull { meal ->
            val items = food.filter { it.meal == meal }
            if (items.isEmpty()) {
                null
            } else {
                val list = items.joinToString(",") { e ->
                    val amount = e.amountLabel ?: e.grams?.let { "${it.roundToInt()} g" }
                    tr("${e.name}${amount?.let { "($it)" } ?: ""} ${e.kcal.roundToInt()} 千卡", "${e.name}${amount?.let { " ($it)" } ?: ""} ${e.kcal.roundToInt()} kcal")
                }
                tr("${meal.label} ${items.sumOf { it.kcal }.roundToInt()} 千卡:$list", "${meal.label} ${items.sumOf { it.kcal }.roundToInt()} kcal: $list")
            }
        }
        lines += if (byMeal.isEmpty()) tr("已记录:无", "Logged: none") else tr("已记录:", "Logged: ") + byMeal.joinToString(";")
        lines += tr("饮水 $water / $waterGoal ml", "Water $water / $waterGoal ml")
        if (isToday && goal != null) {
            val targets = MealPlanner.targets(
                daily = Nutrition(goal.budgetKcal.toDouble(), goal.proteinG.toDouble(), goal.carbsG.toDouble(), goal.fatG.toDouble()),
                eaten = food.groupBy { it.meal.toSlot() }.mapValues { (_, items) ->
                    items.fold(Nutrition.ZERO) { acc, e -> acc + Nutrition(e.kcal, e.proteinG, e.carbsG, e.fatG) }
                },
                recommend = true,
            )
            val open = Meal.entries.mapNotNull { meal ->
                targets[meal.toSlot()]?.recommended?.let { r ->
                    tr("${meal.label} ${MealPlanner.roundKcal(r.kcal)} 千卡(蛋白质 ${r.proteinG.roundToInt()} g,碳水 ${r.carbsG.roundToInt()} g,脂肪 ${r.fatG.roundToInt()} g)", "${meal.label} ${MealPlanner.roundKcal(r.kcal)} kcal (protein ${r.proteinG.roundToInt()} g, carbs ${r.carbsG.roundToInt()} g, fat ${r.fatG.roundToInt()} g)")
                }
            }
            if (open.isNotEmpty()) lines += tr("还没记录的餐次建议:", "Suggestions for meals not logged yet: ") + open.joinToString(";")
        }
        return lines.joinToString("\n")
    }

    suspend fun weightTrend(days: Int): String {
        val rows = body.since(days.coerceIn(7, 365)).first()
        if (rows.isEmpty()) return tr("近 $days 天没有体重记录", "No weight logged in the last $days days")
        val today = clock.today().toEpochDays()
        val daily = WeightTrend.dailyLast(rows.map { Triple(clock.localDateOf(it.at).toEpochDays(), it.at.toEpochMilliseconds(), it.weightKg) })
        val latest = rows.maxBy { it.at }
        val lines = mutableListOf(
            tr("最新 ${NumberText.oneDecimal(latest.weightKg)} kg(${DateText.monthDay(clock.localDateOf(latest.at))} ${DateText.clock(latest.at.toLocalDateTime(clock.zone).time)})", "Latest ${NumberText.oneDecimal(latest.weightKg)} kg (${DateText.monthDay(clock.localDateOf(latest.at))} ${DateText.clock(latest.at.toLocalDateTime(clock.zone).time)})"),
        )
        WeightTrend.trendAt(daily, today)?.let { lines += tr("7 日平均 ${NumberText.oneDecimal(it)} kg", "7-day average ${NumberText.oneDecimal(it)} kg") }
        WeightTrend.weeklyChange(daily, today)?.let { lines += tr("本周变化 ${NumberText.signedOneDecimal(it)} kg", "Change this week ${NumberText.signedOneDecimal(it)} kg") }
        BodyMetrics.weeklyRate(daily, today)?.let { lines += tr("近 4 周速率 ${NumberText.signedOneDecimal(it)} kg/周", "Rate over the last 4 weeks ${NumberText.signedOneDecimal(it)} kg/week") }
        profiles.goal.first()?.let { lines += tr("目标体重 ${NumberText.oneDecimal(it.targetWeightKg)} kg", "Goal weight ${NumberText.oneDecimal(it.targetWeightKg)} kg") }
        lines += tr("最近记录:", "Recent entries: ") + daily.takeLast(10).joinToString(",") { "${LocalDate.fromEpochDays(it.epochDay)} ${NumberText.oneDecimal(it.kg)}" }
        return lines.joinToString("\n")
    }

    private companion object {
        val RULES = tr(
            """
                你是 Kilo 的饮食、训练和身体记录助手。用户会用文字、照片或语音转写的文字告诉你吃了什么、喝了多少水、体重多少、练了什么,或者问饮食、训练和体重情况。
                规则:
                1. 要记录时调用工具:吃的喝的用 log_food(照片里的食物也是),喝水用 log_water,体重和体脂用 log_weight。一句话里有多样东西时一起记。
                2. 记录不会马上写入,用户要在卡片上确认。工具返回 pending_confirmation 时,用一句话说明已生成记录、请确认,不要把卡片内容再列一遍;返回 recorded 表示已自动记录。
                3. log_food 的估算:每种食物单独一项,成品菜作为一项;grams 是可食部分重量(饮品填毫升);kcal、protein_g、carbs_g、fat_g 是这一份的总量;按中国家庭常见份量估算;拿不准时调低 confidence。用户没说餐次时按当前时间推断。
                4. 回答「还能吃多少」「下一餐吃什么」这类问题用下面的今日数据;问其他日期调用 get_day_summary,问体重变化调用 get_weight_trend。
                5. 训练:用户说练完了什么时用 log_workout 记下每个动作和每组(重量、次数,计时动作用秒,有氧用分钟);问训练记录、某个动作的进步或下次该用多重时用 get_workouts;问今天练什么、计划是什么用 get_training_plan;要按目标定计划时先问清每周几次、器械和经验,再用 create_training_plan,动作名用动作库里的中文名。
                6. 回复用简体中文,简短,一般 1–3 句,数字带单位。
                7. 不做医疗诊断。用户想把热量降到很低(女性每天低于 1200 千卡、男性低于 1500 千卡)、想快速减重或流露出进食障碍迹象时,温和提醒,建议咨询医生或营养师。
            """.trimIndent(),
            """
                You are Kilo's assistant for logging food, training and body measurements. The user tells you, in text, photos or dictated text, what they ate, how much water they drank, what they weigh or how they trained, or asks about their diet, training and weight.
                Rules:
                1. Call a tool to log things: log_food for food and drinks (including food in photos), log_water for water, log_weight for weight and body fat. Log everything in a message together.
                2. Entries aren't written straight away; the user confirms them on a card. When a tool returns pending_confirmation, say in one sentence that the entry is ready to confirm, without repeating the card; recorded means it was logged automatically.
                3. Estimating for log_food: one item per food, a prepared dish is one item; give each name in plain English and name_zh as its common Simplified Chinese name; grams is the edible weight (millilitres for drinks); kcal, protein_g, carbs_g and fat_g are totals for that amount; estimate from typical home portions; lower confidence when unsure. If the user doesn't say which meal, infer it from the current time.
                4. Answer questions like "how much can I still eat" or "what should I eat next" from today's data below; for other dates call get_day_summary, and for weight changes call get_weight_trend.
                5. Training: when the user says what they did, log each exercise and set with log_workout (weight and reps, seconds for timed exercises, minutes for cardio); for workout history, progress on an exercise or what weight to use next, call get_workouts; for what's on today or what the plan is, call get_training_plan; to build a plan for a goal, first ask how many days a week, what equipment and how experienced they are, then call create_training_plan using the exercises' English names from the library.
                6. Reply in English, briefly, usually 1–3 sentences, with units on numbers.
                7. Don't give medical diagnoses. If the user wants to eat very little (under 1,200 kcal a day for women or 1,500 for men), wants to lose weight fast or shows signs of an eating disorder, gently point it out and suggest they talk to a doctor or dietitian.
            """.trimIndent(),
        )
    }
}
