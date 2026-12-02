package app.kilo.data

import app.kilo.i18n.Lang
import app.kilo.i18n.Language
import app.kilo.data.db.DiaryDao
import app.kilo.data.db.FoodDao
import app.kilo.data.db.FoodEntity
import app.kilo.data.db.FoodImageRow
import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import app.kilo.ui.food.portionChoices
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import java.io.File
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The bundled library file and the repository code that loads and matches it. */
class FoodLibraryTest {
    private val bundled = File("src/commonMain/composeResources/files/foods.json").readText()
    private val images = File("src/commonMain/composeResources/files/food_images")

    // ----- the bundled file -----

    @Test fun bundledFileParsesAndKeepsTheOldKeys() {
        val file = LibraryFile.parse(bundled)
        assertTrue(file.foods.size in 900..1200, "${file.foods.size} foods")
        val stamp = LibraryFile.stampOf(bundled)
        assertTrue(stamp.startsWith("${file.version}:${file.generated}:"), stamp)
        // A one-character change to the data gives a different stamp, so installs re-sync.
        assertTrue(stamp != LibraryFile.stampOf(bundled.replaceFirst("米饭", "米飯")))
        val keys = file.foods.map { it.key }.toSet()
        val old = "rice brown_rice congee mantou noodles wholewheat_bread white_bread oats corn sweet_potato potato youtiao baozi_pork jiaozi_pork guotie egg milk milk_skim soy_milk yogurt greek_yogurt tofu whey chicken_breast chicken_leg beef_lean pork_tenderloin salmon shrimp fish_white broccoli spinach tomato cucumber lettuce stir_fry_greens salad apple banana orange grape watermelon strawberry blueberry kiwi avocado almond walnut peanut dark_chocolate americano latte cola cola_zero orange_juice beer kungpao_chicken tomato_egg pepper_pork mapo_tofu braised_pork yuxiang_pork egg_fried_rice beef_noodle"
            .split(' ')
        assertTrue(keys.containsAll(old), "missing ${old - keys}")
    }

    @Test fun bundledFileIsConsistent() {
        val foods = LibraryFile.parse(bundled).foods
        val names = foods.map { it.name }
        assertEquals(names.size, names.toSet().size, "duplicate names")
        val aliases = foods.flatMap { it.aliases }
        assertEquals(aliases.size, aliases.toSet().size, "an alias belongs to two foods")
        assertTrue(aliases.none { it in names }, "an alias is also a name")
        // Aliases are stored between pipes, so a pipe inside one would break matching.
        assertTrue((names + aliases).none { '|' in it })
        assertTrue(names.none { '（' in it || '）' in it }, "full-width brackets in a name")
        val categories = FoodCategory.entries.map { it.key }.toSet()
        assertTrue(foods.all { it.category in categories })
        assertTrue(foods.all { it.units.isNotEmpty() && it.units.all { u -> u.grams > 0 } })
        assertTrue(foods.all { it.image != null && File(images, it.image!!).isFile }, "a picture is missing")
    }

    @Test fun bundledEnglishIsComplete() {
        val foods = LibraryFile.parse(bundled).foods
        assertTrue(foods.all { it.en != null && it.en!!.name.isNotBlank() }, "a food has no English name")
        assertTrue(foods.all { it.en!!.units.size == it.units.size }, "English servings don't line up")
        val names = foods.map { it.en!!.name.lowercase() }
        assertEquals(names.size, names.toSet().size, "duplicate English names")
        val aliases = foods.flatMap { it.en!!.aliases.map(String::lowercase) }
        assertTrue(aliases.none { it in names }, "an English alias is another food's name")
        // Both languages share one alias column, so an English word may only repeat a Chinese alias of the same food ("BCAA").
        val chineseOwner = foods.flatMap { f -> (f.aliases + f.name).map { it to f.key } }.toMap()
        val clashes = foods.flatMap { f -> (f.en!!.aliases + f.en!!.name).filter { '|' in it || chineseOwner[it].let { o -> o != null && o != f.key } } }
        assertEquals(emptyList(), clashes)
    }

    // ----- seeding -----

