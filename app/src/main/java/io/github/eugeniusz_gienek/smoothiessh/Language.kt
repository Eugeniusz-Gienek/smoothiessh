package io.github.eugeniusz_gienek.smoothiessh

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The language of the app. Usually it's the one of the phone, but not everybody wants that. Android 13 and newer can do it
 * themselves and have it in their own settings, too.
 */
object Language {
    /** The same as in res/xml/languages.xml */
    val ALL = listOf("en", "pl", "uk", "de", "es", "fi", "fr", "pt")

    /** In the language itself, so everybody finds their own */
    fun name(tag: String): String = Locale.forLanguageTag(tag).let { own -> own.getDisplayLanguage(own).replaceFirstChar { it.titlecase(own) } }

    /** Empty for the one of the phone */
    fun chosen(context: Context): String = if (Build.VERSION.SDK_INT >= 33) {
        context.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) "" else it[0].language }
    } else {
        context.app.settings.language
    }

    fun choose(activity: Activity, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            activity.app.settings.language = tag
            activity.app.translate()
            activity.recreate()
        }
    }

    /** What an older Android has to be told about it, or null if there's nothing to tell */
    fun own(app: App): Configuration? {
        if (Build.VERSION.SDK_INT >= 33) return null
        val tag = app.settings.language
        val locales = if (tag.isEmpty()) Resources.getSystem().configuration.locales else LocaleList.forLanguageTags(tag)
        // For dates
        LocaleList.setDefault(locales)
        return if (tag.isEmpty()) null else Configuration().apply { setLocales(locales) }
    }
}
