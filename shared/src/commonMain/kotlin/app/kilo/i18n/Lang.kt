package app.kilo.i18n

/** The languages Kilo's text is written in. Chinese is the original; English is the translation. */
enum class Language { ZH, EN }

/** What the user picked under 我的 → 语言. [SYSTEM] follows the phone: Chinese for any zh locale, English otherwise. */
enum class LanguageChoice(val key: String) {
    SYSTEM("system"),
    ZH("zh"),
    EN("en");

    companion object {
        fun of(key: String?): LanguageChoice = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/**
 * The language the whole process runs in. It is fixed at start-up (before any screen, widget or
 * notification text is built) and only changes by restarting the app, so text cached in view
 * models, repositories or the widget never mixes two languages.
 */
object Lang {
    var current: Language = Language.ZH
        private set

    val isEnglish: Boolean get() = current == Language.EN

    fun resolve(choice: LanguageChoice, systemLanguageTag: String): Language = when (choice) {
        LanguageChoice.ZH -> Language.ZH
        LanguageChoice.EN -> Language.EN
        LanguageChoice.SYSTEM -> if (systemLanguageTag.lowercase().startsWith("zh")) Language.ZH else Language.EN
    }

    fun init(language: Language) {
        current = language
    }
}

/** The text in the current language: every user-facing string goes through this. */
fun tr(zh: String, en: String): String = if (Lang.current == Language.EN) en else zh

/** English singular/plural for counts ("1 set", "3 sets"); Chinese has no plural, so [zh] is used as is. */
fun trCount(n: Int, zh: String, one: String, other: String): String =
    if (Lang.current == Language.EN) (if (n == 1) one else other) else zh

/** Switching languages: platform code stores the choice and restarts the app so it takes effect everywhere. */
interface LanguageSettings {
    val choice: LanguageChoice
    fun change(choice: LanguageChoice)
}
