package net.mansuydejean.mdpreview

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Disposer
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBase
import com.intellij.ui.jcef.JBCefJSQuery
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLoadHandlerAdapter
import javax.swing.JComponent

/** Aperçu rendu par Chromium embarqué (JCEF). */
class JcefPreviewView(
    parent: com.intellij.openapi.Disposable,
    private val onLinkClicked: (String) -> Unit,
) : PreviewView {

    private val browser = JBCefBrowser()
    private val linkQuery = JBCefJSQuery.create(browser as JBCefBrowserBase)
    private val css = PreviewView.loadCss()

    private var lastPage: PreviewPage? = null
    private var pageReady = false
    private var pendingBody: String? = null
    private var pendingAnchor: String? = null

    override val component: JComponent get() = browser.component

    init {
        Disposer.register(parent, this)
        Disposer.register(this, browser)
        Disposer.register(this, linkQuery) // enregistré après => libéré avant le browser

        linkQuery.addHandler { href ->
            ApplicationManager.getApplication().invokeLater { onLinkClicked(href) }
            null
        }

        browser.jbCefClient.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadEnd(cefBrowser: CefBrowser?, frame: CefFrame?, httpStatusCode: Int) {
                if (frame?.isMain == true) {
                    ApplicationManager.getApplication().invokeLater { onPageReady() }
                }
            }
        }, browser.cefBrowser)
    }

    override fun show(page: PreviewPage, sameDocument: Boolean) {
        lastPage = page
        if (sameDocument) {
            if (pageReady) runJs("window.__mdUpdate(${jsString(page.bodyHtml)});")
            else pendingBody = page.bodyHtml
            return
        }
        pageReady = false
        pendingBody = null
        // Ne PAS passer l'URL du .md à loadHTML() : si l'interception de JCEF rate
        // (encodage de l'URL, etc.), Chromium charge le vrai fichier et affiche le Markdown brut.
        // Les liens/images relatifs sont résolus grâce au <base href> posé dans buildHtml().
        browser.loadHTML(buildHtml(page))
    }

    override fun scrollTo(anchorId: String) {
        if (pageReady) runJs("window.__mdScrollTo(${jsString(anchorId)});")
        else pendingAnchor = anchorId
    }

    override fun reload() {
        lastPage?.let { show(it, sameDocument = false) }
    }

    override fun dispose() = Unit

    private fun onPageReady() {
        pageReady = true
        pendingBody?.let { runJs("window.__mdUpdate(${jsString(it)});") }
        pendingAnchor?.let { runJs("window.__mdScrollTo(${jsString(it)});") }
        pendingBody = null
        pendingAnchor = null
    }

    private fun runJs(code: String) {
        browser.cefBrowser.executeJavaScript(code, browser.cefBrowser.url, 0)
    }

    private fun buildHtml(page: PreviewPage): String {
        val theme = PreviewTheme.current()
        val base = PreviewView.baseHref(page.documentUrl)
            ?.let { """<base href="${PreviewView.escapeAttr(it)}">""" }.orEmpty()
        // Le JS intercepte tous les clics de liens : ancres internes gérées dans la page,
        // le reste renvoyé côté IDE (navigateur externe, autre .md, fichier du projet).
        val script = """
            window.__mdUpdate = function (html) {
              document.getElementById('content').innerHTML = html;
            };
            window.__mdScrollTo = function (id) {
              var el = document.getElementById(id);
              if (!el) return;
              el.scrollIntoView({ block: 'start' });
              el.classList.remove('mdp-flash'); void el.offsetWidth; el.classList.add('mdp-flash');
            };
            document.addEventListener('click', function (e) {
              var a = e.target.closest ? e.target.closest('a[href]') : null;
              if (!a) return;
              var href = a.getAttribute('href');
              e.preventDefault();
              if (href.charAt(0) === '#') { window.__mdScrollTo(decodeURIComponent(href.substring(1))); return; }
              ${linkQuery.inject("href")}
            }, true);
        """.trimIndent()

        return """
            <!DOCTYPE html>
            <html><head><meta charset="utf-8">$base
            <style>${theme.cssVariables()}</style>
            <style>$css</style>
            </head><body>
            <article id="content">${page.bodyHtml}</article>
            <script>$script</script>
            </body></html>
        """.trimIndent()
    }

    private fun jsString(s: String): String {
        val sb = StringBuilder(s.length + 16).append('"')
        for (c in s) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                ' ' -> sb.append("\\u2028")
                ' ' -> sb.append("\\u2029")
                '<' -> sb.append("\\u003c")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }
}
