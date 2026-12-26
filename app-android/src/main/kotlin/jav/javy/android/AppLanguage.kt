package jav.javy.android

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList

/**
 * The app's language as Android keeps it (owner: it should show in the app info's Language page, Android 13+), and the
 * same thing as Settings → App language: either place changes both. "" = the system's.
 */
object AppLanguage {
    fun get(ctx: Context): String? {
        if (Build.VERSION.SDK_INT < 33) return null
        val l = ctx.getSystemService(LocaleManager::class.java).applicationLocales
        return if (l.isEmpty) "" else l[0].language
    }

    fun set(ctx: Context, code: String) {
        if (Build.VERSION.SDK_INT < 33) return
        val lm = ctx.getSystemService(LocaleManager::class.java)
        val want = if (code.isBlank()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(code)
        if (lm.applicationLocales != want) lm.applicationLocales = want
    }

    /** Picked in the app info since Javy last looked: into Javy's settings (and so its screens). */
    fun sync(ctx: Context) {
        val code = get(ctx) ?: return
        val javy = JavyRuntime.get(ctx)
        if (javy.settings.value.uiLanguage != code) javy.updateSettings { it.copy(uiLanguage = code) }
        else jav.javy.Strings.use(code)   // "System": the system's language may have changed
    }
}
