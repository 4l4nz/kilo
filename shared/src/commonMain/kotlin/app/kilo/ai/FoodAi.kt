package app.kilo.ai

import app.kilo.i18n.tr
import kotlin.math.roundToInt
import app.kilo.data.Food
import app.kilo.data.FoodRepository
import app.kilo.data.SettingsRepository
import app.kilo.domain.DraftItem
import app.kilo.domain.DraftOrigin
import app.kilo.domain.MealSlot
import app.kilo.domain.Nutrition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** What the model reported for one food, nutrition for the stated amount. */
data class FoodGuess(
    val name: String,
    val amountLabel: String?,
    val grams: Double,
    val nutrition: Nutrition,
    val confidence: Double?,
    /** In English the model also gives the Chinese name, which is what the food library is matched on. */
    val nameZh: String? = null,
)

data class ParsedFoods(val items: List<FoodGuess>, val meal: MealSlot?)

sealed interface FoodAiResult {
    data class Success(val items: List<DraftItem>, val meal: MealSlot?) : FoodAiResult
    data class Failure(val message: String, val needsSetup: Boolean = false) : FoodAiResult
}

class FoodAi(
    private val client: OpenAiCompatibleClient,
    private val settings: SettingsRepository,
    private val foods: FoodRepository,
) {
    suspend fun fromText(description: String): FoodAiResult = run(JsonPrimitive(description.trim()))

    @OptIn(ExperimentalEncodingApi::class)
    suspend fun fromPhoto(jpeg: ByteArray, note: String?): FoodAiResult {
        val content = buildJsonArrayOf(
            buildJsonObject {
                put("type", "text")
                put("text", tr("这是我这一餐的照片。", "Here's a photo of my meal.") + (note?.trim()?.takeIf { it.isNotEmpty() }?.let { tr("补充:$it", " Note: $it") } ?: ""))
            },
            buildJsonObject {
                put("type", "image_url")
                putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + Base64.Default.encode(jpeg)) }
            },
        )
        return run(content)
    }

    /**
     * Re-recognizes a meal after the user says what was wrong: the photo (or the original
     * description), the current list and the correction go back together, and the answer replaces
     * the whole list.
     */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun revise(jpeg: ByteArray?, description: String?, current: List<DraftItem>, correction: String): FoodAiResult {
        val text = FoodPrompt.revision(if (jpeg != null) null else description, current, correction)
        val content = if (jpeg != null) {
            buildJsonArrayOf(
                buildJsonObject {
                    put("type", "text")
                    put("text", tr("这是我这一餐的照片。\n\n$text", "Here's a photo of my meal.\n\n$text"))
                },
                buildJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + Base64.Default.encode(jpeg)) }
                },
            )
        } else {
            JsonPrimitive(text)
        }
        return run(content)
    }

    private suspend fun run(userContent: JsonElement): FoodAiResult {
        val config = settings.aiConfig.first()
        if (!config.isComplete) return FoodAiResult.Failure(tr("还没有设置模型", "No model is set up yet"), needsSetup = true)
        val reply = try {
            client.complete(config, settings.apiKey(), FoodPrompt.request(config.model, userContent))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return FoodAiResult.Failure(e.message ?: tr("网络错误", "Network error"))
        }
        if (!reply.ok) return FoodAiResult.Failure(reply.describe(), needsSetup = reply.status == 401 || reply.status == 403 || reply.status == 404)
        val parsed = FoodPrompt.parse(reply.toolArguments(FoodPrompt.TOOL) ?: reply.text().orEmpty())
            ?: return FoodAiResult.Failure(tr("没能读懂模型的回复", "Couldn't read the model's reply"))
        if (parsed.items.isEmpty()) return FoodAiResult.Failure(tr("没有识别到食物", "No food recognized"))
        return FoodAiResult.Success(toDrafts(parsed.items) { foods.findForMatch(it) }, parsed.meal)
    }

    companion object {
        /** Library foods win when the name matches, so the same food always gets the same numbers. */
        suspend fun toDrafts(guesses: List<FoodGuess>, lookup: suspend (String) -> Food?): List<DraftItem> =
            guesses.mapIndexed { index, guess ->
                val grams = guess.grams.takeIf { it > 0 } ?: 100.0
                val food = guess.nameZh?.let { lookup(it) } ?: lookup(guess.name)
                if (food != null) {
                    DraftItem(
                        key = index,
                        // The library's name in the app's language, so the same food always reads the same.
                        name = food.name,
                        amountLabel = guess.amountLabel,
                        grams = grams,
                        baseGrams = 100.0,
                        base = food.per100,
                        confidence = guess.confidence,
                        origin = DraftOrigin.LIBRARY,
                        foodId = food.id,
                        liquid = food.liquid,
                        image = food.image,
                    )
                } else {
                    DraftItem(
                        key = index,
                        name = guess.name,
                        amountLabel = guess.amountLabel,
                        grams = grams,
                        baseGrams = if (guess.grams > 0) guess.grams else 100.0,
                        base = guess.nutrition,
                        confidence = guess.confidence,
                        origin = DraftOrigin.ESTIMATE,
                    )
                }
            }

        private fun buildJsonArrayOf(vararg items: JsonElement) = JsonArray(items.toList())
    }
}

