package net.mansuydejean.mdpreview

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.ide.ui.LafManagerListener
import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.wm.IdeFocusManager
import java.awt.BorderLayout
import javax.swing.JPanel
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.colors.EditorColorsListener
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbAwareToggleAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import com.intellij.ide.projectView.ProjectView
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowId
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.Alarm
import com.intellij.util.ui.tree.TreeUtil
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreeSelectionModel

class MdPreviewPanel(
    private val project: Project,
    private val toolWindow: ToolWindow,
) : SimpleToolWindowPanel(true, true), Disposable {

    private val props = PropertiesComponent.getInstance()
    private val renderer = MarkdownRenderer()
    private val previewListener = object : PreviewListener {
        override fun linkClicked(href: String) = onLinkClicked(href)
        override fun findResult(result: FindResult) { findBar?.onResult(result) }
        override fun findRequested(selection: String) = openFind(selection)
        override fun findCloseRequested() { findBar?.close() }
    }
    private val view: PreviewView =
        if (isJcefAvailable()) JcefPreviewView(this, previewListener)
        else SwingPreviewView(previewListener).also { com.intellij.openapi.util.Disposer.register(this, it) }

    /** Barre de recherche au-dessus de l'aperçu, créée à la première ouverture. */
    private var findBar: PreviewFindBar? = null
    private val previewArea = JPanel(BorderLayout()).apply { add(view.component, BorderLayout.CENTER) }

    private val tocRoot = DefaultMutableTreeNode()
    private val tocModel = DefaultTreeModel(tocRoot)
    private val tocTree = Tree(tocModel).apply {
        isRootVisible = false
        showsRootHandles = true
        selectionModel.selectionMode = TreeSelectionModel.SINGLE_TREE_SELECTION
        emptyText.text = MdPreviewBundle.message("toc.empty")
    }
    private var lastToc: List<TocEntry> = emptyList()
    private var rebuildingToc = false

    private val splitter = OnePixelSplitter(false, "MdPreview.tocSplitter", 0.28f)
    private val updateAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)

    private var tocVisible = props.getBoolean(KEY_TOC_VISIBLE, false)
    private val service: MdPreviewService get() = project.getService(MdPreviewService::class.java)

    private var currentFile: VirtualFile? = null

    /** Fichier affiché dans cet onglet. */
    val file: VirtualFile? get() = currentFile

    /**
     * Onglet épinglé : ouvert explicitement, il ne suit pas l'éditeur.
     * L'onglet non épinglé est l'onglet « aperçu », réutilisé par le suivi de l'éditeur.
     */
    var pinned: Boolean = false
        set(value) {
            field = value
            updateContentTitle()
        }

    init {
        splitter.secondComponent = previewArea
        applyTocVisibility()
        setContent(splitter)
        setToolbar(createToolbar())

        // Raccourci « Rechercher » de l'IDE (Ctrl+F / ⌘F) dans tout le panneau
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = openFind()
        }.registerCustomShortcutSet(ActionManager.getInstance().getAction(IdeActions.ACTION_FIND).shortcutSet, this)

        tocTree.addTreeSelectionListener {
            if (rebuildingToc) return@addTreeSelectionListener
            val entry = (tocTree.lastSelectedPathComponent as? DefaultMutableTreeNode)?.userObject as? TocEntry
            entry?.let { view.scrollTo(it.id) }
        }

        subscribeToEvents()
        showEmpty() // le service choisit ensuite le fichier à afficher
    }

    // ------------------------------------------------------------------ API

    fun showFile(file: VirtualFile, anchor: String? = null) {
        val same = file == currentFile
        currentFile = file
        render(sameDocument = same)
        anchor?.let { view.scrollTo(it) }
    }

    override fun dispose() = Unit

    // --------------------------------------------------------------- find

    /**
     * Ouvre la barre de recherche (ou y replace le focus).
     * @param selection texte sélectionné dans l'aperçu ; null : le demander à la vue
     */
    private fun openFind(selection: String? = null) {
        val bar = findBar ?: PreviewFindBar(view, this) {
            IdeFocusManager.getInstance(project).requestFocus(view.component, true)
        }.also {
            findBar = it
            previewArea.add(it.component, BorderLayout.NORTH)
        }
        bar.open(selection)
        previewArea.revalidate()
        previewArea.repaint()
        if (selection == null) view.requestSelection { if (bar.isOpen && it.isNotBlank()) bar.open(it) }
    }

    private fun closeFind() {
        findBar?.close()
        previewArea.revalidate()
    }

    // ------------------------------------------------------------ rendering

    private fun render(sameDocument: Boolean) {
        val file = currentFile
        if (file == null || !file.isValid) {
            showEmpty()
            return
        }
        val text = FileDocumentManager.getInstance().getDocument(file)?.text
            ?: runCatching { VfsUtilCore.loadText(file) }.getOrDefault("")
        val result = renderer.render(text)
        val url = if (file.isInLocalFileSystem) file.url else null
        view.show(PreviewPage(result.html, url), sameDocument)
        updateToc(result.toc)
        setTitle(file.name)
    }

    private fun showEmpty() {
        currentFile = null
        view.show(
            PreviewPage(emptyHtml(), null),
            sameDocument = false,
        )
        updateToc(emptyList())
        setTitle("")
    }

    private fun scheduleRender() {
        updateAlarm.cancelAllRequests()
        updateAlarm.addRequest({ render(sameDocument = true) }, 250)
    }

    /** Titre courant de l'onglet ; mémorisé car le contenu n'existe pas encore pendant init. */
    var title: String = ""
        private set

    /** true si un fichier est affiché (la croix de l'onglet n'est proposée que dans ce cas). */
    val hasFile: Boolean get() = currentFile != null

    /** Vide l'aperçu (le panneau reste en place) ; l'onglet redevient l'onglet « aperçu ». */
    fun clear() {
        updateAlarm.cancelAllRequests()
        pinned = false
        showEmpty()
    }

    private fun setTitle(title: String) {
        this.title = title
        updateContentTitle()
        service.updateCloseable()
    }

    private fun updateContentTitle() {
        val content = toolWindow.contentManager.getContent(this) ?: return
        content.displayName = title
        content.description = when {
            !hasFile -> null
            pinned -> currentFile?.presentableUrl
            else -> MdPreviewBundle.message("tab.tooltip.preview", currentFile?.presentableUrl.orEmpty())
        }
    }

    // ----------------------------------------------------------------- TOC

    private fun updateToc(toc: List<TocEntry>) {
        if (toc == lastToc) return
        lastToc = toc
        rebuildingToc = true
        try {
            tocRoot.removeAllChildren()
            val stack = ArrayDeque<Pair<Int, DefaultMutableTreeNode>>()
            for (entry in toc) {
                val node = DefaultMutableTreeNode(entry)
                while (stack.isNotEmpty() && stack.last().first >= entry.level) stack.removeLast()
                (stack.lastOrNull()?.second ?: tocRoot).add(node)
                stack.addLast(entry.level to node)
            }
            tocModel.reload()
            TreeUtil.expandAll(tocTree)
        } finally {
            rebuildingToc = false
        }
    }

    private fun applyTocVisibility() {
        splitter.firstComponent = if (tocVisible) ScrollPaneFactory.createScrollPane(tocTree, true) else null
        splitter.revalidate()
        splitter.repaint()
    }

    // --------------------------------------------------------------- links

    private fun onLinkClicked(href: String) {
        val lower = href.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:")) {
            BrowserUtil.browse(href)
            return
        }
        val base = currentFile?.parent ?: return
        val path = URLDecoder.decode(href.substringBefore('#').removePrefix("file://"), StandardCharsets.UTF_8)
        val anchor = href.substringAfter('#', "").takeIf { it.isNotEmpty() }
        val target = if (path.isEmpty()) currentFile else base.findFileByRelativePath(path)
            ?: VirtualFileManager.getInstance().findFileByUrl("file://$path")
        when {
            target == null -> return
            isMarkdown(target) -> showFile(target, anchor)
            !target.isDirectory -> OpenFileDescriptor(project, target).navigate(true)
        }
    }

    // ------------------------------------------------------------- events

    private fun subscribeToEvents() {
        EditorFactory.getInstance().eventMulticaster.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                val file = currentFile ?: return
                if (FileDocumentManager.getInstance().getFile(event.document) == file) scheduleRender()
            }
        }, this)

        val appBus = ApplicationManager.getApplication().messageBus.connect(this)
        appBus.subscribe(VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
            override fun after(events: List<VFileEvent>) {
                val file = currentFile ?: return
                for (e in events) {
                    if (e.file != file) continue
                    when (e) {
                        is VFileDeleteEvent -> ApplicationManager.getApplication().invokeLater { service.close(this@MdPreviewPanel) }
                        is VFilePropertyChangeEvent -> ApplicationManager.getApplication().invokeLater { setTitle(file.name) }
                        else -> ApplicationManager.getApplication().invokeLater { scheduleRender() }
                    }
                    return
                }
            }
        })
        appBus.subscribe(LafManagerListener.TOPIC, LafManagerListener { view.reload() })
        appBus.subscribe(EditorColorsManager.TOPIC, EditorColorsListener { view.reload() })
    }

    // ------------------------------------------------------------ toolbar

    private fun createToolbar(): javax.swing.JComponent {
        val group = DefaultActionGroup().apply {
            add(object : DumbAwareToggleAction(msg("toolbar.toc.text"), msg("toolbar.toc.description"), AllIcons.Toolwindows.ToolWindowStructure) {
                override fun isSelected(e: AnActionEvent) = tocVisible
                override fun setSelected(e: AnActionEvent, state: Boolean) {
                    tocVisible = state
                    props.setValue(KEY_TOC_VISIBLE, state, false)
                    applyTocVisibility()
                }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
            add(object : DumbAwareToggleAction(msg("toolbar.find.text"), msg("toolbar.find.description"), AllIcons.Actions.Find) {
                override fun isSelected(e: AnActionEvent) = findBar?.isOpen == true
                override fun setSelected(e: AnActionEvent, state: Boolean) { if (state) openFind() else closeFind() }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            }.apply {
                // affiche le raccourci de l'IDE dans l'infobulle
                copyShortcutFrom(ActionManager.getInstance().getAction(IdeActions.ACTION_FIND))
            })
            addSeparator()
            add(object : DumbAwareToggleAction(msg("toolbar.follow.text"), msg("toolbar.follow.description"), AllIcons.General.AutoscrollFromSource) {
                override fun isSelected(e: AnActionEvent) = service.followEditor
                override fun setSelected(e: AnActionEvent, state: Boolean) { service.followEditor = state }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
            add(object : DumbAwareToggleAction(msg("toolbar.pin.text"), msg("toolbar.pin.description"), AllIcons.General.Pin_tab) {
                override fun isSelected(e: AnActionEvent) = pinned
                override fun setSelected(e: AnActionEvent, state: Boolean) { pinned = state }
                override fun update(e: AnActionEvent) {
                    super.update(e)
                    e.presentation.isEnabled = hasFile
                }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
            add(object : DumbAwareAction(msg("toolbar.open.text"), msg("toolbar.open.description"), AllIcons.Actions.MenuOpen) {
                override fun actionPerformed(e: AnActionEvent) {
                    val descriptor = FileChooserDescriptor(true, false, false, false, false, false)
                        .withFileFilter { isMarkdown(it) }
                        .withTitle(msg("toolbar.open.chooser.title"))
                    FileChooser.chooseFile(descriptor, project, currentFile)?.let { service.open(it) }
                }
            })
            add(object : DumbAwareAction(msg("toolbar.editor.text"), msg("toolbar.editor.description"), AllIcons.Actions.EditSource) {
                override fun actionPerformed(e: AnActionEvent) {
                    currentFile?.let { OpenFileDescriptor(project, it).navigate(true) }
                }
                override fun update(e: AnActionEvent) { e.presentation.isEnabled = currentFile != null }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
            add(object : DumbAwareAction(msg("toolbar.locate.text"), msg("toolbar.locate.description"), AllIcons.General.Locate) {
                override fun actionPerformed(e: AnActionEvent) {
                    val file = currentFile ?: return
                    val projectWindow = ToolWindowManager.getInstance(project).getToolWindow(ToolWindowId.PROJECT_VIEW) ?: return
                    projectWindow.activate({ ProjectView.getInstance(project).select(null, file, true) }, true)
                }
                override fun update(e: AnActionEvent) { e.presentation.isEnabled = currentFile?.isValid == true }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
            add(object : DumbAwareAction(msg("toolbar.refresh.text"), msg("toolbar.refresh.description"), AllIcons.Actions.Refresh) {
                override fun actionPerformed(e: AnActionEvent) { render(sameDocument = true) }
                override fun update(e: AnActionEvent) { e.presentation.isEnabled = currentFile != null }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("MdPreviewToolbar", group, true)
        toolbar.targetComponent = this
        return toolbar.component
    }

    companion object {
        private const val KEY_TOC_VISIBLE = "mdpreview.toc.visible"
        private val MD_EXTENSIONS = setOf("md", "markdown", "mdown", "mkd", "mkdn")

        fun isMarkdown(file: VirtualFile): Boolean =
            !file.isDirectory && file.extension?.lowercase() in MD_EXTENSIONS

        /**
         * JCEF (Chromium) utilisable ? Dans les IDE 2026.3, JCEF est un module à part
         * (com.intellij.modules.jcef, dépendance optionnelle dans plugin.xml) : s'il est absent
         * ou désactivé, ses classes sont introuvables et on se rabat sur l'aperçu Swing.
         */
        private fun isJcefAvailable(): Boolean =
            try {
                JBCefApp.isSupported()
            } catch (e: LinkageError) {
                false
            }

        private fun msg(key: String): String = MdPreviewBundle.message(key)

        private fun emptyHtml(): String {
            val title = StringUtil.escapeXmlEntities(msg("preview.empty.title"))
            val hint = StringUtil.escapeXmlEntities(msg("preview.empty.hint"))
            return "<p class=\"mdp-empty\">$title<br>$hint</p>"
        }
    }
}
