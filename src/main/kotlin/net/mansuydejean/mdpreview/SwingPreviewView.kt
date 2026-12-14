package net.mansuydejean.mdpreview

import com.intellij.ui.ColorUtil
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.JBUI
import java.awt.Point
import java.awt.Rectangle
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.SwingUtilities
import javax.swing.event.HyperlinkEvent
import javax.swing.text.DefaultHighlighter
import javax.swing.text.Element
import javax.swing.text.StyleConstants
import javax.swing.text.html.HTML
import javax.swing.text.html.HTMLDocument
import javax.swing.text.html.HTMLEditorKit

/** Repli quand JCEF n'est pas disponible : rendu Swing (CSS limité). */
class SwingPreviewView(private val listener: PreviewListener) : PreviewView {

    private val pane = JEditorPane().apply {
        isEditable = false
        editorKit = HTMLEditorKit()
        border = JBUI.Borders.empty(8, 16)
        addHyperlinkListener { e ->
            if (e.eventType != HyperlinkEvent.EventType.ACTIVATED) return@addHyperlinkListener
            val href = e.description ?: return@addHyperlinkListener
            if (href.startsWith("#")) scrollTo(href.substring(1)) else listener.linkClicked(href)
        }
    }
    private val scroll = JBScrollPane(pane)
    private var lastPage: PreviewPage? = null

    private var findOptions: FindOptions? = null
    private var matches: List<IntRange> = emptyList()
    private var current = -1
    private val highlightTags = ArrayList<Any>()

    override val component: JComponent get() = scroll

    override fun show(page: PreviewPage, sameDocument: Boolean) {
        lastPage = page
        val position = scroll.viewport.viewPosition
        clearHighlights() // surlignage refait sur le nouveau document, ci-dessous
        pane.text = buildHtml(page)
        SwingUtilities.invokeLater {
            scroll.viewport.viewPosition = if (sameDocument) position else Point(0, 0)
            if (findOptions != null) runFind(keepCurrent = sameDocument)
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

    override fun find(options: FindOptions?) {
        findOptions = options
        runFind(keepCurrent = false)
    }

    override fun findNext(forward: Boolean) {
        if (matches.isEmpty()) return
        val n = matches.size
        setCurrent(((current + if (forward) 1 else -1) % n + n) % n, scroll = true)
        report()
    }

    override fun requestSelection(callback: (String) -> Unit) = callback(pane.selectedText.orEmpty())

    override fun dispose() = Unit

    // --------------------------------------------------------------- search

    private fun runFind(keepCurrent: Boolean) {
        val previous = current
        clearHighlights()
        matches = emptyList()
        current = -1
        val options = findOptions ?: return
        if (options.text.isEmpty()) return report()
        val pattern = options.toPattern() ?: return listener.findResult(FindResult(0, -1, badPattern = true))
        val doc = pane.document as? HTMLDocument ?: return report()

        val found = ArrayList<IntRange>()
        val matcher = pattern.matcher(doc.getText(0, doc.length))
        while (found.size < FindOptions.LIMIT && matcher.find()) {
            if (matcher.end() > matcher.start() && inScope(doc, matcher.start(), options.scope)) {
                found += matcher.start() until matcher.end()
            }
        }
        matches = found
        val painter = DefaultHighlighter.DefaultHighlightPainter(ColorUtil.fromHex(PreviewTheme.current().findBg))
        for (range in found) highlightTags += pane.highlighter.addHighlight(range.first, range.last + 1, painter)
        if (found.isNotEmpty()) {
            setCurrent(if (keepCurrent && previous >= 0) minOf(previous, found.size - 1) else firstVisible(), scroll = !keepCurrent)
        }
        report()
    }

    private fun report() = listener.findResult(FindResult(matches.size, current))

    private fun clearHighlights() {
        highlightTags.forEach { pane.highlighter.removeHighlight(it) }
        highlightTags.clear()
    }

    private fun setCurrent(index: Int, scroll: Boolean) {
        val theme = PreviewTheme.current()
        repaint(current, theme.findBg)
        current = index
        repaint(current, theme.findCurrentBg)
        if (scroll) scrollToOffset(matches[index].first)
    }

    private fun repaint(index: Int, hex: String) {
        if (index !in matches.indices || index !in highlightTags.indices) return
        pane.highlighter.removeHighlight(highlightTags[index])
        val range = matches[index]
        highlightTags[index] = pane.highlighter.addHighlight(
            range.first, range.last + 1, DefaultHighlighter.DefaultHighlightPainter(ColorUtil.fromHex(hex)),
        )
    }

    private fun firstVisible(): Int {
        val top = pane.viewToModel2D(scroll.viewport.viewPosition)
        return matches.indexOfFirst { it.first >= top }.takeIf { it >= 0 } ?: 0
    }

    private fun scrollToOffset(offset: Int) {
        val r = pane.modelToView2D(offset)?.bounds ?: return
        val visible = scroll.viewport.viewRect
        if (!visible.contains(r)) {
            pane.scrollRectToVisible(Rectangle(r.x, maxOf(0, r.y - visible.height / 2), 1, visible.height))
        }
    }

    /** Filtre de la barre de recherche, d'après les balises HTML qui englobent la position. */
    private fun inScope(doc: HTMLDocument, offset: Int, scope: FindScope): Boolean {
        if (scope == FindScope.ALL) return true
        val leaf = doc.getCharacterElement(offset)
        val tags = HashSet<HTML.Tag>()
        // balises « en ligne » (code, a…) : attributs de l'élément feuille
        leaf.attributes.attributeNames.toList().filterIsInstanceTo(tags)
        var e: Element? = leaf
        while (e != null) {
            (e.attributes.getAttribute(StyleConstants.NameAttribute) as? HTML.Tag)?.let { tags += it }
            e = e.parentElement
        }
        val code = HTML.Tag.CODE in tags || HTML.Tag.PRE in tags
        return when (scope) {
            FindScope.ALL -> true
            FindScope.HEADINGS -> tags.any { it in HEADINGS }
            FindScope.CODE -> code
            FindScope.EXCEPT_CODE -> !code
            FindScope.TABLES -> HTML.Tag.TABLE in tags
            FindScope.LINKS -> HTML.Tag.A in tags
        }
    }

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

    private companion object {
        val HEADINGS = setOf(HTML.Tag.H1, HTML.Tag.H2, HTML.Tag.H3, HTML.Tag.H4, HTML.Tag.H5, HTML.Tag.H6)
    }
}
