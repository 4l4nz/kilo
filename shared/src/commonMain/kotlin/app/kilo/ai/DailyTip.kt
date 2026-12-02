package app.kilo.ai

import app.kilo.i18n.tr
import app.kilo.data.SettingsRepository
import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import app.kilo.domain.NumberText
import app.kilo.domain.Units
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** What the tip is written from: the Today page's numbers for the current day. */
data class TipFacts(
    val epochDay: Int,
    val clock: String,
    val budget: Int,
    val intake: Int,
    val exercise: Int,
    val proteinG: Int,
    val proteinTargetG: Int,
    val carbsG: Int,
    val carbsTargetG: Int,
    val fatG: Int,
    val fatTargetG: Int,
    /** 早餐 / 午餐 / 晚餐 / 加餐 already logged. */
    val mealsLogged: List<String>,
    val waterMl: Int,
    val waterGoalMl: Int,
    val trained: Boolean,
    /** The training planned for today and not done yet. */
    val plannedTraining: String?,
    val weighed: Boolean,
    val units: Units,
) {
    /**
     * A new tip only when the day's record changes: another meal, about 200 kcal more or less,
     * a finished workout or the water goal. Opening the page again reuses the cached tip.
     */
    val key: String
        // The language is part of the key, so switching languages fetches a tip in the new one.
        get() = listOf(app.kilo.i18n.Lang.current, epochDay, mealsLogged.joinToString(","), intake / 200, exercise / 200, trained, waterMl >= waterGoalMl, weighed).joinToString("|")
}

/** AI 每日一句 (PRD TD-09). */
object DailyTipPrompt {
    val SYSTEM: String = tr(
        "你是健身与饮食记录应用 Kilo 里的助手。根据用户今天到目前为止的数据,给出一句中文提示," +
            "不超过 30 个字,只说此刻最有用的一件事,比如蛋白质还差多少、下一餐怎么吃、该喝水了、训练后怎么补充。" +
            "数字和单位照用户的数据写。不要寒暄、不要列表、不要引号、不要表情。",
        "You are the assistant in Kilo, a fitness and food logging app. From the user's data so far today, give one tip in English, " +
            "at most 20 words, saying only the single most useful thing right now, such as how much protein is still missing, what to eat next, that it's time for water, or how to refuel after training. " +
            "Write numbers and units as in the user's data. No greetings, lists, quotes or emoji.",
    )

    fun facts(f: TipFacts): String {
        val u = f.units
        return buildString {
            appendLine(tr("现在 ${f.clock}", "Now ${f.clock}"))
            appendLine(tr("热量预算 ${u.energyWithUnit(f.budget)},已吃 ${u.energyWithUnit(f.intake)},运动消耗 ${u.energyWithUnit(f.exercise)},还可以吃 ${u.energyWithUnit(f.budget - f.intake + f.exercise)}", "Calorie budget ${u.energyWithUnit(f.budget)}, eaten ${u.energyWithUnit(f.intake)}, exercise ${u.energyWithUnit(f.exercise)}, left ${u.energyWithUnit(f.budget - f.intake + f.exercise)}"))
            appendLine(tr("蛋白质 ${f.proteinG}/${f.proteinTargetG} g,碳水 ${f.carbsG}/${f.carbsTargetG} g,脂肪 ${f.fatG}/${f.fatTargetG} g", "Protein ${f.proteinG}/${f.proteinTargetG} g, carbs ${f.carbsG}/${f.carbsTargetG} g, fat ${f.fatG}/${f.fatTargetG} g"))
            appendLine(tr("已记录的餐:", "Meals logged: ") + f.mealsLogged.ifEmpty { listOf(tr("无", "none")) }.joinToString(tr("、", ", ")))
            appendLine(tr("饮水 ${NumberText.grouped(f.waterMl)}/${NumberText.grouped(f.waterGoalMl)} ml", "Water ${NumberText.grouped(f.waterMl)}/${NumberText.grouped(f.waterGoalMl)} ml"))
            appendLine(
                when {
                    f.trained -> tr("今天已训练", "Already trained today")
                    f.plannedTraining != null -> tr("今天计划训练:${f.plannedTraining},还没练", "Training planned today: ${f.plannedTraining}, not done yet")
                    else -> tr("今天没有安排训练", "No training planned today")
                },
            )
            append(if (f.weighed) tr("今天已称重", "Weighed in today") else tr("今天还没称重", "Not weighed in yet today"))
        }
    }

    fun request(model: String, facts: TipFacts): JsonObject = buildJsonObject {
        put("model", model)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "system")
                put("content", SYSTEM)
            }
            addJsonObject {
                put("role", "user")
                put("content", facts(facts))
            }
        }
    }

    /** One line, no wrapping quotes, capped so it fits the card. */
    fun clean(text: String?): String? {
        val line = text?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        val unquoted = line.trim('"', '“', '”', '「', '」', '\'', ' ')
        return unquoted.takeIf { it.isNotEmpty() }?.let { if (it.length > MAX_CHARS) it.take(MAX_CHARS) + "…" else it }
    }

    private const val MAX_CHARS = 60
}

/** Fetches and caches the tip; nothing is sent when it is off or no model is set up. */
class DailyTipService(
    private val client: OpenAiCompatibleClient,
    private val settings: SettingsRepository,
    private val dao: SettingDao,
) {
    /** The cached tip for [facts] if it still fits the day, else a fresh one (null when off, unset or failed). */
    suspend fun tip(facts: TipFacts): String? {
        if (!settings.dailyTip.first()) return null
        val cached = dao.get(KEY)?.split('\n', limit = 2)
        if (cached != null && cached.size == 2 && cached[0] == facts.key) return cached[1]
        val config = settings.aiConfig.first()
        if (!config.isComplete) return null
        val text = try {
            val reply = client.complete(config, settings.apiKey(), DailyTipPrompt.request(config.model, facts))
            if (!reply.ok) return cachedForToday(cached, facts)
            DailyTipPrompt.clean(reply.text())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return cachedForToday(cached, facts)
        } ?: return cachedForToday(cached, facts)
        dao.put(SettingEntity(KEY, facts.key + "\n" + text))
        return text
    }

    /** A failed refresh keeps showing today's last tip rather than nothing. */
    private fun cachedForToday(cached: List<String>?, facts: TipFacts): String? =
        cached?.takeIf { it.size == 2 && it[0].substringBefore('|') == facts.epochDay.toString() }?.get(1)

    private companion object {
        const val KEY = "tip.cache"
    }
}
