package jav.javy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The app's own words in the owner's language (owner: picked in Settings on Android, the system's on the PC, English when
 * there's no translation). Keyed by the English text, so a missing translation shows the English one.
 * Add a language: a map in Translations.kt and a line in [languages].
 */
object Strings {
    /** The languages the app can show: code to its own name. "" = the system's. */
    val languages = listOf("" to "System", "en" to "English", "de" to "Deutsch", "es" to "Español", "fr" to "Français",
        "it" to "Italiano", "pt" to "Português", "ro" to "Română")

    private val tables: Map<String, Map<String, String>> = mapOf("ro" to Romanian, "de" to German, "es" to Spanish,
        "fr" to French, "it" to Italian, "pt" to Portuguese)

    /** The language in use (a Compose state: changing it redraws every screen). */
    var lang by mutableStateOf("en")
        private set

    /** [choice] = a code from [languages]; "" or one without a translation = the system's, else English. */
    fun use(choice: String) {
        val want = choice.ifBlank { systemLanguage() }
        lang = if (want in tables || want == "en") want else "en"
    }

    fun systemLanguage(): String = runCatching { java.util.Locale.getDefault().language.lowercase() }.getOrDefault("en")

    fun t(english: String): String = if (lang == "en") english else tables[lang]?.get(english) ?: english

    /** With values: t("{0} min", 10). The placeholders are {0}, {1}, … in the English text and its translation. */
    fun t(english: String, vararg args: Any?): String =
        args.foldIndexed(t(english)) { i, s, a -> s.replace("{$i}", a.toString()) }
}

/** Short for [Strings.t]. */
fun tr(english: String): String = Strings.t(english)
fun tr(english: String, vararg args: Any?): String = Strings.t(english, *args)
