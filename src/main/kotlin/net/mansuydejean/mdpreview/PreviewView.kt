package net.mansuydejean.mdpreview

import com.intellij.openapi.Disposable
import javax.swing.JComponent

/**
 * Contenu à afficher.
 * @param bodyHtml HTML du corps (rendu commonmark)
 * @param documentUrl URL file:// du .md (sert de base pour les images/liens relatifs), ou null
 */
data class PreviewPage(val bodyHtml: String, val documentUrl: String?)

/** Surface d'affichage de l'aperçu (JCEF si dispo, sinon Swing). */
interface PreviewView : Disposable {
    val component: JComponent

    /**
     * @param sameDocument true si c'est une mise à jour du même fichier
     *        (on conserve alors la position de défilement).
     */
    fun show(page: PreviewPage, sameDocument: Boolean)

    /** Fait défiler jusqu'à l'élément d'id [anchorId]. */
    fun scrollTo(anchorId: String)

    /** Recharge entièrement (changement de thème). */
    fun reload()

    /**
     * Surligne les occurrences de [options] (null : efface la recherche). La recherche reste active :
     * elle est relancée à chaque mise à jour du contenu. Résultat via [PreviewListener.findResult].
     */
    fun find(options: FindOptions?)

    /** Passe à l'occurrence suivante ou précédente (en bouclant) et la fait défiler à l'écran. */
    fun findNext(forward: Boolean)

    /** Texte sélectionné dans l'aperçu (éventuellement en différé). */
    fun requestSelection(callback: (String) -> Unit)

    companion object {
        internal fun loadCss(): String =
            PreviewView::class.java.getResource("/mdpreview/preview.css")?.readText().orEmpty()

        internal fun baseHref(documentUrl: String?): String? =
            documentUrl?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }?.let { "$it/" }

        internal fun escapeAttr(s: String) =
            s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
    }
}
