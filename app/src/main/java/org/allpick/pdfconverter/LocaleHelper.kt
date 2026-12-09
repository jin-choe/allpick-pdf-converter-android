package org.allpick.pdfconverter

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

data class AppLanguage(
    val tag: String,
    val shortLabel: String,
    val nativeName: String
)

object LocaleHelper {

    val supportedLanguages: List<AppLanguage> = listOf(
        AppLanguage(tag = "en", shortLabel = "EN", nativeName = "English"),
        AppLanguage(tag = "ko", shortLabel = "KO", nativeName = "한국어"),
        AppLanguage(tag = "zh", shortLabel = "中文", nativeName = "中文 (简体)"),
        AppLanguage(tag = "ja", shortLabel = "日本語", nativeName = "日本語"),
        AppLanguage(tag = "hi", shortLabel = "हिन्दी", nativeName = "हिन्दी"),
        AppLanguage(tag = "ru", shortLabel = "RU", nativeName = "Русский"),
        AppLanguage(tag = "es", shortLabel = "ES", nativeName = "Español"),
        AppLanguage(tag = "pt", shortLabel = "PT", nativeName = "Português"),
        AppLanguage(tag = "vi", shortLabel = "VI", nativeName = "Tiếng Việt"),
        AppLanguage(tag = "th", shortLabel = "ไทย", nativeName = "ไทย")
    )

    fun resolveTag(rawTag: String?): String {
        val normalized = rawTag?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val base = normalized.substringBefore('-').substringBefore('_')
        return if (supportedLanguages.any { it.tag == base }) base else "en"
    }

    fun currentLanguage(context: Context): AppLanguage {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val rawTag = if (!appLocales.isEmpty) {
            appLocales[0]?.toLanguageTag() ?: appLocales[0]?.language
        } else {
            val configLocales = context.resources.configuration.locales
            if (!configLocales.isEmpty) {
                configLocales[0]?.toLanguageTag() ?: configLocales[0]?.language
            } else {
                Locale.getDefault().language
            }
        }
        val tag = resolveTag(rawTag)
        return supportedLanguages.first { it.tag == tag }
    }

    fun formatButtonLabel(context: Context): String {
        return "🌐 ${currentLanguage(context).shortLabel}"
    }

    fun applyLanguage(tag: String) {
        val resolved = resolveTag(tag)
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(resolved))
    }

    fun showLanguagePicker(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val current = currentLanguage(activity)
        val currentIndex = supportedLanguages.indexOfFirst { it.tag == current.tag }.coerceAtLeast(0)
        val labels = supportedLanguages.map { it.nativeName }.toTypedArray()

        AlertDialog.Builder(activity)
            .setTitle(R.string.language_dialog_title)
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                dialog.dismiss()
                val chosen = supportedLanguages.getOrNull(which) ?: return@setSingleChoiceItems
                if (chosen.tag != current.tag) {
                    applyLanguage(chosen.tag)
                }
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }
}
