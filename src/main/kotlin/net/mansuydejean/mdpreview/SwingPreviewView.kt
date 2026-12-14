package net.mansuydejean.mdpreview

import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.JBUI
import java.awt.Rectangle
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.SwingUtilities
import javax.swing.event.HyperlinkEvent
import javax.swing.text.html.HTMLDocument
import javax.swing.text.html.HTMLEditorKit

/** Repli quand JCEF n'est pas disponible : rendu Swing (CSS limité). */
class SwingPreviewView(private val onLinkClicked: (String) -> Unit) : PreviewView {

    private val pane = JEditorPane().apply {
        isEditable = false
        editorKit = HTMLEditorKit()
        border = JBUI.Borders.empty(8, 16)
        addHyperlinkListener { e ->
            if (e.eventType != HyperlinkEvent.EventType.ACTIVATED) return@addHyperlinkListener
            val href = e.description ?: return@addHyperlinkListener
            if (href.startsWith("#")) scrollTo(href.substring(1)) else onLinkClicked(href)
        }
    }
    private val scroll = JBScrollPane(pane)
    private var lastPage: PreviewPage? = null

    override val component: JComponent get() = scroll

    override fun show(page: PreviewPage, sameDocument: Boolean) {
        lastPage = page
        val position = scroll.viewport.viewPosition
        pane.text = buildHtml(page)
        SwingUtilities.invokeLater {
            scroll.viewport.viewPosition = if (sameDocument) position else java.awt.Point(0, 0)
        }
    }

    override fun scrollTo(anchorId: String) {
        val doc = pane.document as? HTMLDocument ?: return
        val element = doc.getElement(anchorId) ?: return
        val r = pane.modelToView2D(element.startOffset) ?: return
        pane.scrollRectToVisible(Rectangle(0, r.y.toInt(), 1, scroll.viewport.height))
    }

    override fun reload() {
        lastPage?.let { show(it, sameDocument = true) }
    }

    override fun dispose() = Unit

    private fun buildHtml(page: PreviewPage): String {
        val t = PreviewTheme.current()
        val base = PreviewView.baseHref(page.documentUrl)
            ?.let { """<base href="${PreviewView.escapeAttr(it)}">""" }.orEmpty()
        // HTMLEditorKit ne gère ni les variables CSS ni le CSS moderne : valeurs en dur.
        val css = """
            body { background: ${t.bg}; color: ${t.fg}; font-family: '${t.fontFamily}'; font-size: ${t.fontSizePx}pt; }
            a { color: ${t.link}; }
            code, pre { font-family: '${t.monoFamily}'; background: ${t.codeBg}; }
            pre { padding: 8px; }
            blockquote { color: ${t.muted}; margin-left: 8px; padding-left: 8px; border-left: 3px solid ${t.border}; }
            td, th { border: 1px solid ${t.border}; padding: 4px 8px; }
            h1, h2 { border-bottom: 1px solid ${t.border}; }
        """.trimIndent()
        return "<html><head>$base<style>$css</style></head><body>${page.bodyHtml}</body></html>"
    }
}
