package ink.icoding.idea.claudecode

import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.editor.EditorFactory
import com.intellij.ui.EditorTextField
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JSplitPane

class ChangePreviewDialog(
    project: Project,
    private val path: String,
    private val change: ClaudeChangeTrackerService.ChangeView,
    private val onApply: (path: String, editedAfter: String) -> Unit,
    private val onDiscard: (path: String) -> Unit
) : DialogWrapper(project, true) {

    private val fileType = FileTypeManager.getInstance().getFileTypeByFileName(path)
    private val beforeEditor = EditorTextField(
        EditorFactory.getInstance().createDocument(change.before),
        project,
        fileType,
        true,
        false
    )
    private val afterEditor = EditorTextField(
        EditorFactory.getInstance().createDocument(change.after),
        project,
        fileType,
        false,
        false
    )

    init {
        title = when {
            change.isNewFile -> "Preview New File: $path"
            change.isDeletedFile -> "Preview Deleted File: $path"
            else -> "Preview Change: $path"
        }
        init()
        setSize(980, 640)
    }

    override fun createCenterPanel(): JComponent {
        val panel = JPanel(BorderLayout())
        panel.preferredSize = Dimension(960, 620)
        panel.border = JBUI.Borders.empty(8)

        val top = JLabel(path)
        top.border = JBUI.Borders.emptyBottom(8)

        val split = JSplitPane(JSplitPane.HORIZONTAL_SPLIT)
        split.leftComponent = wrapWithTitle(beforeTitle(), beforeEditor)
        split.rightComponent = wrapWithTitle(afterTitle(), afterEditor)
        split.resizeWeight = 0.5

        panel.add(top, BorderLayout.NORTH)
        panel.add(split, BorderLayout.CENTER)
        return panel
    }

    override fun createActions(): Array<Action> {
        return arrayOf(ApplySingleAction(), DiscardSingleAction(), cancelAction)
    }

    private inner class ApplySingleAction : DialogWrapperAction("Apply This File") {
        override fun doAction(e: java.awt.event.ActionEvent?) {
            onApply(path, afterEditor.text)
            close(OK_EXIT_CODE)
        }
    }

    private inner class DiscardSingleAction : DialogWrapperAction("Cancel This File") {
        override fun doAction(e: java.awt.event.ActionEvent?) {
            onDiscard(path)
            close(CANCEL_EXIT_CODE)
        }
    }

    private fun wrapWithTitle(title: String, editor: EditorTextField): JComponent {
        val panel = JPanel(BorderLayout())
        panel.border = JBUI.Borders.empty(4)
        panel.add(JLabel(title), BorderLayout.NORTH)
        panel.add(editor, BorderLayout.CENTER)
        return panel
    }

    private fun beforeTitle(): String {
        return when {
            change.isNewFile -> "Before (File Does Not Exist)"
            change.isDeletedFile -> "Before"
            else -> "Before"
        }
    }

    private fun afterTitle(): String {
        return when {
            change.isDeletedFile -> "After (Will Be Removed)"
            else -> "After (Editable)"
        }
    }
}


