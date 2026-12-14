package net.mansuydejean.mdpreview

import java.util.regex.Pattern

/** Partie du document où chercher (bouton filtre de la barre de recherche). */
enum class FindScope(val messageKey: String) {
    ALL("find.scope.all"),
    HEADINGS("find.scope.headings"),
    CODE("find.scope.code"),
    EXCEPT_CODE("find.scope.except.code"),
    TABLES("find.scope.tables"),
    LINKS("find.scope.links"),
}

data class FindOptions(
    val text: String,
    val matchCase: Boolean,
    val wholeWords: Boolean,
    val regex: Boolean,
    val scope: FindScope,
) {
    /**
     * Expression Java équivalente à celle construite en JavaScript dans [JcefPreviewView]
     * (utilisée par l'aperçu Swing). null si l'expression régulière saisie est invalide.
     */
    fun toPattern(): Pattern? {
        var source = if (regex) text else Pattern.quote(text)
        if (wholeWords) source = "(?<![\\p{L}\\p{N}_])(?:$source)(?![\\p{L}\\p{N}_])"
        val flags = if (matchCase) 0 else Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        return try {
            Pattern.compile(source, flags)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    companion object {
        /** Au-delà, on arrête de compter (et de surligner) : affichage « N+ ». */
        const val LIMIT = 10000
    }
}

/**
 * Résultat d'une recherche dans l'aperçu.
 * @param current index (à partir de 0) de l'occurrence courante, -1 s'il n'y en a pas
 */
data class FindResult(
    val count: Int,
    val current: Int,
    val badPattern: Boolean = false,
) {
    val truncated: Boolean get() = count >= FindOptions.LIMIT
}

/** Évènements remontés par la surface d'affichage vers le panneau. */
interface PreviewListener {
    fun linkClicked(href: String)

    /** Résultat d'une recherche lancée par [PreviewView.find] (ou relancée après mise à jour du contenu). */
    fun findResult(result: FindResult)

    /** Raccourci « Rechercher » tapé dans la page (JCEF), avec le texte sélectionné. */
    fun findRequested(selection: String)

    /** Échap tapé dans la page (JCEF) pendant une recherche. */
    fun findCloseRequested()
}
