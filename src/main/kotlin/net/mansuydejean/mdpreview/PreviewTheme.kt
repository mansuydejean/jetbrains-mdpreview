package net.mansuydejean.mdpreview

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
) {
    fun cssVariables(): String = """
        :root {
          color-scheme: ${if (dark) "dark" else "light"};
          --bg: $bg; --fg: $fg; --muted: $muted; --border: $border;
          --code-bg: $codeBg; --stripe: $stripe; --link: $link;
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
            return PreviewTheme(
                dark = !JBColor.isBright(),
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
            )
        }
    }
}
