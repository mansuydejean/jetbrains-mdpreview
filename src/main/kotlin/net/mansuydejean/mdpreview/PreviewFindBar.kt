package net.mansuydejean.mdpreview

import com.intellij.ide.ActivityTracker
import com.intellij.icons.AllIcons
import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.actionSystem.Toggleable
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbAwareToggleAction
import com.intellij.openapi.wm.IdeFocusManager
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.JBColor
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.event.DocumentEvent

/**
 * Barre de recherche de l'aperçu, sur le modèle de celle de l'éditeur :
 * champ avec historique · Respecter la casse / Mots entiers / Regex · compteur · précédent / suivant · filtre · fermer.
 *
 * Construite avec des composants publics de la plateforme : le composant de l'éditeur
 * (SearchReplaceComponent) est interne à l'IDE et son API change d'une version à l'autre.
 *
 * @param shortcutRoot composant (le panneau) sur lequel sont posés les raccourcis
 *        « occurrence suivante / précédente » de l'IDE (F3, ⌘G…), actifs aussi quand le focus est dans l'aperçu
 */
class PreviewFindBar(
    private val view: PreviewView,
    shortcutRoot: JComponent,
    private val onClosed: () -> Unit,
) {
    private val props = PropertiesComponent.getInstance()

    private var matchCase = props.getBoolean(KEY_CASE, false)
    private var wholeWords = props.getBoolean(KEY_WORDS, false)
    private var regex = props.getBoolean(KEY_REGEX, false)
    private var scope = runCatching { FindScope.valueOf(props.getValue(KEY_SCOPE, FindScope.ALL.name)) }
        .getOrDefault(FindScope.ALL)

    /** true tant que la barre est affichée. */
    var isOpen = false
        private set
    private var result = FindResult(0, -1)

    private val searchField = SearchTextField(true, KEY_HISTORY).apply {
        textEditor.columns = 24
        textEditor.emptyText.text = msg("find.field.placeholder")
    }
    private val status = JBLabel().apply {
        border = JBUI.Borders.empty(0, 6)
        foreground = UIUtil.getContextHelpForeground()
    }
    private val nextAction = NavigateAction(forward = true)
    private val previousAction = NavigateAction(forward = false)

    private val optionsToolbar = toolbar(
        "MdPreviewFindOptions",
        OptionAction("find.option.case", AllIcons.Actions.MatchCase, { matchCase }) { matchCase = it; props.setValue(KEY_CASE, it, false) },
        OptionAction("find.option.words", AllIcons.Actions.Words, { wholeWords }) { wholeWords = it; props.setValue(KEY_WORDS, it, false) },
        OptionAction("find.option.regex", AllIcons.Actions.Regex, { regex }) { regex = it; props.setValue(KEY_REGEX, it, false) },
    )
    private val navigationToolbar = toolbar("MdPreviewFindNavigation", previousAction, nextAction, ScopeGroup())
    private val closeToolbar = toolbar("MdPreviewFindClose", object : DumbAwareAction(msg("find.close.text"), null, AllIcons.Actions.Close) {
        override fun actionPerformed(e: AnActionEvent) = close()
    })

    val component: JComponent = JPanel(BorderLayout()).apply {
        isVisible = false
        border = JBUI.Borders.compound(
            JBUI.Borders.customLineBottom(JBColor.border()),
            JBUI.Borders.empty(2, 4, 2, 0),
        )
        val left = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            isOpaque = false
            add(searchField)
            add(optionsToolbar.component)
            add(status)
            add(navigationToolbar.component)
        }
        add(left, BorderLayout.CENTER)
        add(closeToolbar.component, BorderLayout.EAST)
    }

    init {
        listOf(optionsToolbar, navigationToolbar, closeToolbar).forEach { it.targetComponent = component }

        searchField.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = search()
        })

        val actions = ActionManager.getInstance()
        nextAction.registerCustomShortcutSet(actions.getAction(IdeActions.ACTION_FIND_NEXT).shortcutSet, shortcutRoot)
        previousAction.registerCustomShortcutSet(actions.getAction(IdeActions.ACTION_FIND_PREVIOUS).shortcutSet, shortcutRoot)

        // Dans la barre : Entrée / Maj+Entrée comme dans l'éditeur, Échap pour fermer
        EnterAction(forward = true).registerCustomShortcutSet(CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)), component)
        EnterAction(forward = false).registerCustomShortcutSet(
            CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK)), component,
        )
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = close()
        }.registerCustomShortcutSet(CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)), component)
    }

    /**
     * Affiche la barre et place le focus dans le champ, texte sélectionné.
     * @param text texte à chercher (sélection de l'aperçu) ; ignoré s'il est vide ou sur plusieurs lignes
     */
    fun open(text: String?) {
        if (!text.isNullOrBlank() && '\n' !in text.trim() && text.length <= 500 && searchField.text != text) {
            searchField.text = text // relance la recherche via le listener
        }
        if (!isOpen) {
            isOpen = true
            component.isVisible = true
            search()
        }
        searchField.selectText()
        IdeFocusManager.getGlobalInstance().requestFocus(searchField.textEditor, true)
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        rememberText()
        component.isVisible = false
        view.find(null)
        onClosed()
    }

    fun onResult(r: FindResult) {
        if (!isOpen) return
        result = r
        val text = searchField.text
        val count = if (r.truncated) "${r.count}+" else r.count.toString()
        status.text = when {
            text.isEmpty() -> ""
            r.badPattern -> msg("find.status.bad.pattern")
            r.count == 0 -> msg("find.status.none")
            else -> MdPreviewBundle.message("find.status.position", r.current + 1, count)
        }
        val notFound = text.isNotEmpty() && (r.count == 0 || r.badPattern)
        status.foreground = if (notFound) JBColor.RED else UIUtil.getContextHelpForeground()
        searchField.textEditor.putClientProperty("JComponent.outline", if (notFound) "error" else null)
        searchField.repaint()
        ActivityTracker.getInstance().inc() // met à jour l'état des boutons précédent / suivant
    }

    private fun search() {
        if (!isOpen) return
        view.find(FindOptions(searchField.text, matchCase, wholeWords, regex, scope))
    }

    private fun rememberText() {
        if (searchField.text.isNotEmpty()) searchField.addCurrentTextToHistory()
    }

    private fun navigate(forward: Boolean) {
        if (isOpen && result.count > 0) view.findNext(forward)
    }

    private fun toolbar(place: String, vararg actions: AnAction): ActionToolbar =
        ActionManager.getInstance().createActionToolbar(place, DefaultActionGroup(*actions), true).apply {
            setReservePlaceAutoPopupIcon(false)
            component.isOpaque = false
            component.border = JBUI.Borders.empty()
        }

    // ------------------------------------------------------------- actions

    private inner class NavigateAction(private val forward: Boolean) : DumbAwareAction(
        msg(if (forward) "find.next.text" else "find.previous.text"),
        null,
        if (forward) AllIcons.Actions.NextOccurence else AllIcons.Actions.PreviousOccurence,
    ) {
        override fun actionPerformed(e: AnActionEvent) = navigate(forward)
        override fun update(e: AnActionEvent) { e.presentation.isEnabled = isOpen && result.count > 0 }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /** Entrée dans le champ : occurrence suivante (ou précédente) et texte mémorisé dans l'historique. */
    private inner class EnterAction(private val forward: Boolean) : DumbAwareAction() {
        override fun actionPerformed(e: AnActionEvent) {
            rememberText()
            navigate(forward)
        }
    }

    private inner class OptionAction(
        key: String,
        icon: Icon,
        private val get: () -> Boolean,
        private val set: (Boolean) -> Unit,
    ) : DumbAwareToggleAction(msg(key), null, icon) {
        override fun isSelected(e: AnActionEvent) = get()
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            set(state)
            search()
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /** Bouton filtre : où chercher dans le document (enfoncé quand le filtre n'est pas « Partout »). */
    private inner class ScopeGroup : DefaultActionGroup(msg("find.filter.text"), true) {
        init {
            templatePresentation.icon = AllIcons.General.Filter
            FindScope.values().forEach { add(ScopeAction(it)) }
        }

        override fun update(e: AnActionEvent) {
            e.presentation.text = if (scope == FindScope.ALL) msg("find.filter.text")
            else MdPreviewBundle.message("find.filter.active", msg(scope.messageKey))
            Toggleable.setSelected(e.presentation, scope != FindScope.ALL)
        }

        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    private inner class ScopeAction(private val value: FindScope) : DumbAwareToggleAction(msg(value.messageKey)) {
        override fun isSelected(e: AnActionEvent) = scope == value
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            scope = value
            props.setValue(KEY_SCOPE, value.name, FindScope.ALL.name)
            search()
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    private companion object {
        const val KEY_CASE = "mdpreview.find.matchCase"
        const val KEY_WORDS = "mdpreview.find.wholeWords"
        const val KEY_REGEX = "mdpreview.find.regex"
        const val KEY_SCOPE = "mdpreview.find.scope"
        const val KEY_HISTORY = "mdpreview.find.history"

        fun msg(key: String): String = MdPreviewBundle.message(key)
    }
}
