package net.mansuydejean.mdpreview

import com.intellij.AbstractBundle
import com.intellij.DynamicBundle
import org.jetbrains.annotations.Nls
import org.jetbrains.annotations.PropertyKey
import java.util.Locale
import java.util.ResourceBundle

private const val BUNDLE = "messages.MdPreviewBundle"

/**
 * Textes de l'interface : `messages/MdPreviewBundle.properties` (anglais, par défaut)
 * et `messages/MdPreviewBundle_<langue>.properties`.
 *
 * Langue choisie : celle du pack de langue de l'IDE s'il y en a un (chinois, japonais, coréen…),
 * sinon celle du système. JetBrains ne publie pas de pack français : sans ce repli,
 * l'interface serait toujours en anglais, même sur un poste en français.
 */
object MdPreviewBundle : AbstractBundle(BUNDLE) {

    @JvmStatic
    @Nls
    fun message(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Any): String =
        getMessage(key, *params)

    override fun findBundle(pathToBundle: String, loader: ClassLoader, control: ResourceBundle.Control): ResourceBundle =
        ResourceBundle.getBundle(pathToBundle, uiLocale(), loader, NO_FALLBACK)

    private fun uiLocale(): Locale {
        val ideLocale = DynamicBundle.getLocale()
        return if (ideLocale.language != Locale.ENGLISH.language) ideLocale else Locale.getDefault()
    }

    /** Pas de repli sur la locale par défaut de la JVM : bundle de la langue demandée, sinon le bundle de base (anglais). */
    private val NO_FALLBACK = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)
}
