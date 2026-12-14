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
    private val listener: PreviewListener,
) : PreviewView {

    private val browser = JBCefBrowser()
    private val linkQuery = JBCefJSQuery.create(browser as JBCefBrowserBase)
    private val findQuery = JBCefJSQuery.create(browser as JBCefBrowserBase)
    private val css = PreviewView.loadCss()

    private var lastPage: PreviewPage? = null
    private var pageReady = false
    private var pendingBody: String? = null
    private var pendingAnchor: String? = null

    /** Recherche active : réappliquée quand la page est rechargée (autre fichier, changement de thème). */
    private var findOptions: FindOptions? = null
    private var selectionCallback: ((String) -> Unit)? = null

    override val component: JComponent get() = browser.component

    init {
        Disposer.register(parent, this)
        Disposer.register(this, browser)
        Disposer.register(this, linkQuery) // enregistré après => libéré avant le browser
        Disposer.register(this, findQuery)

        linkQuery.addHandler { href ->
            ApplicationManager.getApplication().invokeLater { listener.linkClicked(href) }
            null
        }
        findQuery.addHandler { message ->
            ApplicationManager.getApplication().invokeLater { onFindMessage(message) }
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

    override fun find(options: FindOptions?) {
        findOptions = options
        if (pageReady) runJs("window.__mdFind(${findJs(options)}, false);")
        // sinon : appliquée par onPageReady()
    }

    override fun findNext(forward: Boolean) {
        if (pageReady) runJs("window.__mdFindGo(${if (forward) 1 else -1});")
    }

    override fun requestSelection(callback: (String) -> Unit) {
        if (!pageReady) {
            callback("")
            return
        }
        selectionCallback = callback
        runJs("window.__mdFindSend('s|' + String(window.getSelection()));")
    }

    override fun dispose() = Unit

    private fun onPageReady() {
        pageReady = true
        pendingBody?.let { runJs("window.__mdUpdate(${jsString(it)});") }
        findOptions?.let { runJs("window.__mdFind(${findJs(it)}, false);") }
        pendingAnchor?.let { runJs("window.__mdScrollTo(${jsString(it)});") }
        pendingBody = null
        pendingAnchor = null
    }

    /** Messages envoyés par le JS : `r|nombre|courante|erreur`, `s|sélection`, `o|sélection`, `c|`. */
    private fun onFindMessage(message: String) {
        val type = message.substringBefore('|')
        val rest = message.substringAfter('|', "")
        when (type) {
            "r" -> {
                val parts = rest.split('|')
                val count = parts.getOrNull(0)?.toIntOrNull() ?: 0
                val current = parts.getOrNull(1)?.toIntOrNull() ?: -1
                listener.findResult(FindResult(count, current, badPattern = parts.getOrNull(2) == "1"))
            }
            "s" -> {
                selectionCallback?.invoke(rest)
                selectionCallback = null
            }
            "o" -> listener.findRequested(rest)
            "c" -> listener.findCloseRequested()
        }
    }

    private fun runJs(code: String) {
        browser.cefBrowser.executeJavaScript(code, browser.cefBrowser.url, 0)
    }

    private fun findJs(o: FindOptions?): String =
        if (o == null) "null"
        else """{"text":${jsString(o.text)},"matchCase":${o.matchCase},"words":${o.wholeWords},"regex":${o.regex},"scope":"${o.scope.name}"}"""

    private fun buildHtml(page: PreviewPage): String {
        val theme = PreviewTheme.current()
        val base = PreviewView.baseHref(page.documentUrl)
            ?.let { """<base href="${PreviewView.escapeAttr(it)}">""" }.orEmpty()
        // Le JS intercepte tous les clics de liens : ancres internes gérées dans la page,
        // le reste renvoyé côté IDE (navigateur externe, autre .md, fichier du projet).
        val script = """
            window.__mdUpdate = function (html) {
              document.getElementById('content').innerHTML = html;
              if (window.__mdFindState.opts) window.__mdFind(window.__mdFindState.opts, true);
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
            window.__mdFindSend = function (payload) { ${findQuery.inject("payload")} };
            $FIND_SCRIPT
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

    private companion object {
        /**
         * Recherche dans la page. Les nœuds texte d'un même bloc (paragraphe, élément de liste, cellule…)
         * sont concaténés : une occurrence peut chevaucher du gras, un lien, du code en ligne…
         * Chaque occurrence est entourée d'un ou plusieurs <mark class="mdp-find">.
         * Mêmes règles que FindOptions.toPattern() (aperçu Swing).
         */
        val FIND_SCRIPT = """
            (function () {
              var LIMIT = ${FindOptions.LIMIT};
              var BLOCK = /^(P|LI|H[1-6]|TD|TH|PRE|BLOCKQUOTE|DIV|ARTICLE|SECTION|DT|DD|UL|OL|TABLE|THEAD|TBODY|TR|BODY)${'$'}/;
              var SCOPES = {
                HEADINGS: function (e) { return !!e.closest('h1,h2,h3,h4,h5,h6'); },
                CODE: function (e) { return !!e.closest('code,pre'); },
                EXCEPT_CODE: function (e) { return !e.closest('code,pre'); },
                TABLES: function (e) { return !!e.closest('table'); },
                LINKS: function (e) { return !!e.closest('a'); }
              };
              var state = window.__mdFindState = { opts: null, matches: [], current: -1 };
              function root() { return document.getElementById('content'); }
              function report(bad) {
                window.__mdFindSend('r|' + state.matches.length + '|' + state.current + '|' + (bad ? '1' : '0'));
              }
              function clear() {
                var parents = [];
                root().querySelectorAll('mark.mdp-find').forEach(function (m) {
                  var p = m.parentNode;
                  while (m.firstChild) p.insertBefore(m.firstChild, m);
                  p.removeChild(m);
                  if (parents.indexOf(p) < 0) parents.push(p);
                });
                parents.forEach(function (p) { p.normalize(); });
                state.matches = []; state.current = -1;
              }
              function buildRegex(o) {
                var src = o.regex ? o.text : o.text.replace(/[.*+?^${'$'}{}()|[\]\\]/g, '\\${'$'}&');
                if (o.words) src = '(?<![\\p{L}\\p{N}_])(?:' + src + ')(?![\\p{L}\\p{N}_])';
                var flags = 'g' + (o.matchCase ? '' : 'i');
                try { return new RegExp(src, flags + 'u'); }
                catch (e) { if (o.words) throw e; return new RegExp(src, flags); }
              }
              function blockOf(n) {
                var e = n.parentNode;
                while (e && !BLOCK.test(e.nodeName)) e = e.parentNode;
                return e;
              }
              function groups(scope) {
                var accept = SCOPES[scope];
                var walker = document.createTreeWalker(root(), NodeFilter.SHOW_TEXT, null);
                var res = [], cur = null, curBlock = null, n;
                while ((n = walker.nextNode())) {
                  if (!n.nodeValue) continue;
                  if (accept && !accept(n.parentNode)) { cur = null; continue; }
                  var b = blockOf(n);
                  if (!cur || b !== curBlock) { cur = { text: '', nodes: [] }; res.push(cur); curBlock = b; }
                  cur.nodes.push({ node: n, start: cur.text.length });
                  cur.text += n.nodeValue;
                }
                return res;
              }
              function wrap(g, ranges, out) {
                var base = out.length;
                ranges.forEach(function () { out.push([]); });
                // De la fin vers le début : les découpages ne décalent pas les positions restant à traiter.
                for (var ni = g.nodes.length - 1; ni >= 0; ni--) {
                  var node = g.nodes[ni].node, ns = g.nodes[ni].start, ne = ns + node.nodeValue.length;
                  for (var mi = ranges.length - 1; mi >= 0; mi--) {
                    var s = Math.max(ranges[mi][0], ns), e = Math.min(ranges[mi][1], ne);
                    if (s >= e) continue;
                    var mid = node.splitText(s - ns);
                    mid.splitText(e - s);
                    var mark = document.createElement('mark');
                    mark.className = 'mdp-find';
                    mid.parentNode.insertBefore(mark, mid);
                    mark.appendChild(mid);
                    out[base + mi].unshift(mark);
                  }
                }
              }
              function firstVisible() {
                for (var i = 0; i < state.matches.length; i++) {
                  if (state.matches[i][0].getBoundingClientRect().bottom > 0) return i;
                }
                return 0;
              }
              function setCurrent(index, scroll) {
                var old = state.matches[state.current];
                if (old) old.forEach(function (m) { m.classList.remove('mdp-find-current'); });
                state.current = index;
                var cur = state.matches[index];
                if (!cur) return;
                cur.forEach(function (m) { m.classList.add('mdp-find-current'); });
                if (scroll) {
                  var r = cur[0].getBoundingClientRect();
                  if (r.top < 0 || r.bottom > window.innerHeight) cur[0].scrollIntoView({ block: 'center', inline: 'nearest' });
                }
              }
              // keep : relance après mise à jour du contenu (on garde l'occurrence courante, sans défiler)
              window.__mdFind = function (opts, keep) {
                var previous = state.current;
                clear();
                state.opts = opts;
                if (!opts) return;
                if (!opts.text) { report(false); return; }
                var re;
                try { re = buildRegex(opts); } catch (e) { report(true); return; }
                var all = [];
                groups(opts.scope).forEach(function (g) {
                  if (all.length >= LIMIT) return;
                  var ranges = [], m;
                  re.lastIndex = 0;
                  while ((m = re.exec(g.text)) && all.length + ranges.length < LIMIT) {
                    if (m[0].length === 0) { re.lastIndex++; continue; }
                    ranges.push([m.index, m.index + m[0].length]);
                  }
                  if (ranges.length) wrap(g, ranges, all);
                });
                state.matches = all;
                if (all.length) setCurrent(keep && previous >= 0 ? Math.min(previous, all.length - 1) : firstVisible(), !keep);
                report(false);
              };
              window.__mdFindGo = function (delta) {
                var n = state.matches.length;
                if (!n) return;
                setCurrent(((state.current + delta) % n + n) % n, true);
                report(false);
              };
              // Raccourcis tapés dans la page : selon le mode de JCEF, ils n'arrivent pas toujours à l'IDE.
              document.addEventListener('keydown', function (e) {
                if ((e.metaKey || e.ctrlKey) && !e.altKey && !e.shiftKey && (e.key === 'f' || e.key === 'F')) {
                  e.preventDefault();
                  window.__mdFindSend('o|' + String(window.getSelection()));
                } else if (e.key === 'Escape' && state.opts) {
                  e.preventDefault();
                  window.__mdFindSend('c|');
                }
              });
            })();
        """.trimIndent()
    }
}