    @Test fun upgradeKeepsIdsAndAddsTheRest() = runBlocking {
        val dao = FakeFoodDao()
        // A v1 install: the old Kotlin list, rice at id 7 and a food of the user's own.
        dao.rows += FoodEntity(id = 7, name = "米饭", pinyin = "mf", kcalPer100 = 116.0, proteinPer100 = 2.6, carbsPer100 = 25.9, fatPer100 = 0.3, unitLabel = "1 碗", unitGrams = 150.0, liquid = false, source = "BUILTIN", builtinKey = "rice", createdAt = 1)
        dao.rows += FoodEntity(id = 8, name = "妈妈的红烧肉", pinyin = null, kcalPer100 = 300.0, proteinPer100 = 10.0, carbsPer100 = 5.0, fatPer100 = 25.0, unitLabel = null, unitGrams = null, liquid = false, source = "CUSTOM", builtinKey = null, createdAt = 2)
        val settings = MapSettingDao().apply { put(SettingEntity("food.seedVersion", "1")) }
        val repo = repo(dao, settings)

        repo.ensureSeeded()

        val file = LibraryFile.parse(bundled)
        assertEquals(file.foods.size + 1, dao.rows.size)
        val rice = dao.rows.single { it.builtinKey == "rice" }
        assertEquals(7, rice.id)
        assertEquals(1, rice.createdAt)
        assertEquals("mifan", rice.pinyin)
        assertEquals("mf", rice.initials)
        assertTrue(rice.aliases.startsWith("|") && rice.aliases.endsWith("|") && "|白米饭|" in rice.aliases)
        assertEquals("妈妈的红烧肉", dao.rows.single { it.id == 8L }.name)
        assertEquals(LibraryFile.stampOf(bundled), settings.get("food.seedVersion"))
    }

    @Test fun upToDateInstallSkipsTheWrite() = runBlocking {
        val dao = FakeFoodDao()
        val settings = MapSettingDao()
        val repo = repo(dao, settings)
        repo.ensureSeeded()
        val writes = dao.upserts
        repo.ensureSeeded()
        assertEquals(writes, dao.upserts)
        // After a restore the table may hold an older library: forced, it is applied again.
        repo.ensureSeeded(force = true)
        assertTrue(dao.upserts > writes)
    }

    @Test fun libraryFoodsCarryServingsPictureAndNote() = runBlocking {
        val dao = FakeFoodDao()
        val repo = repo(dao, MapSettingDao())
        repo.ensureSeeded()
        val rice = repo.byId(dao.rows.single { it.builtinKey == "rice" }.id)!!
        assertEquals(FoodUnit("1 碗", 150.0, en = "1 bowl"), rice.units.first())
        assertEquals("rice.webp", rice.image)
        assertEquals("staple", rice.category)
        assertEquals(rice.units.first().label, rice.unitLabel)
    }

    @Test fun recentFoodsGetPicturesByLinkOrExactName() = runBlocking {
        val dao = FakeFoodDao()
        val seeded = repo(dao, MapSettingDao())
        seeded.ensureSeeded()
        val eggId = dao.rows.single { it.builtinKey == "egg" }.id
        fun entry(name: String, foodId: Long? = null) = app.kilo.data.db.FoodEntryEntity(
            epochDay = 1, meal = "LUNCH", name = name, grams = 100.0, amountLabel = null, kcal = 100.0,
            proteinG = 1.0, carbsG = 1.0, fatG = 1.0, source = "AI_CHAT", confidence = null, photoPath = null, createdAt = 1, foodId = foodId,
        )
        val rows = listOf(entry("鸡蛋(水煮)", eggId), entry("白米饭"), entry("番茄"), entry("鸡蛋"), entry("黄焖"), entry("妈妈做的菜"))
        val diary = Proxy.newProxyInstance(DiaryDao::class.java.classLoader, arrayOf(DiaryDao::class.java)) { _, method, _ ->
            if (Flow::class.java.isAssignableFrom(method.returnType)) flowOf(rows) else error("unexpected ${method.name}")
        } as DiaryDao
        val repo = FoodRepository(dao, diary, MapSettingDao(), FixedClock).apply { readLibrary = { bundled } }
        val images = repo.recent.first().map { it.image }
        // Linked; an alias; a name; the alias "鸡蛋"; part of a name is a guess, so no picture; not in the library.
        assertEquals(listOf("egg.webp", "rice.webp", "tomato.webp", "egg.webp", null, null), images)
    }

