package app.kilo.data

import app.kilo.i18n.tr
import app.kilo.data.db.FoodEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The bundled food library, files/foods.json, built by food-lib/scripts/build.py (see
 * food-lib/README.md). Nutrition is per 100 g of the edible part, or per 100 ml for drinks.
 */
@Serializable
internal data class LibraryFile(val version: Int, val generated: String, val foods: List<LibraryFood>) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val unitsJson = Json { encodeDefaults = true }

        fun parse(text: String): LibraryFile = json.decodeFromString(serializer(), text)

        /**
         * Identifies this build of the library without parsing it: version, build date and a hash of
         * the content, so any change to the data makes installs re-sync even on the same day.
         */
        fun stampOf(text: String): String {
            val head = text.take(200)
            val version = Regex("\"version\"\\s*:\\s*(\\d+)").find(head)?.groupValues?.get(1) ?: "?"
            val generated = Regex("\"generated\"\\s*:\\s*\"([^\"]+)\"").find(head)?.groupValues?.get(1) ?: "?"
            return "$version:$generated:" + text.hashCode().toUInt().toString(16)
        }

        fun encodeUnits(units: List<FoodUnit>): String = unitsJson.encodeToString(ListSerializer(FoodUnit.serializer()), units)
    }
}

@Serializable
internal data class LibraryFood(
    val key: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val pinyin: String,
    val initials: String,
    val category: String,
    val liquid: Boolean = false,
    val per100: LibraryNutrition,
    val units: List<FoodUnit> = emptyList(),
    val popularity: Int = 3,
    val image: String? = null,
    val note: String? = null,
    val en: LibraryEnglish? = null,
) {
    /** The row for this food; [existing] is the installed row with the same key, whose id it keeps. */
    fun toEntity(existing: FoodEntity?, now: Long): FoodEntity = FoodEntity(
        id = existing?.id ?: 0,
        name = name,
        pinyin = pinyin,
        kcalPer100 = per100.kcal,
        proteinPer100 = per100.protein,
        carbsPer100 = per100.carbs,
        fatPer100 = per100.fat,
        unitLabel = units.firstOrNull()?.label,
        unitGrams = units.firstOrNull()?.grams,
        liquid = liquid,
        source = FoodSource.BUILTIN.name,
        builtinKey = key,
        createdAt = existing?.createdAt ?: now,
        initials = initials,
        // English names are aliases too, so search and AI matching find them in either language.
        aliases = (aliases + listOfNotNull(en?.name) + en?.aliases.orEmpty()).distinct()
            .let { all -> if (all.isEmpty()) "" else all.joinToString("|", prefix = "|", postfix = "|") },
        category = category,
        popularity = popularity,
        image = image,
        note = note,
        units = units.takeIf { it.isNotEmpty() }
            ?.mapIndexed { i, u -> u.copy(en = en?.units?.getOrNull(i)) }
            ?.let { LibraryFile.encodeUnits(it) },
        fiberPer100 = per100.fiber,
        sugarPer100 = per100.sugar,
        sodiumMgPer100 = per100.sodium,
        alcoholPer100 = per100.alcohol,
        nameEn = en?.name.orEmpty(),
        noteEn = en?.note,
    )
}

/** The English side of a library food: [units] are labels in the same order as the food's units. */
@Serializable
internal data class LibraryEnglish(
    val name: String,
    val aliases: List<String> = emptyList(),
    val units: List<String> = emptyList(),
    val note: String? = null,
)

@Serializable
internal data class LibraryNutrition(
    val kcal: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
    val fiber: Double? = null,
    val sugar: Double? = null,
    val sodium: Double? = null,
    val alcohol: Double? = null,
)

/** Category keys of the library in display order, with their names (food-lib handoff §3.6). */
enum class FoodCategory(val key: String, val label: String) {
    STAPLE("staple", tr("主食", "Staples")),
    PASTRY("pastry", tr("面点早点", "Breads & breakfast")),
    MEAT("meat", tr("畜禽肉", "Meat & poultry")),
    SEAFOOD("seafood", tr("水产", "Seafood")),
    EGG_DAIRY("egg_dairy", tr("蛋奶", "Eggs & dairy")),
    SOY("soy", tr("豆制品", "Soy")),
    VEGETABLE("vegetable", tr("蔬菜菌藻", "Vegetables & fungi")),
    FRUIT("fruit", tr("水果", "Fruit")),
    NUT("nut", tr("坚果种子", "Nuts & seeds")),
    DISH("dish", tr("家常菜", "Home dishes")),
    SOUP("soup", tr("汤羹", "Soups")),
    TAKEOUT("takeout", tr("快餐盖饭", "Takeout & rice bowls")),
    SNACK("snack", tr("零食甜点", "Snacks & desserts")),
    DRINK("drink", tr("饮品", "Drinks")),
    CONDIMENT("condiment", tr("油脂调味", "Oils & condiments")),
    SUPPLEMENT("supplement", tr("健身补剂", "Supplements")),
}
