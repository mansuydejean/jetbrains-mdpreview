package net.mansuydejean.mdpreview

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.components.Service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.content.ContentManager
import com.intellij.ui.content.ContentManagerEvent
import com.intellij.ui.content.ContentManagerListener

const val MD_PREVIEW_TOOL_WINDOW_ID = "MD Preview"

class MdPreviewToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        project.getService(MdPreviewService::class.java).init(toolWindow)
    }
}

/**
 * Gère les onglets du tool window (un [MdPreviewPanel] par onglet) :
 *  - ouverture explicite d'un fichier → onglet épinglé dédié ;
 *  - suivi de l'éditeur → un seul onglet « aperçu » (non épinglé), réutilisé ;
 *  - croix d'un onglet → fermeture, sauf pour le dernier qui est simplement vidé.
 */
@Service(Service.Level.PROJECT)
class MdPreviewService(private val project: Project) {

    private val props = PropertiesComponent.getInstance()
    private var toolWindow: ToolWindow? = null
    private val contentManager: ContentManager? get() = toolWindow?.contentManager

    var followEditor: Boolean
        get() = props.getBoolean(KEY_FOLLOW, true)
        set(value) {
            props.setValue(KEY_FOLLOW, value, true)
            if (value) selectedEditorMarkdown()?.let { follow(it) }
        }

    fun init(tw: ToolWindow) {
        toolWindow = tw
        tw.contentManager.addContentManagerListener(object : ContentManagerListener {
            override fun contentRemoveQuery(event: ContentManagerEvent) {
                // Dernier onglet : on le vide au lieu de le supprimer.
                // (La fermeture du projet ne passe pas par cette requête.)
                if (tw.contentManager.contentCount > 1) return
                event.consume()
                (event.content.component as? MdPreviewPanel)?.clear()
            }
            override fun contentAdded(event: ContentManagerEvent) = updateCloseable()
            override fun contentRemoved(event: ContentManagerEvent) = updateCloseable()
        })
        project.messageBus.connect(tw.disposable).subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun selectionChanged(event: FileEditorManagerEvent) {
                    val file = event.newFile ?: return
                    if (followEditor && MdPreviewPanel.isMarkdown(file)) follow(file)
                }
            },
        )

        // Premier onglet : le .md actif dans l'éditeur, s'il y en a un
        val panel = addPanel(pinned = false)
        selectedEditorMarkdown()?.let { panel.showFile(it) }
    }

    /** Ouverture explicite : onglet dédié et épinglé (réutilise l'onglet qui affiche déjà ce fichier, ou un onglet vide). */
    fun open(file: VirtualFile) {
        val tw = ToolWindowManager.getInstance(project).getToolWindow(MD_PREVIEW_TOOL_WINDOW_ID) ?: return
        tw.activate({
            val all = panels()
            val existing = all.firstOrNull { it.file == file }
            val panel = existing ?: all.firstOrNull { !it.hasFile } ?: addPanel(pinned = true)
            panel.pinned = true
            if (existing == null) panel.showFile(file)
            select(panel)
        }, true)
    }

    /** Ferme l'onglet du panneau (ou le vide si c'est le dernier). */
    fun close(panel: MdPreviewPanel) {
        val cm = contentManager ?: return
        val content = cm.getContent(panel) ?: return
        if (cm.contentCount > 1) cm.removeContent(content, true) else panel.clear()
    }

    /** La croix est proposée sur tout onglet, sauf le dernier quand il est déjà vide. */
    fun updateCloseable() {
        val cm = contentManager ?: return
        for (c in cm.contents) {
            c.isCloseable = cm.contentCount > 1 || (c.component as? MdPreviewPanel)?.hasFile == true
        }
    }

    // ---------------------------------------------------------------------

    /** Suivi de l'éditeur : onglet qui affiche déjà le fichier, sinon l'onglet « aperçu » non épinglé. */
    private fun follow(file: VirtualFile) {
        if (toolWindow == null) return // tool window jamais ouvert : rien à faire
        val all = panels()
        val panel = all.firstOrNull { it.file == file }
            ?: all.firstOrNull { !it.pinned }
            ?: all.firstOrNull { !it.hasFile }
            ?: addPanel(pinned = false)
        if (panel.file != file) panel.showFile(file)
        select(panel)
    }

    private fun addPanel(pinned: Boolean): MdPreviewPanel {
        val tw = toolWindow!!
        // Le composant doit exister avant addContent() (getComponent() est @NotNull)
        val panel = MdPreviewPanel(project, tw)
        panel.pinned = pinned
        val content = ContentFactory.getInstance().createContent(panel, panel.title, false)
        content.setDisposer(panel)
        tw.contentManager.addContent(content)
        return panel
    }

    private fun panels(): List<MdPreviewPanel> =
        contentManager?.contents?.mapNotNull { it.component as? MdPreviewPanel }.orEmpty()

    private fun select(panel: MdPreviewPanel) {
        val cm = contentManager ?: return
        cm.getContent(panel)?.let { cm.setSelectedContent(it) }
    }

    private fun selectedEditorMarkdown(): VirtualFile? =
        FileEditorManager.getInstance(project).selectedFiles.firstOrNull { MdPreviewPanel.isMarkdown(it) }

    companion object {
        private const val KEY_FOLLOW = "mdpreview.follow.editor"
    }
}

/** Clic droit sur un .md (vue projet, onglet, éditeur) → « Ouvrir dans MD Preview ». */
class OpenInMdPreviewAction : DumbAwareAction() {
    override fun update(e: AnActionEvent) {
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE)
        e.presentation.isEnabledAndVisible = e.project != null && file != null && MdPreviewPanel.isMarkdown(file)
        // Libellé traduit ici (et non via plugin.xml) pour suivre la langue du système, voir MdPreviewBundle
        e.presentation.text = MdPreviewBundle.message("action.open.in.preview.text")
        e.presentation.description = MdPreviewBundle.message("action.open.in.preview.description")
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        project.getService(MdPreviewService::class.java).open(file)
    }

    override fun getActionUpdateThread() = ActionUpdateThread.BGT
}
