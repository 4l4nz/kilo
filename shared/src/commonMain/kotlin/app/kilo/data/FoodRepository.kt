package app.kilo.data

import app.kilo.data.db.FoodDao
import app.kilo.data.db.FoodEntity
import app.kilo.data.db.FoodEntryEntity
import app.kilo.data.db.DiaryDao
import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import app.kilo.domain.Nutrition
import app.kilo.i18n.Lang
import app.kilo.resources.Res
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.ExperimentalResourceApi

enum class FoodSource { BUILTIN, CUSTOM }

/** One serving: "1 碗" = 150 g (ml for drinks); [en] is the library's English label ("1 bowl"). */
@Serializable
data class FoodUnit(val label: String, val grams: Double, val en: String? = null)

data class Food(
    val id: Long,
    val name: String,
    val per100: Nutrition,
    val unitLabel: String?,
    val unitGrams: Double?,
    val liquid: Boolean,
    val source: FoodSource,
    /** Servings to pick from, the default first; empty when the food has none. */
    val units: List<FoodUnit> = listOfNotNull(unitLabel?.let { l -> unitGrams?.let { FoodUnit(l, it) } }),
    /** File under files/food_images/, for library foods. */
    val image: String? = null,
    val category: String? = null,
    val note: String? = null,
) {
    val unitSuffix: String get() = if (liquid) "ml" else "g"
}

/** A food the user logged before, offered again with the same amount. */
data class FoodSuggestion(
    val name: String,
    val grams: Double?,
    val amountLabel: String?,
    val nutrition: Nutrition,
    val foodId: Long?,
    /** The library picture of [foodId], if it has one. */
    val image: String? = null,
)

