package app.kilo.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList

/**
 * Where the language choice lives. On Android 13+ it is the system's per-app language (so the choice
 * shows in, and can be made from, system Settings → Apps → Kilo → Language); before that it is a
 * private preference.
 */
object AndroidLanguage {
    private const val PREFS = "kilo_language"
    private const val KEY = "choice"

    fun read(context: Context): LanguageChoice =
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (locales.isEmpty) LanguageChoice.SYSTEM else Lang.resolve(LanguageChoice.SYSTEM, locales[0].language).toChoice()
        } else {
            LanguageChoice.of(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
        }

    /** The phone's own language, ignoring any per-app language. */
    fun systemTag(): String = Resources.getSystem().configuration.locales[0]?.language.orEmpty()

    fun resolve(context: Context): Language = Lang.resolve(read(context), systemTag())

    fun write(context: Context, choice: LanguageChoice) {
        if (Build.VERSION.SDK_INT >= 33) {
            val tags = when (choice) {
                LanguageChoice.SYSTEM -> LocaleList.getEmptyLocaleList()
                LanguageChoice.ZH -> LocaleList.forLanguageTags("zh-CN")
                LanguageChoice.EN -> LocaleList.forLanguageTags("en")
            }
            context.getSystemService(LocaleManager::class.java).applicationLocales = tags
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, choice.key).commit()
        }
    }

    /** Relaunches Kilo in a fresh process, so no screen, cache or widget keeps text in the old language. */
    fun restart(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        context.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    private fun Language.toChoice() = if (this == Language.ZH) LanguageChoice.ZH else LanguageChoice.EN
}

class AndroidLanguageSettings(private val context: Context) : LanguageSettings {
    override val choice: LanguageChoice get() = AndroidLanguage.read(context)

    override fun change(choice: LanguageChoice) {
        if (choice == this.choice) return
        AndroidLanguage.write(context, choice)
        if (AndroidLanguage.resolve(context) != Lang.current) AndroidLanguage.restart(context)
    }
}
