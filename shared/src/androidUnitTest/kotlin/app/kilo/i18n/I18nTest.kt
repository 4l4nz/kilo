package app.kilo.i18n

import app.kilo.domain.DateText
import kotlinx.datetime.LocalDate
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

class I18nTest {
    @Test
    fun followSystemPicksChineseOnlyForChinesePhones() {
        assertEquals(Language.ZH, Lang.resolve(LanguageChoice.SYSTEM, "zh"))
        assertEquals(Language.EN, Lang.resolve(LanguageChoice.SYSTEM, "en"))
        assertEquals(Language.EN, Lang.resolve(LanguageChoice.SYSTEM, "ja"))
        assertEquals(Language.ZH, Lang.resolve(LanguageChoice.ZH, "en"))
        assertEquals(Language.EN, Lang.resolve(LanguageChoice.EN, "zh"))
        assertEquals(LanguageChoice.SYSTEM, LanguageChoice.of(null))
        assertEquals(LanguageChoice.EN, LanguageChoice.of("en"))
    }

    @Test
    fun datesReadNaturallyInBothLanguages() {
        val day = LocalDate(2026, 11, 21)
        inLanguage(Language.ZH) {
            assertEquals("11月21日 周六", DateText.monthDayWeekday(day))
            assertEquals("2026 年 11 月", DateText.yearMonth(day))
            assertEquals("六", DateText.weekdayInitial(day.dayOfWeek))
        }
        inLanguage(Language.EN) {
            assertEquals("Sat, Nov 21", DateText.monthDayWeekday(day))
            assertEquals("Nov 2026", DateText.yearMonth(day))
            assertEquals("S", DateText.weekdayInitial(day.dayOfWeek))
            assertEquals("Nov 21, 2026", DateText.fullDate(day))
        }
    }

    @Test
    fun servingChoicesFollowTheLabelsLanguage() {
        val zh = app.kilo.ui.food.portionChoices(listOf(app.kilo.data.FoodUnit("1 碗", 200.0)))
        assertEquals(listOf("1 碗", "半碗", "2 碗"), zh.map { it.label })
        val en = app.kilo.ui.food.portionChoices(listOf(app.kilo.data.FoodUnit("1 slice", 30.0)))
        assertEquals(listOf("1 slice", "½ slice", "2 slices"), en.map { it.label })
        assertEquals(listOf("glasses", "patties", "cups", "trays"), listOf("glass", "patty", "cup", "tray").map { app.kilo.ui.food.englishPlural(it) })
    }

    @Test
    fun englishFoodRecognitionMatchesTheLibraryByItsChineseName() {
        inLanguage(Language.EN) {
            val parsed = app.kilo.ai.FoodPrompt.parse(
                """{"items":[{"name":"White rice","name_zh":"米饭","grams":150,"kcal":174,"protein_g":3,"carbs_g":38,"fat_g":0.4}]}""",
            )!!
            // What the repository hands back in English: the library's English name.
            val rice = app.kilo.data.Food(
                id = 7, name = "Steamed rice", per100 = app.kilo.domain.Nutrition(116.0, 2.6, 25.9, 0.3),
                unitLabel = null, unitGrams = null, liquid = false, source = app.kilo.data.FoodSource.BUILTIN,
            )
            val drafts = kotlinx.coroutines.runBlocking {
                app.kilo.ai.FoodAi.toDrafts(parsed.items) { name -> rice.takeIf { name == "米饭" } }
            }
            assertEquals("Steamed rice", drafts.single().name)
            assertEquals(7L, drafts.single().foodId)
        }
    }

    /**
     * Every Chinese string in the app's code is either wrapped as tr("中文", "English") or marked
     * `// i18n: zh only` (data the code parses, prompts for the connection test, the feedback export).
     */
    @Test
    fun noChineseTextWithoutEnglish() {
        val roots = listOf("src/commonMain/kotlin", "src/androidMain/kotlin", "../androidApp/src/main/kotlin").map(::File)
        val files = roots.filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name !in SKIP }.toList() }
        check(files.size > 100) { "only ${files.size} source files found from ${File(".").absolutePath}" }
        // The scanner itself: a bare literal is caught, wrapped and marked ones are not.
        check(KotlinStrings.chineseOutsideTr("val a = \"早餐\"\nval b = tr(\"午餐\", \"Lunch\")\nval c = \"晚餐\" // i18n: zh only") == listOf(1))
        val misses = files.flatMap { file -> KotlinStrings.chineseOutsideTr(file.readText()).map { line -> "${file.path}:$line" } }
        if (misses.isNotEmpty()) fail("Chinese text without an English version (wrap it in tr(\"中文\", \"English\")):\n" + misses.joinToString("\n"))
    }

    private fun inLanguage(language: Language, block: () -> Unit) {
        val before = Lang.current
        Lang.init(language)
        try {
            block()
        } finally {
            Lang.init(before)
        }
    }

    private companion object {
        val SKIP = setOf("Lang.kt", "AndroidLanguage.kt")
    }
}

