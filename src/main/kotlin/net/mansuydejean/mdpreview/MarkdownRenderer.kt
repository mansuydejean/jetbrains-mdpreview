package net.mansuydejean.mdpreview

import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.front.matter.YamlFrontMatterExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Code
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.Node
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.AttributeProvider
import org.commonmark.renderer.html.HtmlRenderer
import java.util.IdentityHashMap

/** Une entrée du sommaire. `id` est l'ancre HTML posée sur le titre correspondant. */
data class TocEntry(val level: Int, val title: String, val id: String) {
    override fun toString(): String = title // utilisé par le renderer par défaut du JTree
}

data class RenderResult(val html: String, val toc: List<TocEntry>)

class MarkdownRenderer {

    private val extensions = listOf(
        TablesExtension.create(),
        StrikethroughExtension.create(),
        TaskListItemsExtension.create(),
        AutolinkExtension.create(),
        YamlFrontMatterExtension.create(),
    )

    private val parser: Parser = Parser.builder().extensions(extensions).build()

    fun render(markdown: String): RenderResult {
        val document = parser.parse(markdown)

        // 1) Collecte des titres + génération d'ancres uniques (style GitHub)
        val ids = IdentityHashMap<Heading, String>()
        val toc = mutableListOf<TocEntry>()
        val usedSlugs = HashMap<String, Int>()
        document.accept(object : AbstractVisitor() {
            override fun visit(heading: Heading) {
                val title = plainText(heading).trim()
                val id = uniqueSlug(title, usedSlugs)
                ids[heading] = id
                toc += TocEntry(heading.level, title.ifEmpty { MdPreviewBundle.message("toc.untitled") }, id)
            }
        })

        // 2) Rendu HTML en posant les mêmes ids sur les <hN>
        val htmlRenderer = HtmlRenderer.builder()
            .extensions(extensions)
            .sanitizeUrls(true)
            .attributeProviderFactory {
                AttributeProvider { node, _, attributes ->
                    if (node is Heading) ids[node]?.let { attributes["id"] = it }
                }
            }
            .build()

        return RenderResult(htmlRenderer.render(document), toc)
    }

    private fun plainText(node: Node): String {
        val sb = StringBuilder()
        node.accept(object : AbstractVisitor() {
            override fun visit(text: Text) { sb.append(text.literal) }
            override fun visit(code: Code) { sb.append(code.literal) }
            override fun visit(softLineBreak: SoftLineBreak) { sb.append(' ') }
            override fun visit(hardLineBreak: HardLineBreak) { sb.append(' ') }
        })
        return sb.toString()
    }

    private fun uniqueSlug(title: String, used: MutableMap<String, Int>): String {
        val base = title.lowercase()
            .filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' }
            .replace(' ', '-')
            .ifEmpty { "section" }
        val n = used[base]
        return if (n == null) {
            used[base] = 1
            base
        } else {
            used[base] = n + 1
            "$base-$n"
        }
    }
}