class FoodRepository(
    private val foods: FoodDao,
    private val diary: DiaryDao,
    private val settings: SettingDao,
    private val clock: AppClock,
) {
    private val seedLock = Mutex()

    /** Reads the bundled library file; tests swap in their own. */
    internal var readLibrary: suspend () -> String = { readBundledLibrary() }

    fun search(query: String): Flow<List<Food>> {
        val q = normalize(query)
        if (q.isEmpty()) return flowOf(emptyList())
        val like = escapeLike(q.lowercase())
        // English words rank by whole words and head nouns; Chinese (and Chinese queries in English) by name and pinyin.
        val rows = if (Lang.isEnglish && q.all { it.code < 128 }) foods.searchEnglish(like) else foods.search(q, like)
        return rows.map { list -> list.map { it.toModel() } }
    }

    /** Library foods of one category (food-lib's category keys), most eaten first, then by name. */
    fun category(key: String): Flow<List<Food>> = foods.observeCategory(key).map { rows ->
        // The query breaks ties by pinyin; in English, alphabetical by the English name reads better.
        val ordered = if (Lang.isEnglish) rows.sortedWith(compareByDescending<FoodEntity> { it.popularity }.thenBy { it.nameEn.ifBlank { it.name }.lowercase() }) else rows
        ordered.map { it.toModel() }
    }

    val recent: Flow<List<FoodSuggestion>> = diary.observeRecentDistinct(20).map { rows -> suggestions(rows) }
    val frequent: Flow<List<FoodSuggestion>> = diary.observeFrequent(20).map { rows -> suggestions(rows) }

    private suspend fun suggestions(rows: List<FoodEntryEntity>): List<FoodSuggestion> {
        val ids = rows.mapNotNull { it.foodId }.distinct()
        val images = if (ids.isEmpty()) emptyMap() else foods.images(ids).associate { it.id to it.image }
        return rows.map { row -> row.toSuggestion(row.foodId?.let(images::get) ?: pictureByName(row.name)) }
    }

    /**
     * A picture for an entry that is not linked to a library food (an AI estimate, or logged before
     * the library existed): only a library food of exactly that name or alias, never a guess.
     */
    private suspend fun pictureByName(name: String): String? {
        val normalized = normalize(name)
        if (normalized.isEmpty()) return null
        val food = foods.byName(normalized) ?: foods.byAlias(escapeLike(normalized))
        return food?.image
    }
    val custom: Flow<List<Food>> = foods.observeCustom().map { rows -> rows.map { it.toModel() } }

    suspend fun findExact(name: String): Food? = foods.byName(name.trim())?.toModel()

    /**
     * Lookup used for AI results (docs/ai-pipeline.md §3.6): the exact name, then an alias, then a
     * library name with a preparation suffix ("鸡蛋" → "鸡蛋(水煮)"). The user's own foods win each step.
     */
    suspend fun findForMatch(name: String): Food? {
        val normalized = normalize(name)
        if (normalized.isEmpty()) return null
        val like = escapeLike(normalized)
        return (foods.byName(normalized) ?: foods.byAlias(like) ?: foods.byBaseName(like))?.toModel()
    }

    suspend fun byId(id: Long): Food? = foods.byId(id)?.toModel()

    suspend fun addCustom(name: String, per100: Nutrition, unitLabel: String?, unitGrams: Double?, liquid: Boolean): Food {
        val entity = FoodEntity(
            name = name.trim(),
            pinyin = null,
            kcalPer100 = per100.kcal,
            proteinPer100 = per100.proteinG,
            carbsPer100 = per100.carbsG,
            fatPer100 = per100.fatG,
            unitLabel = unitLabel?.trim()?.takeIf { it.isNotEmpty() },
            unitGrams = unitGrams,
            liquid = liquid,
            source = FoodSource.CUSTOM.name,
            builtinKey = null,
            createdAt = clock.now().toEpochMilliseconds(),
        )
        val id = foods.insert(entity)
        return entity.copy(id = id).toModel()
    }

    /**
     * Inserts or refreshes the bundled library when its version or build date changes. Rows keep
     * their ids by key, so diary entries stay linked; the user's own foods are never touched.
     * [force] re-applies it anyway, e.g. after a backup from an older version replaced the table.
     */
    suspend fun ensureSeeded(force: Boolean = false) = seedLock.withLock {
        val text = readLibrary()
        // Comparing stamps first lets an up-to-date install skip the full parse.
        val stamp = LibraryFile.stampOf(text)
        if (!force && settings.get(KEY_SEED_VERSION) == stamp && foods.builtinCount() > 0) return@withLock
        apply(LibraryFile.parse(text), stamp)
    }

    private suspend fun apply(file: LibraryFile, stamp: String) {
        val existing = foods.builtins().associateBy { it.builtinKey }
        val now = clock.now().toEpochMilliseconds()
        file.foods.chunked(300).forEach { chunk ->
            foods.upsertAll(chunk.map { it.toEntity(existing[it.key], now) })
        }
        settings.put(SettingEntity(KEY_SEED_VERSION, stamp))
    }

    /**
     * The food as the user sees it: in English, library foods show their English name, servings and
     * note (custom foods only have what the user typed). Logged entries keep the name they were logged with.
     */
    private fun FoodEntity.toModel(): Food {
        val english = Lang.isEnglish
        val servings = (
            units?.let { runCatching { unitsJson.decodeFromString(ListSerializer(FoodUnit.serializer()), it) }.getOrNull() }
                ?: listOfNotNull(unitLabel?.let { l -> unitGrams?.let { FoodUnit(l, it) } })
            ).map { u -> if (english && !u.en.isNullOrBlank()) FoodUnit(u.en, u.grams) else u }
        return Food(
            id = id,
            name = if (english && nameEn.isNotBlank()) nameEn else name,
            per100 = Nutrition(kcalPer100, proteinPer100, carbsPer100, fatPer100),
            // The default serving in the current language (the library rows show it).
            unitLabel = servings.firstOrNull()?.label ?: unitLabel,
            unitGrams = unitGrams,
            liquid = liquid,
            source = if (source == FoodSource.CUSTOM.name) FoodSource.CUSTOM else FoodSource.BUILTIN,
            units = servings,
            image = image,
            category = category,
            note = if (english && nameEn.isNotBlank()) noteEn else note,
        )
    }

    private fun FoodEntryEntity.toSuggestion(image: String?) = FoodSuggestion(
        name = name,
        grams = grams,
        amountLabel = amountLabel,
        nutrition = Nutrition(kcal, proteinG, carbsG, fatG),
        foodId = foodId,
        image = image,
    )

    companion object {
        private const val KEY_SEED_VERSION = "food.seedVersion"
        private const val ASSET = "files/foods.json"
        private val unitsJson = Json { ignoreUnknownKeys = true }

        /** Full-width brackets from the model or the keyboard read the same as the library's. */
        fun normalize(text: String): String = text.trim().replace('（', '(').replace('）', ')')

        /** Escapes LIKE wildcards; the queries use ESCAPE '\\'. */
        fun escapeLike(text: String): String = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

        @OptIn(ExperimentalResourceApi::class)
        private suspend fun readBundledLibrary(): String = Res.readBytes(ASSET).decodeToString()
    }
}