    @Test fun inEnglishLibraryFoodsShowTheirEnglishSide() = runBlocking {
        val dao = FakeFoodDao()
        val repo = repo(dao, MapSettingDao())
        repo.ensureSeeded()
        val riceId = dao.rows.single { it.builtinKey == "rice" }.id
        val eggId = dao.rows.single { it.builtinKey == "egg" }.id
        inLanguage(Language.EN) {
            val rice = repo.byId(riceId)!!
            assertEquals("Steamed rice", rice.name)
            assertEquals(listOf("1 bowl", "1 small bowl", "1 large bowl"), rice.units.map { it.label })
            assertEquals(listOf(150.0, 100.0, 220.0), rice.units.map { it.grams })
            assertEquals("1 bowl", rice.unitLabel)
            assertEquals("Shelled edible portion", repo.byId(eggId)!!.note)
            // Browsing a category: most eaten first, then alphabetical by the English name.
            val staples = repo.category("staple").first()
            val top = staples.takeWhile { s -> dao.rows.first { it.id == s.id }.popularity == 5 }.map { it.name }
            assertEquals(top.sortedBy { it.lowercase() }, top)
        }
        // Chinese is unchanged, and the stored servings keep both labels.
        assertEquals("米饭", repo.byId(riceId)!!.name)
        assertEquals(FoodUnit("1 碗", 150.0, en = "1 bowl"), repo.byId(riceId)!!.units.first())
        assertEquals("1 碗", repo.byId(riceId)!!.unitLabel)
        assertTrue("|Steamed rice|" in dao.rows.single { it.id == riceId }.aliases)
    }

    @Test fun englishNamesMatchInEitherLanguage() = runBlocking {
        val dao = FakeFoodDao()
        val repo = repo(dao, MapSettingDao())
        repo.ensureSeeded()
        inLanguage(Language.EN) {
            assertEquals("Stir-fried tomato and egg", repo.findForMatch("番茄炒蛋")?.name)
            assertEquals("Stir-fried tomato and egg", repo.findForMatch("scrambled egg with tomato")?.name)
        }
        assertEquals("番茄炒蛋", repo.findForMatch("Tomato and egg stir-fry")?.name)
    }

    // ----- AI matching -----

    @Test fun matchingGoesNameThenAliasThenBaseName() = runBlocking {
        val dao = FakeFoodDao()
        val repo = repo(dao, MapSettingDao())
        repo.ensureSeeded()
        assertEquals("番茄炒蛋", repo.findForMatch("番茄炒蛋")?.name)
        assertEquals("番茄炒蛋", repo.findForMatch("西红柿炒鸡蛋")?.name)
        assertEquals("鸡蛋(水煮)", repo.findForMatch("鸡蛋")?.name)
        // Full-width brackets from the model read as the library's half-width ones.
        assertEquals("鸡蛋(水煮)", repo.findForMatch("鸡蛋（水煮）")?.name)
        // No alias: the most eaten variant wins.
        assertEquals("麻辣烫(麻酱)", repo.findForMatch("麻辣烫")?.name)
        assertNull(repo.findForMatch("咖啡"))
        assertNull(repo.findForMatch("  "))
    }

    @Test fun theUsersOwnFoodWinsAnExactName() = runBlocking {
        val dao = FakeFoodDao()
        val repo = repo(dao, MapSettingDao())
        repo.ensureSeeded()
        repo.addCustom("米饭", app.kilo.domain.Nutrition(180.0, 3.0, 40.0, 0.5), "1 碗", 180.0, liquid = false)
        assertEquals(FoodSource.CUSTOM, repo.findForMatch("米饭")?.source)
    }

    @Test fun likeWildcardsAreEscaped() {
        assertEquals("黑巧克力(70\\%)", FoodRepository.escapeLike("黑巧克力(70%)"))
        assertEquals("a\\_b", FoodRepository.escapeLike("a_b"))
        assertEquals("c\\\\d", FoodRepository.escapeLike("c\\d"))
        assertEquals("鸡蛋(水煮)", FoodRepository.normalize(" 鸡蛋（水煮） "))
    }

    // ----- servings -----

