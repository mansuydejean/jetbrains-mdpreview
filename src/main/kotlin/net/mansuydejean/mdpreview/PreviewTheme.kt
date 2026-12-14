package net.mansuydejean.mdpreview

import com.intellij.openapi.editor.colors.EditorColors
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.ui.ColorUtil
import com.intellij.ui.JBColor
import com.intellij.ui.scale.JBUIScale
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.Color

/** Couleurs/polices de l'aperçu, dérivées du thème et du schéma d'éditeur courants. */
data class PreviewTheme(
    val dark: Boolean,
    val bg: String,
    val fg: String,
    val muted: String,
    val border: String,
    val codeBg: String,
    val stripe: String,
    val link: String,
    val fontFamily: String,
    val monoFamily: String,
    val fontSizePx: Int,
    /** Occurrences de la recherche : couleurs de l'éditeur (résultat de recherche, sélection pour la courante). */
    val findBg: String,
    val findCurrentBg: String,
    val findCurrentFg: String,
) {
    fun cssVariables(): String = """
        :root {
          color-scheme: ${if (dark) "dark" else "light"};
          --bg: $bg; --fg: $fg; --muted: $muted; --border: $border;
          --code-bg: $codeBg; --stripe: $stripe; --link: $link;
          --find-bg: $findBg; --find-current-bg: $findCurrentBg; --find-current-fg: $findCurrentFg;
          --font: "$fontFamily", -apple-system, "Segoe UI", Helvetica, Arial, sans-serif;
          --mono: "$monoFamily", "JetBrains Mono", Consolas, Menlo, monospace;
          --font-size: ${fontSizePx}px;
        }
    """.trimIndent()

    companion object {
        fun current(): PreviewTheme {
            val scheme = EditorColorsManager.getInstance().globalScheme
            val bg: Color = scheme.defaultBackground
            val fg: Color = scheme.defaultForeground
            fun hex(c: Color) = "#" + ColorUtil.toHex(c)
            fun mix(ratio: Double) = hex(ColorUtil.mix(bg, fg, ratio))
            val uiFont = UIUtil.getLabelFont()
            val dark = !JBColor.isBright()
            val findBg = scheme.getAttributes(EditorColors.SEARCH_RESULT_ATTRIBUTES)?.backgroundColor
                ?: if (dark) Color(0x32593D) else Color(0xF6EBBC)
            val selectionBg = scheme.getColor(EditorColors.SELECTION_BACKGROUND_COLOR)
                ?: if (dark) Color(0x214283) else Color(0xA6D2FF)
            val selectionFg = scheme.getColor(EditorColors.SELECTION_FOREGROUND_COLOR) ?: fg
            return PreviewTheme(
                dark = dark,
                bg = hex(bg),
                fg = hex(fg),
                muted = mix(0.6),
                border = mix(0.18),
                codeBg = mix(0.07),
                stripe = mix(0.035),
                link = hex(JBUI.CurrentTheme.Link.Foreground.ENABLED),
                fontFamily = uiFont.family,
                monoFamily = scheme.editorFontName,
                fontSizePx = Math.round(uiFont.size / JBUIScale.scale(1f)) + 1,
                findBg = hex(findBg),
                findCurrentBg = hex(selectionBg),
                findCurrentFg = hex(selectionFg),
            )
        }
    }
}
