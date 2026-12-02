package app.kilo.ai

import app.kilo.i18n.tr
import app.kilo.data.ActionPayload
import app.kilo.data.ActionStatus
import app.kilo.data.AppClock
import app.kilo.data.ChatRepository
import app.kilo.data.FoodPayload
import app.kilo.data.FoodRepository
import app.kilo.data.WaterPayload
import app.kilo.data.WeightPayload
import app.kilo.data.localNow
import app.kilo.data.nutrition
import app.kilo.data.toMeal
import app.kilo.data.toPayload
import app.kilo.data.today
import app.kilo.domain.FoodMath
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToInt

/** Tool definitions for the chat (PRD §4.6 tool list) and the handler that runs them. */
class ChatTools(
    private val chat: ChatRepository,
    private val foods: FoodRepository,
    private val context: ChatContext,
    private val training: app.kilo.data.AiTraining,
    private val queries: TrainingQueries,
    private val clock: AppClock,
) {
    fun handler(messageId: Long, autoConfirm: Boolean): ChatToolHandler = ChatToolHandler { call ->
        val args = runCatching { Json.parseToJsonElement(call.arguments).jsonObject }.getOrElse { JsonObject(emptyMap()) }
        val today = clock.today()
        when (call.name) {
            LOG_FOOD -> logFood(call.arguments, args, today, messageId, autoConfirm)
            LOG_WATER -> {
                val ml = ChatToolArgs.int(args, "ml")?.takeIf { it in 10..5000 } ?: return@ChatToolHandler error(tr("ml 需要在 10 到 5000 之间", "ml must be between 10 and 5000"))
                val date = ChatToolArgs.date(ChatToolArgs.string(args, "date"), today) ?: return@ChatToolHandler error(tr("日期只能是最近 30 天内", "The date must be within the last 30 days"))
                val action = chat.propose(messageId, ActionPayload.Water(WaterPayload(ml, date.toEpochDays())), autoConfirm)
                status(action.status, tr("饮水 $ml ml", "Water $ml ml"))
            }
            LOG_WEIGHT -> {
                val kg = ChatToolArgs.double(args, "kg")?.takeIf { it in 20.0..300.0 } ?: return@ChatToolHandler error(tr("体重需要在 20 到 300 kg 之间", "Weight must be between 20 and 300 kg"))
                val fat = ChatToolArgs.double(args, "body_fat_pct")?.takeIf { it in 2.0..70.0 }
                val date = ChatToolArgs.date(ChatToolArgs.string(args, "date"), today, maxDaysBack = 365)
                    ?: return@ChatToolHandler error(tr("日期只能是最近一年内,且不能是未来", "The date must be within the last year and not in the future"))
                val day = date.toEpochDays().takeIf { date != today }
                val action = chat.propose(messageId, ActionPayload.Weight(WeightPayload(kg, fat, day)), autoConfirm)
                status(action.status, tr("体重 $kg kg", "Weight $kg kg") + (fat?.let { tr(",体脂 $it%", ", body fat $it%") } ?: ""))
            }
            GET_DAY -> {
                val date = ChatToolArgs.date(ChatToolArgs.string(args, "date"), today, maxDaysBack = 365) ?: return@ChatToolHandler error(tr("日期格式应为 YYYY-MM-DD,且不能是未来", "The date must be YYYY-MM-DD and not in the future"))
                result(context.daySummary(date.toEpochDays()))
            }
            GET_WEIGHT -> result(context.weightTrend(ChatToolArgs.int(args, "days") ?: 30))
            LOG_WORKOUT -> logWorkout(args, today, messageId)
            GET_WORKOUTS -> result(queries.recent(ChatToolArgs.int(args, "days") ?: 14, ChatToolArgs.string(args, "exercise")))
            GET_PLAN -> result(queries.plan())
            CREATE_PLAN -> createPlan(args, messageId)
            else -> error(tr("没有这个工具:${call.name}", "No such tool: ${call.name}"))
        }
    }

    private suspend fun logFood(raw: String, args: JsonObject, today: LocalDate, messageId: Long, autoConfirm: Boolean): String {
        val parsed = FoodPrompt.parse(raw) ?: return error(tr("items 格式不对", "items is malformed"))
        if (parsed.items.isEmpty()) return error(tr("没有食物", "No foods"))
        val date = ChatToolArgs.date(ChatToolArgs.string(args, "date"), today) ?: return error(tr("日期只能是最近 30 天内", "The date must be within the last 30 days"))
        val meal = parsed.meal?.toMeal() ?: FoodMath.mealForHour(clock.localNow().hour).toMeal()
        val drafts = FoodAi.toDrafts(parsed.items) { foods.findForMatch(it) }
        val items = drafts.map { it.toPayload() }
        val sure = drafts.all { (it.confidence ?: 0.0) >= AUTO_CONFIDENCE }
        val action = chat.propose(messageId, ActionPayload.Food(FoodPayload(meal.name, date.toEpochDays(), items)), autoConfirm && sure)
        val kcal = items.sumOf { it.nutrition.kcal }.roundToInt()
        return status(action.status, tr("${meal.label} ${items.size} 项,共 $kcal 千卡", "${meal.label} ${items.size} items, $kcal kcal in total"))
    }

    /** A finished workout from what the user said; always a card to confirm. */
    private suspend fun logWorkout(args: JsonObject, today: LocalDate, messageId: Long): String {
        val date = ChatToolArgs.date(ChatToolArgs.string(args, "date"), today) ?: return error(tr("日期只能是最近 30 天内", "The date must be within the last 30 days"))
        val exercises = (args["exercises"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
            val name = ChatToolArgs.string(e, "name") ?: return@mapNotNull null
            val sets = (e["sets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { s ->
                app.kilo.data.WorkoutSetPayload(
                    kg = ChatToolArgs.double(s, "kg")?.takeIf { it in 0.0..500.0 },
                    reps = ChatToolArgs.int(s, "reps")?.takeIf { it in 1..200 },
                    sec = ChatToolArgs.int(s, "sec")?.takeIf { it in 1..7200 },
                    minutes = ChatToolArgs.double(s, "minutes")?.takeIf { it in 0.5..300.0 },
                )
            }.filter { it.reps != null || it.sec != null || it.minutes != null }
            if (sets.isEmpty()) null else app.kilo.data.WorkoutExercisePayload(name, training.resolve(name)?.id, sets)
        }
        if (exercises.isEmpty()) return error(tr("没有动作或组", "No exercises or sets"))
        val start = ChatToolArgs.string(args, "start_time")?.let { t ->
            val parts = t.split(':', '：').mapNotNull { it.trim().toIntOrNull() }
            if (parts.size >= 2 && parts[0] in 0..23 && parts[1] in 0..59) parts[0] * 60 + parts[1] else null
        }
        val minutes = ChatToolArgs.int(args, "minutes")?.takeIf { it in 5..300 } ?: (exercises.sumOf { it.sets.size } * 3).coerceIn(15, 120)
        val payload = app.kilo.data.WorkoutPayload(ChatToolArgs.string(args, "name") ?: tr("训练", "Workout"), date.toEpochDays(), start, minutes, exercises)
        val action = chat.propose(messageId, app.kilo.data.ActionPayload.Workout(payload), autoConfirm = false)
        return status(action.status, tr("训练 ${exercises.size} 个动作 ${exercises.sumOf { it.sets.size }} 组", "Workout: ${exercises.size} exercises, ${exercises.sumOf { it.sets.size }} sets"))
    }

    /** A plan toward the user's goal; a card to confirm, which makes it the current plan. */
    private suspend fun createPlan(args: JsonObject, messageId: Long): String {
        val routines = (args["routines"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { r ->
            val name = ChatToolArgs.string(r, "name") ?: return@mapNotNull null
            val exercises = (r["exercises"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
                val exName = ChatToolArgs.string(e, "name") ?: return@mapNotNull null
                app.kilo.data.PlanExercisePayload(
                    name = exName,
                    exerciseId = training.resolve(exName)?.id,
                    sets = ChatToolArgs.int(e, "sets")?.coerceIn(1, 10) ?: 3,
                    repsMin = ChatToolArgs.int(e, "reps_min")?.coerceIn(1, 100),
                    repsMax = ChatToolArgs.int(e, "reps_max")?.coerceIn(1, 100),
                    sec = ChatToolArgs.int(e, "sec")?.coerceIn(5, 3600),
                    restSec = ChatToolArgs.int(e, "rest_sec")?.coerceIn(0, 600) ?: 0,
                    weightKg = ChatToolArgs.double(e, "weight_kg")?.takeIf { it > 0 },
                )
            }
            if (exercises.isEmpty()) null else app.kilo.data.PlanRoutinePayload(name, ChatToolArgs.string(r, "focus").orEmpty(), exercises)
        }
        if (routines.isEmpty()) return error(tr("计划里没有训练日", "The plan has no training days"))
        val mode = if (ChatToolArgs.string(args, "mode")?.lowercase() == "week") "WEEK" else "ROTATION"
        val days = (args["days"] as? JsonObject)?.mapNotNull { (k, v) ->
            val weekday = k.toIntOrNull() ?: return@mapNotNull null
            val index = (v as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: return@mapNotNull null
            weekday to index
        }?.toMap().orEmpty()
        val perWeek = ChatToolArgs.int(args, "per_week")?.coerceIn(1, 7) ?: if (mode == "WEEK" && days.isNotEmpty()) days.size else 3
        val payload = app.kilo.data.PlanPayload(
            name = ChatToolArgs.string(args, "name") ?: tr("AI 计划", "AI plan"),
            mode = mode,
            perWeek = perWeek,
            routines = routines,
            days = days,
            progression = ChatToolArgs.string(args, "progression")?.uppercase() ?: "DOUBLE",
        )
        val action = chat.propose(messageId, app.kilo.data.ActionPayload.Plan(payload), autoConfirm = false)
        return status(action.status, tr("计划 ${routines.size} 个训练日", "Plan: ${routines.size} training days"))
    }

    private fun status(status: ActionStatus, card: String): String = buildJsonObject {
        put("status", if (status == ActionStatus.CONFIRMED) "recorded" else "pending_confirmation")
        put("card", card)
    }.toString()

    private fun result(text: String): String = buildJsonObject { put("result", text) }.toString()

    private fun error(message: String): String = buildJsonObject { put("error", message) }.toString()

    companion object {
        const val LOG_FOOD = "log_food"
        const val LOG_WATER = "log_water"
        const val LOG_WEIGHT = "log_weight"
        const val GET_DAY = "get_day_summary"
        const val GET_WEIGHT = "get_weight_trend"
        const val LOG_WORKOUT = "log_workout"
        const val GET_WORKOUTS = "get_workouts"
        const val GET_PLAN = "get_training_plan"
        const val CREATE_PLAN = "create_training_plan"

        /** Food records auto-confirm only when every item is at least this sure (PRD AI-04). */
        const val AUTO_CONFIDENCE = 0.75

        val definitions: JsonArray by lazy {
            buildJsonArray {
                tool(LOG_FOOD, tr("记录吃了、喝了的食物(含饮品和照片里的食物)。生成待用户确认的记录卡片。", "Log food and drinks the user had (including drinks and food in photos). Creates an entry card for the user to confirm.")) {
                    FoodPrompt.foodParameters {
                        with(FoodPrompt) { prop("date", "string", tr("日期 YYYY-MM-DD,默认今天", "Date YYYY-MM-DD, defaults to today")) }
                    }
                }
                tool(LOG_WATER, tr("记录喝水量(白水)。生成待用户确认的记录卡片。", "Log plain water. Creates an entry card for the user to confirm.")) {
                    params(required = listOf("ml")) {
                        with(FoodPrompt) {
                            prop("ml", "integer", tr("毫升", "Millilitres"))
                            prop("date", "string", tr("日期 YYYY-MM-DD,默认今天", "Date YYYY-MM-DD, defaults to today"))
                        }
                    }
                }
                tool(LOG_WEIGHT, tr("记录体重,可带体脂率;用户说的是以前某天的体重时填 date。生成待用户确认的记录卡片。", "Log body weight, optionally with body fat; fill in date when the user gives a weight from an earlier day. Creates an entry card for the user to confirm.")) {
                    params(required = listOf("kg")) {
                        with(FoodPrompt) {
                            prop("kg", "number", tr("体重,千克", "Weight in kilograms"))
                            prop("body_fat_pct", "number", tr("体脂率,百分比", "Body fat percentage"))
                            prop("date", "string", tr("日期 YYYY-MM-DD,默认今天", "Date YYYY-MM-DD, defaults to today"))
                        }
                    }
                }
                tool(GET_DAY, tr("查询某一天的热量、三大营养素、各餐记录和饮水。", "Look up one day's calories, macros, meals and water.")) {
                    params(required = listOf("date")) {
                        with(FoodPrompt) { prop("date", "string", tr("日期 YYYY-MM-DD", "Date YYYY-MM-DD")) }
                    }
                }
                tool(GET_WEIGHT, tr("查询最近的体重记录、7 日平均、每周变化和目标。", "Look up recent weigh-ins, the 7-day average, weekly change and the goal.")) {
                    params(required = emptyList()) {
                        with(FoodPrompt) { prop("days", "integer", tr("查询最近多少天,默认 30", "How many recent days, defaults to 30")) }
                    }
                }
                tool(LOG_WORKOUT, tr("记录一次已经做完的力量或有氧训练。生成待用户确认的记录卡片。", "Log a finished strength or cardio workout. Creates an entry card for the user to confirm.")) {
                    buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("date") { put("type", "string"); put("description", tr("日期 YYYY-MM-DD,默认今天", "Date YYYY-MM-DD, defaults to today")) }
                            putJsonObject("name") { put("type", "string"); put("description", tr("训练名称,如 推、腿、跑步", "Workout name, e.g. Push, Legs, Running")) }
                            putJsonObject("start_time") { put("type", "string"); put("description", tr("开始时间 HH:MM", "Start time HH:MM")) }
                            putJsonObject("minutes") { put("type", "integer"); put("description", tr("时长,分钟", "Duration in minutes")) }
                            putJsonObject("exercises") {
                                put("type", "array")
                                putJsonObject("items") {
                                    put("type", "object")
                                    putJsonObject("properties") {
                                        putJsonObject("name") { put("type", "string"); put("description", tr("动作中文名,如 杠铃卧推", "Exercise name as in the library, e.g. barbell bench press")) }
                                        putJsonObject("sets") {
                                            put("type", "array")
                                            putJsonObject("items") {
                                                put("type", "object")
                                                putJsonObject("properties") {
                                                    putJsonObject("kg") { put("type", "number"); put("description", tr("重量,自重动作不填", "Weight; leave out for bodyweight exercises")) }
                                                    putJsonObject("reps") { put("type", "integer") }
                                                    putJsonObject("sec") { put("type", "integer"); put("description", tr("计时动作的秒数", "Seconds for timed exercises")) }
                                                    putJsonObject("minutes") { put("type", "number"); put("description", tr("有氧的分钟数", "Minutes for cardio")) }
                                                }
                                            }
                                        }
                                    }
                                    putJsonArray("required") { add(JsonPrimitive("name")); add(JsonPrimitive("sets")) }
                                }
                            }
                        }
                        putJsonArray("required") { add(JsonPrimitive("exercises")) }
                    }
                }
                tool(GET_WORKOUTS, tr("查询最近的训练记录;给出 exercise 时查这个动作的历史、估算 1RM 和下次计划。", "Look up recent workouts; with exercise, that exercise's history, estimated 1RM and next prescription.")) {
                    params(required = emptyList()) {
                        with(FoodPrompt) {
                            prop("days", "integer", tr("最近多少天,默认 14", "How many recent days, defaults to 14"))
                            prop("exercise", "string", tr("动作名,如 深蹲", "Exercise name, e.g. squat"))
                        }
                    }
                }
                tool(GET_PLAN, tr("查询当前训练计划、每个训练日的动作和今天该练什么。", "Look up the current training plan, each training day's exercises and what's due today.")) {
                    params(required = emptyList()) {}
                }
                tool(CREATE_PLAN, tr("按用户的目标、每周次数和器械生成一个训练计划。生成待用户确认的卡片,确认后成为当前计划。", "Build a training plan from the user's goal, days per week and equipment. Creates a card for the user to confirm; once confirmed it becomes the current plan.")) {
                    buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("name") { put("type", "string") }
                            putJsonObject("mode") { put("type", "string"); put("description", tr("week 按星期固定,rotation 轮换", "week: fixed weekdays, rotation: rotating days")); putJsonArray("enum") { add(JsonPrimitive("week")); add(JsonPrimitive("rotation")) } }
                            putJsonObject("per_week") { put("type", "integer"); put("description", tr("每周训练次数", "Workouts per week")) }
                            putJsonObject("progression") { put("type", "string"); put("description", tr("linear / double / triple / greyskull,默认 double", "linear / double / triple / greyskull, defaults to double")) }
                            putJsonObject("days") { put("type", "object"); put("description", tr("week 模式:星期几(1=周一…7=周日)→ routines 的下标,如 {\"1\":0,\"3\":1}", "week mode: weekday (1=Monday…7=Sunday) → index into routines, e.g. {\"1\":0,\"3\":1}")) }
                            putJsonObject("routines") {
                                put("type", "array")
                                putJsonObject("items") {
                                    put("type", "object")
                                    putJsonObject("properties") {
                                        putJsonObject("name") { put("type", "string"); put("description", tr("训练日名称,如 推", "Training day name, e.g. Push")) }
                                        putJsonObject("focus") { put("type", "string"); put("description", tr("训练部位,如 胸 肩 三头", "Focus, e.g. chest, shoulders, triceps")) }
                                        putJsonObject("exercises") {
                                            put("type", "array")
                                            putJsonObject("items") {
                                                put("type", "object")
                                                putJsonObject("properties") {
                                                    putJsonObject("name") { put("type", "string"); put("description", tr("动作中文名", "Exercise name as in the library")) }
                                                    putJsonObject("sets") { put("type", "integer") }
                                                    putJsonObject("reps_min") { put("type", "integer") }
                                                    putJsonObject("reps_max") { put("type", "integer") }
                                                    putJsonObject("sec") { put("type", "integer"); put("description", tr("计时动作的秒数", "Seconds for timed exercises")) }
                                                    putJsonObject("rest_sec") { put("type", "integer") }
                                                    putJsonObject("weight_kg") { put("type", "number") }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        putJsonArray("required") { add(JsonPrimitive("routines")) }
                    }
                }
            }
        }

        private fun kotlinx.serialization.json.JsonArrayBuilder.tool(name: String, description: String, parameters: () -> JsonObject) {
            addJsonObject {
                put("type", "function")
                putJsonObject("function") {
                    put("name", name)
                    put("description", description)
                    put("parameters", parameters())
                }
            }
        }

        private fun params(required: List<String>, properties: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties", properties)
            putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
        }
    }
}

/** Lenient readers for tool arguments: models send numbers as strings and dates in loose forms. */
object ChatToolArgs {
    fun string(o: JsonObject, key: String): String? = (o[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    fun double(o: JsonObject, key: String): Double? {
        val p = o[key] as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.content.trim().takeWhile { it.isDigit() || it == '.' }.toDoubleOrNull()
    }

    fun int(o: JsonObject, key: String): Int? = double(o, key)?.roundToInt()

    /** null raw means today; returns null for unparseable dates, future dates, or older than [maxDaysBack]. */
    fun date(raw: String?, today: LocalDate, maxDaysBack: Int = 30): LocalDate? {
        if (raw == null || raw == "today" || raw == "今天") return today // i18n: zh only
        if (raw == "yesterday" || raw == "昨天") return today.minus(1, DateTimeUnit.DAY) // i18n: zh only
        val d = runCatching { LocalDate.parse(raw.take(10)) }.getOrNull() ?: return null
        if (d > today || d < today.minus(maxDaysBack, DateTimeUnit.DAY)) return null
        return d
    }
}