object FoodPrompt {
    const val TOOL = "record_foods"

    private val SYSTEM = tr(
        """
            你是饮食记录助手。识别用户文字或照片里吃了、喝了的每一种食物,估算份量和营养,然后调用 record_foods 工具返回。
            规则:
            1. 每种食物单独一项;成品菜作为一项(如"宫保鸡丁"),不要拆成原料。名称用简体中文常用叫法。
            2. grams 是可食部分的重量,饮品填毫升数。按中国家庭常见份量估算,例如一碗米饭约 150–200 g,一个鸡蛋约 50 g。
            3. kcal、protein_g、carbs_g、fat_g 是这一份的总量,不是每 100 g。
            4. amount 用自然说法描述份量,如"1 碗""2 个""中杯"。
            5. 看不清、份量拿不准或油量难判断时,把 confidence 调低(0–1)。
            6. 用户提到早餐、午餐、晚餐或加餐时填写 meal。
            只调用工具,不要输出其他文字。
        """.trimIndent(),
        """
            You are a food logging assistant. Identify every food and drink the user ate or drank in their text or photo, estimate the amount and nutrition, then return them by calling the record_foods tool.
            Rules:
            1. One item per food; a prepared dish is one item (e.g. "kung pao chicken"), not split into ingredients. Give name in plain English, and name_zh as the common Simplified Chinese name of the same food.
            2. grams is the weight of the edible part; for drinks give millilitres. Estimate from typical home portions, e.g. a bowl of rice is about 150–200 g and an egg about 50 g.
            3. kcal, protein_g, carbs_g and fat_g are totals for this amount, not per 100 g.
            4. amount describes the portion in natural words, like "1 bowl", "2 pieces" or "medium cup".
            5. Lower confidence (0–1) when the photo is unclear, the amount is uncertain or the oil is hard to judge.
            6. Fill in meal when the user mentions breakfast, lunch, dinner or a snack.
            Only call the tool; don't write any other text.
        """.trimIndent(),
    )

    /** The user message for a correction: what was recognized, then what the user says is wrong. */
    fun revision(description: String?, current: List<DraftItem>, correction: String): String = buildString {
        description?.takeIf { it.isNotBlank() }?.let { append(tr("我吃了:", "I ate: ")).append(it.trim()).append("\n\n") }
        append(tr("之前识别出的结果:\n", "What was recognized before:\n"))
        if (current.isEmpty()) append(tr("(没有)\n", "(nothing)\n"))
        current.forEach { d ->
            append("- ").append(d.name)
            d.amountLabel?.let { append("(").append(it).append(")") }
            if (d.grams > 0) append(" ").append(d.grams.roundToInt()).append(" g")
            append(",").append(d.nutrition.kcal.roundToInt()).append(tr(" 千卡\n", " kcal\n"))
        }
        append(tr("\n我的更正:", "\nMy correction: ")).append(correction.trim())
        append(tr("\n\n请按更正重新给出这一餐完整的食物列表;更正没提到的食物保持原样。", "\n\nGive the full list of foods for this meal again with the correction applied; keep any food the correction doesn't mention as it was."))
    }