    @Test fun portionChoicesAddHalfAndDoubleOfASimpleDefault() {
        val bowl = portionChoices(listOf(FoodUnit("1 碗", 150.0), FoodUnit("1 小碗", 100.0)))
        assertEquals(listOf("1 碗", "1 小碗", "半碗", "2 碗"), bowl.map { it.label })
        assertEquals(75.0, bowl.single { it.label == "半碗" }.grams)
        // A label with a note, or one that is already a half, gets no multiples.
        assertEquals(listOf("1 份(2 片)"), portionChoices(listOf(FoodUnit("1 份(2 片)", 130.0))).map { it.label })
        assertEquals(listOf("半个", "1 个"), portionChoices(listOf(FoodUnit("半个", 70.0), FoodUnit("1 个", 140.0))).map { it.label })
        // The food's own "半个" is not offered twice.
        assertEquals(listOf("1 个", "半个", "2 个"), portionChoices(listOf(FoodUnit("1 个", 140.0), FoodUnit("半个", 70.0))).map { it.label })
        assertEquals(emptyList(), portionChoices(emptyList()))
    }

    private suspend fun inLanguage(language: Language, block: suspend () -> Unit) {
        val before = Lang.current
        Lang.init(language)
        try {
            block()
        } finally {
            Lang.init(before)
        }
    }

    // ----- fakes -----

    private fun repo(dao: FakeFoodDao, settings: SettingDao) =
        FoodRepository(dao, emptyDiary(), settings, FixedClock).apply { readLibrary = { bundled } }

    private object FixedClock : AppClock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(1_000_000)
        override val zone: TimeZone = TimeZone.UTC
    }

    /** Only the suggestion flows are touched here; they stay empty. */
    private fun emptyDiary(): DiaryDao = Proxy.newProxyInstance(DiaryDao::class.java.classLoader, arrayOf(DiaryDao::class.java)) { _, method, _ ->
        if (Flow::class.java.isAssignableFrom(method.returnType)) emptyFlow<Any>() else error("unexpected ${method.name}")
    } as DiaryDao

    private class MapSettingDao : SettingDao {
        val values = MutableStateFlow<Map<String, String>>(emptyMap())
        override fun observe(key: String): Flow<String?> = values.map { it[key] }
        override suspend fun get(key: String): String? = values.value[key]
        override suspend fun put(setting: SettingEntity) { values.value = values.value + (setting.key to setting.value) }
        override suspend fun remove(key: String) { values.value = values.value - key }
    }

    /** The DAO's queries done in memory, following the same rules as the SQL. */
    private class FakeFoodDao : FoodDao {
        val rows = mutableListOf<FoodEntity>()
        var upserts = 0
        private var nextId = 1000L

        private fun unescape(like: String) = like.replace("\\%", "%").replace("\\_", "_").replace("\\\\", "\\")
        private val ownFirst = compareBy<FoodEntity> { if (it.source == "CUSTOM") 0 else 1 }

        override fun search(q: String, like: String): Flow<List<FoodEntity>> = flowOf(rows.filter { unescape(like) in it.name }.take(40))
        override fun searchEnglish(like: String): Flow<List<FoodEntity>> =
            flowOf(rows.filter { unescape(like) in it.nameEn.lowercase() || unescape(like) in it.aliases.lowercase() }.take(40))
        override suspend fun byName(name: String) = rows.filter { it.name == name }.sortedWith(ownFirst).firstOrNull()
        override suspend fun byId(id: Long) = rows.firstOrNull { it.id == id }
        override suspend fun byAlias(like: String) =
            // SQLite's LIKE ignores ASCII case.
            rows.filter { "|${unescape(like)}|".lowercase() in it.aliases.lowercase() }.sortedWith(ownFirst.thenByDescending { it.popularity }).firstOrNull()
        override suspend fun byBaseName(like: String) =
            rows.filter { it.name.startsWith(unescape(like) + "(") }.sortedWith(ownFirst.thenByDescending { it.popularity }.thenBy { it.name.length }).firstOrNull()
        override fun observeCategory(category: String) = flowOf(rows.filter { it.category == category })
        override suspend fun insert(food: FoodEntity): Long { val id = nextId++; rows += food.copy(id = id); return id }
        override suspend fun upsertAll(foods: List<FoodEntity>) {
            upserts++
            foods.forEach { f ->
                val i = rows.indexOfFirst { it.id == f.id && f.id != 0L }
                if (i >= 0) rows[i] = f else rows += f.copy(id = nextId++)
            }
        }
        override suspend fun builtins() = rows.filter { it.builtinKey != null }
        override suspend fun builtinCount() = builtins().size
        override suspend fun images(ids: List<Long>) = rows.filter { it.id in ids && it.image != null }.map { FoodImageRow(it.id, it.image) }
        override fun observeCustom() = flowOf(rows.filter { it.source == "CUSTOM" })
    }
}