/** Just enough of a Kotlin lexer to find string literals: comments, chars, templates and raw strings. */
internal object KotlinStrings {
    private const val KEEP = "i18n: zh only"

    /** Line numbers of string literals containing Chinese that are not inside tr()/trCount() and not marked to keep. */
    fun chineseOutsideTr(s: String): List<Int> {
        val out = mutableListOf<Int>()
        var i = 0
        while (i < s.length) {
            when {
                s.startsWith("//", i) -> i = s.indexOf('\n', i).let { if (it < 0) s.length else it }
                s.startsWith("/*", i) -> i = s.indexOf("*/", i + 2).let { if (it < 0) s.length else it + 2 }
                s[i] == '\'' -> i = endChar(s, i)
                callAt(s, i, "tr(") -> i = skipCall(s, i + 3)
                callAt(s, i, "trCount(") -> i = skipCall(s, i + 8)
                s.startsWith("\"\"\"", i) -> i = endRaw(s, i).also { if (chinese(s, i, it) && !kept(s, i)) out += lineOf(s, i) }
                s[i] == '"' -> i = endStr(s, i).also { if (chinese(s, i, it) && !kept(s, i)) out += lineOf(s, i) }
                else -> i++
            }
        }
        return out
    }

    private fun callAt(s: String, i: Int, name: String) =
        s.startsWith(name, i) && (i == 0 || !(s[i - 1].isLetterOrDigit() || s[i - 1] == '_' || s[i - 1] == '.'))

    private fun chinese(s: String, from: Int, to: Int) = (from until to).any { s[it].code in 0x4E00..0x9FFF || s[it].code in 0x3000..0x303F || s[it].code in 0xFF00..0xFFEF }

    private fun kept(s: String, at: Int): Boolean {
        val start = s.lastIndexOf('\n', at) + 1
        val end = s.indexOf('\n', at).let { if (it < 0) s.length else it }
        return s.substring(start, end).contains(KEEP)
    }

    private fun lineOf(s: String, at: Int) = s.substring(0, at).count { it == '\n' } + 1

    private fun endStr(s: String, i: Int): Int {
        var k = i + 1
        while (k < s.length) {
            when {
                s[k] == '\\' -> k += 2
                s[k] == '"' -> return k + 1
                s.startsWith("\${", k) -> k = skipExpr(s, k + 2)
                else -> k++
            }
        }
        return s.length
    }

    private fun endRaw(s: String, i: Int): Int {
        var k = i + 3
        while (k < s.length) {
            if (s.startsWith("\"\"\"", k)) {
                k += 3
                while (k < s.length && s[k] == '"') k++
                return k
            }
            k = if (s.startsWith("\${", k)) skipExpr(s, k + 2) else k + 1
        }
        return s.length
    }

    private fun endChar(s: String, i: Int): Int {
        var k = i + 1
        if (k < s.length && s[k] == '\\') {
            k += 2
            while (k < s.length && s[k] != '\'') k++
        } else {
            k++
        }
        return k + 1
    }

    /** From inside `${`, to just after its closing brace. */
    private fun skipExpr(s: String, from: Int): Int = skipBalanced(s, from, '{', '}')

    /** From just after `tr(`, to just after its closing parenthesis. */
    private fun skipCall(s: String, from: Int): Int = skipBalanced(s, from, '(', ')')

    private fun skipBalanced(s: String, from: Int, open: Char, close: Char): Int {
        var depth = 1
        var k = from
        while (k < s.length) {
            when {
                s.startsWith("\"\"\"", k) -> k = endRaw(s, k)
                s[k] == '"' -> k = endStr(s, k)
                s[k] == '\'' -> k = endChar(s, k)
                s.startsWith("//", k) -> k = s.indexOf('\n', k).let { if (it < 0) s.length else it }
                else -> {
                    if (s[k] == open) depth++
                    if (s[k] == close && --depth == 0) return k + 1
                    k++
                }
            }
        }
        return s.length
    }
}