    fun request(model: String, userContent: JsonElement): JsonObject = buildJsonObject {
        put("model", model)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "system")
                put("content", SYSTEM)
            }
            addJsonObject {
                put("role", "user")
                put("content", userContent)
            }
        }
        putJsonArray("tools") {
            addJsonObject {
                put("type", "function")
                putJsonObject("function") {
                    put("name", TOOL)
                    put("description", tr("记录识别出的食物及其份量和营养", "Record the recognized foods with their amounts and nutrition"))
                    put("parameters", foodParameters(extra = {}))
                }
            }
        }
    }

    /** JSON schema of a food list plus meal; [extra] adds more properties (the chat tool adds a date). */
    fun foodParameters(extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("items") {
                put("type", "array")
                putJsonObject("items") {
                    put("type", "object")
                    putJsonObject("properties") {
                        prop("name", "string", tr("食物名称", "Food name in plain English"))
                        if (app.kilo.i18n.Lang.isEnglish) prop("name_zh", "string", "Common Simplified Chinese name of the same food")
                        prop("amount", "string", tr("自然份量描述", "Portion in natural words"))
                        prop("grams", "number", tr("可食部分克数,饮品为毫升", "Edible grams; millilitres for drinks"))
                        prop("kcal", "number", tr("这一份的千卡", "kcal for this amount"))
                        prop("protein_g", "number", tr("这一份的蛋白质克数", "Protein grams for this amount"))
                        prop("carbs_g", "number", tr("这一份的碳水克数", "Carb grams for this amount"))
                        prop("fat_g", "number", tr("这一份的脂肪克数", "Fat grams for this amount"))
                        prop("confidence", "number", tr("0 到 1", "0 to 1"))
                    }
                    putJsonArray("required") {
                        listOf("name", "grams", "kcal", "protein_g", "carbs_g", "fat_g").forEach { add(it) }
                    }
                }
            }
            putJsonObject("meal") {
                put("type", "string")
                putJsonArray("enum") { MealSlot.entries.forEach { add(it.name) } }
            }
            extra()
        }
        putJsonArray("required") { add("items") }
    }

    fun kotlinx.serialization.json.JsonObjectBuilder.prop(name: String, type: String, description: String) {
        putJsonObject(name) {
            put("type", type)
            put("description", description)
        }
    }

    /** Accepts tool arguments or a JSON reply in the message text (some models ignore tools). */
    fun parse(raw: String): ParsedFoods? {
        val text = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = text.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val element = runCatching { Json.parseToJsonElement(text.substring(start)) }.getOrNull() ?: return null
        val (itemsElement, meal) = when (element) {
            is JsonArray -> element to null
            is JsonObject -> (element["items"] as? JsonArray ?: return null) to element.string("meal")
            else -> return null
        }
        val items = itemsElement.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val name = o.string("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            FoodGuess(
                name = name,
                amountLabel = o.string("amount")?.trim()?.takeIf { it.isNotEmpty() },
                grams = o.number("grams") ?: 0.0,
                nutrition = Nutrition(
                    kcal = o.number("kcal") ?: 0.0,
                    proteinG = o.number("protein_g") ?: 0.0,
                    carbsG = o.number("carbs_g") ?: 0.0,
                    fatG = o.number("fat_g") ?: 0.0,
                ),
                confidence = o.number("confidence")?.coerceIn(0.0, 1.0),
                nameZh = o.string("name_zh")?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
        return ParsedFoods(items, MealSlot.entries.firstOrNull { it.name == meal?.uppercase() })
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    /** Numbers sometimes arrive as strings like "180" or "180g". */
    private fun JsonObject.number(key: String): Double? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.content.takeWhile { it.isDigit() || it == '.' }.toDoubleOrNull()
    }
}
