package ink.icoding.idea.claudecode

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.ColorUtil
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.MarkdownParser
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.swing.BoxLayout
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JToggleButton
import javax.swing.ListSelectionModel
import javax.swing.SwingUtilities

class MyToolWindowFactory : ToolWindowFactory {
    override fun shouldBeAvailable(project: Project) = true

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = ClaudeCodeToolWindowPanel(project)
        val content = toolWindow.contentManager.factory.createContent(panel, null, false)
        toolWindow.contentManager.addContent(content)
    }
}

private class ClaudeCodeToolWindowPanel(private val project: Project) : JPanel(BorderLayout()) {
    private val cliService = ClaudeCliService.getInstance(project)
    private val changeTracker = ClaudeChangeTrackerService.getInstance(project)
    private val sessionState = ClaudeChatSessionState.getInstance(project)
    private val sessions = mutableListOf<ChatSession>()
    private lateinit var currentSession: ChatSession

    private val sessionTitle = JLabel()
    private val messagesPanel = JPanel()
    private val messagesScrollPane = JBScrollPane(messagesPanel)
    private val changedFilesModel = DefaultListModel<String>()
    private val changedFilesList = JBList(changedFilesModel)
    private val inputArea = JBTextArea(5, 30)
    private val toggleChangedFiles = JToggleButton()
    private val changedFilesContainer = JPanel(BorderLayout())

    init {
        border = JBUI.Borders.empty(8)

        restoreSessions()

        val top = buildTopPanel()
        val center = buildCenterPanel()
        val bottom = buildBottomPanel()

        add(top, BorderLayout.NORTH)
        add(center, BorderLayout.CENTER)
        add(bottom, BorderLayout.SOUTH)

        refreshSessionView()
        refreshChangedFiles()
    }

    private fun buildTopPanel(): JComponent {
        val panel = JPanel(BorderLayout())
        panel.border = JBUI.Borders.emptyBottom(8)

        sessionTitle.font = sessionTitle.font.deriveFont(16f)
        panel.add(sessionTitle, BorderLayout.CENTER)

        val actions = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0))

        val historyButton = JButton(MyMessageBundle.message("chat.top.history"))
        historyButton.toolTipText = MyMessageBundle.message("chat.top.history")
        historyButton.addActionListener { showHistoryPicker() }

        val newButton = JButton(MyMessageBundle.message("chat.top.new"))
        newButton.toolTipText = MyMessageBundle.message("chat.top.new")
        newButton.addActionListener {
            currentSession = createSession()
            persistSessions()
            refreshSessionView()
            refreshChangedFiles()
        }

        actions.add(historyButton)
        actions.add(newButton)
        panel.add(actions, BorderLayout.EAST)

        return panel
    }

    private fun buildCenterPanel(): JComponent {
        messagesPanel.layout = BoxLayout(messagesPanel, BoxLayout.Y_AXIS)
        messagesPanel.border = JBUI.Borders.empty(4)
        messagesScrollPane.minimumSize = Dimension(200, 220)
        return messagesScrollPane
    }

    private fun buildBottomPanel(): JComponent {
        val panel = JPanel()
        panel.layout = BoxLayout(panel, BoxLayout.Y_AXIS)
        panel.border = JBUI.Borders.emptyTop(8)

        panel.add(buildChangedFilesPanel())
        panel.add(buildInputPanel())

        return panel
    }

    private fun buildChangedFilesPanel(): JComponent {
        val header = JPanel(BorderLayout())
        toggleChangedFiles.addActionListener {
            changedFilesContainer.isVisible = toggleChangedFiles.isSelected
            updateChangedFilesHeader()
            revalidate()
            repaint()
        }

        val right = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0))
        val applyButton = JButton(MyMessageBundle.message("chat.changes.apply"))
        applyButton.addActionListener { applySelectedChanges() }
        val cancelButton = JButton(MyMessageBundle.message("chat.changes.cancel"))
        cancelButton.addActionListener { discardSelectedChanges() }
        right.add(applyButton)
        right.add(cancelButton)

        header.add(toggleChangedFiles, BorderLayout.WEST)
        header.add(right, BorderLayout.EAST)

        changedFilesList.selectionMode = ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
        changedFilesList.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) {
                    changedFilesList.selectedValue?.let { showChangedFileDiff(it) }
                }
            }
        })
        changedFilesContainer.add(JBScrollPane(changedFilesList), BorderLayout.CENTER)
        changedFilesContainer.preferredSize = Dimension(200, 100)

        val panel = JPanel(BorderLayout())
        panel.border = JBUI.Borders.compound(
            JBUI.Borders.customLine(ThemeColors.border()),
            JBUI.Borders.empty(6)
        )
        panel.add(header, BorderLayout.NORTH)
        panel.add(changedFilesContainer, BorderLayout.CENTER)

        toggleChangedFiles.isSelected = false
        changedFilesContainer.isVisible = false
        updateChangedFilesHeader()

        return panel
    }

    private fun buildInputPanel(): JComponent {
        val panel = JPanel(BorderLayout())
        panel.border = JBUI.Borders.emptyTop(8)

        val toolbar = JPanel(FlowLayout(FlowLayout.LEFT, 4, 0))
        val attachButton = JButton(MyMessageBundle.message("chat.input.attach"))
        attachButton.addActionListener { chooseAndInsertAttachments() }
        toolbar.add(attachButton)

        val forcePlainTextCheckbox = JCheckBox(MyMessageBundle.message("chat.input.force.plain.text"))
        forcePlainTextCheckbox.toolTipText = MyMessageBundle.message("chat.input.force.plain.text.comment")
        forcePlainTextCheckbox.isSelected = ClaudeCodeSettingsState.getInstance().forcePlainTextRender
        forcePlainTextCheckbox.addActionListener {
            ClaudeCodeSettingsState.getInstance().forcePlainTextRender = forcePlainTextCheckbox.isSelected
            refreshSessionView()
        }
        toolbar.add(forcePlainTextCheckbox)

        val sendButton = JButton(MyMessageBundle.message("chat.input.send"))
        sendButton.addActionListener { sendMessage() }

        inputArea.lineWrap = true
        inputArea.wrapStyleWord = true

        val editorArea = JPanel(BorderLayout())
        editorArea.border = JBUI.Borders.compound(
            JBUI.Borders.customLine(ThemeColors.border()),
            JBUI.Borders.empty(6)
        )
        editorArea.add(toolbar, BorderLayout.NORTH)
        editorArea.add(JBScrollPane(inputArea), BorderLayout.CENTER)
        editorArea.add(sendButton, BorderLayout.EAST)

        panel.add(editorArea, BorderLayout.CENTER)
        panel.preferredSize = Dimension(200, 170)
        return panel
    }

    private fun showHistoryPicker() {
        if (sessions.isEmpty()) return

        val picker = ComboBox(sessions.map { it.title }.toTypedArray())
        picker.selectedIndex = sessions.indexOf(currentSession)

        val actionPanel = JPanel(BorderLayout())
        actionPanel.border = JBUI.Borders.empty(8)
        actionPanel.add(JLabel(MyMessageBundle.message("chat.top.history")), BorderLayout.NORTH)
        actionPanel.add(picker, BorderLayout.CENTER)

        val swapButton = JButton(MyMessageBundle.message("chat.top.switch"))
        swapButton.addActionListener {
            currentSession = sessions[picker.selectedIndex]
            persistSessions()
            refreshSessionView()
            refreshChangedFiles()
            SwingUtilities.getWindowAncestor(actionPanel)?.dispose()
        }
        actionPanel.add(swapButton, BorderLayout.SOUTH)

        com.intellij.openapi.ui.popup.JBPopupFactory.getInstance()
            .createComponentPopupBuilder(actionPanel, picker)
            .setRequestFocus(true)
            .setResizable(false)
            .setMovable(false)
            .createPopup()
            .showInFocusCenter()
    }

    private fun createSession(): ChatSession {
        val sessionUuid = UUID.randomUUID().toString()
        val session = ChatSession(
            id = sessionUuid,
            resumeKey = "cc-$sessionUuid",
            title = MyMessageBundle.message("chat.session.title", sessions.size + 1)
        )
        sessions.add(session)
        return session
    }

    private fun restoreSessions() {
        val restored = sessionState.restoreSessions().map {
            val normalizedId = it.id.ifBlank { UUID.randomUUID().toString() }
            ChatSession(
                id = normalizedId,
                resumeKey = it.resumeKey.ifBlank { "cc-$normalizedId" },
                title = it.title,
                hasStarted = it.hasStarted,
                needsResync = it.needsResync
            )
        }
        if (restored.isEmpty()) {
            currentSession = createSession()
            persistSessions()
            return
        }

        sessions.addAll(restored)
        val selectedId = sessionState.selectedSessionId()
        currentSession = sessions.firstOrNull { it.id == selectedId } ?: sessions.first()
    }

    private fun persistSessions() {
        sessionState.saveSessions(
            sessions = sessions.map {
                ClaudeChatSessionState.SessionMeta(
                    id = it.id,
                    title = it.title,
                    resumeKey = it.resumeKey,
                    hasStarted = it.hasStarted,
                    needsResync = it.needsResync
                )
            },
            selectedSessionId = currentSession.id
        )
    }

    private fun refreshSessionView() {
        sessionTitle.text = currentSession.title
        messagesPanel.removeAll()

        currentSession.messages.forEach { addMessageCard(it) }
        messagesPanel.revalidate()
        messagesPanel.repaint()
        if (currentSession.messages.isNotEmpty()) {
            scrollMessagesToBottom()
        }
    }

    private fun addMessage(role: ChatRole, text: String) {
        val msg = ChatMessage(role = role, text = text, timestamp = LocalDateTime.now())
        currentSession.messages.add(msg)
        addMessageCard(msg)
        messagesPanel.revalidate()
        messagesPanel.repaint()
        scrollMessagesToBottom()
    }

    private fun sendMessage() {
        val prompt = inputArea.text.trim()
        if (prompt.isEmpty()) return
        val snapshotBeforeRun = changeTracker.captureSnapshot()
        val requestPrompt = buildRequestPrompt(prompt)

        addMessage(ChatRole.USER, prompt)
        inputArea.text = ""

        ApplicationManager.getApplication().executeOnPooledThread {
            val result = cliService.ask(
                resumeKey = currentSession.resumeKey,
                prompt = requestPrompt,
                isFirstMessage = !currentSession.hasStarted
            )
            changeTracker.trackChanges(snapshotBeforeRun)
            SwingUtilities.invokeLater {
                if (result.success) {
                    addMessage(ChatRole.ASSISTANT, result.output.ifBlank { "(empty response)" })
                    currentSession.hasStarted = true
                    currentSession.needsResync = false
                    persistSessions()
                } else {
                    addMessage(ChatRole.SYSTEM, "Claude error: ${ClaudeCliService.formatFailure(result)}")
                }
                refreshChangedFiles()
            }
        }
    }

    private fun refreshChangedFiles() {
        val files = changeTracker.pendingFiles()
        currentSession.changedFiles.clear()
        currentSession.changedFiles.addAll(files)
        changedFilesModel.clear()
        currentSession.changedFiles.forEach { changedFilesModel.addElement(it) }
        updateChangedFilesHeader()
    }

    private fun applySelectedChanges() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val appliedCount = changeTracker.applyAll()
            SwingUtilities.invokeLater {
                addMessage(ChatRole.SYSTEM, MyMessageBundle.message("chat.changes.apply.ok", appliedCount))
                refreshChangedFiles()
            }
        }
    }

    private fun discardSelectedChanges() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val discardedCount = changeTracker.discardAll()
            SwingUtilities.invokeLater {
                addMessage(ChatRole.SYSTEM, MyMessageBundle.message("chat.changes.cancel.ok", discardedCount))
                if (discardedCount > 0) {
                    currentSession.needsResync = true
                    persistSessions()
                }
                refreshChangedFiles()
            }
        }
    }

    private fun updateChangedFilesHeader() {
        val fileCount = changedFilesModel.size()
        val baseText = if (toggleChangedFiles.isSelected) {
            MyMessageBundle.message("chat.changes.expanded", fileCount)
        } else {
            MyMessageBundle.message("chat.changes.collapsed", fileCount)
        }
        toggleChangedFiles.text = baseText
    }

    private fun chooseAndInsertAttachments() {
        val descriptor = FileChooserDescriptorFactory.createMultipleFilesNoJarsDescriptor()
        descriptor.title = MyMessageBundle.message("chat.input.attach")

        FileChooser.chooseFiles(descriptor, project, null) { files ->
            val baseDir = project.basePath?.let { LocalFileSystem.getInstance().findFileByPath(it) }
            val tokens = files.map {
                val relativePath = if (baseDir != null) VfsUtilCore.getRelativePath(it, baseDir) else null
                "@${relativePath ?: it.path}"
            }
            if (tokens.isNotEmpty()) {
                val suffix = if (inputArea.text.endsWith(" ") || inputArea.text.isBlank()) "" else " "
                inputArea.text = inputArea.text + suffix + tokens.joinToString(" ") + " "
                inputArea.requestFocusInWindow()
            }
        }
    }

    private fun showChangedFileDiff(relativePath: String) {
        val change = changeTracker.pendingChange(relativePath)
        if (change != null) {
            ChangePreviewDialog(
                project = project,
                path = relativePath,
                change = change,
                onApply = { path, editedAfter ->
                    ApplicationManager.getApplication().executeOnPooledThread {
                        changeTracker.updatePendingAfter(path, editedAfter)
                        changeTracker.applySingle(path)
                        SwingUtilities.invokeLater {
                            addMessage(ChatRole.SYSTEM, "Applied 1 changed file: $path")
                            refreshChangedFiles()
                        }
                    }
                },
                onDiscard = { path ->
                    ApplicationManager.getApplication().executeOnPooledThread {
                        changeTracker.discardSingle(path)
                        SwingUtilities.invokeLater {
                            addMessage(ChatRole.SYSTEM, "Reverted 1 changed file: $path")
                            currentSession.needsResync = true
                            persistSessions()
                            refreshChangedFiles()
                        }
                    }
                }
            ).show()
            return
        }

        val basePath = project.basePath ?: return
        val path = Path.of(basePath, relativePath).toString()
        val file = LocalFileSystem.getInstance().refreshAndFindFileByPath(path) ?: return
        FileEditorManager.getInstance(project).openFile(file, true)
    }

    private fun buildRequestPrompt(userPrompt: String): String {
        if (!currentSession.needsResync) return userPrompt
        return """
            IMPORTANT: Some previously suggested file edits were discarded in the IDE and are NOT present on disk.
            Before editing, re-read the target files and base your edits on the current file contents only.

            User request:
            $userPrompt
        """.trimIndent()
    }

    override fun removeNotify() {
        super.removeNotify()
    }

    private fun addMessageCard(message: ChatMessage) {
        val roleText = when (message.role) {
            ChatRole.USER -> "You"
            ChatRole.ASSISTANT -> "Claude"
            ChatRole.SYSTEM -> "System"
        }

        val card = JPanel(BorderLayout())
        card.border = JBUI.Borders.empty(6)
        card.background = ThemeColors.roleBackground(message.role)

        val header = JLabel("[$roleText ${DateTimeFormatter.ofPattern("HH:mm:ss").format(message.timestamp)}]")
        header.border = JBUI.Borders.emptyBottom(4)
        card.add(header, BorderLayout.NORTH)

        card.add(createAdaptiveMessageBody(message.text), BorderLayout.CENTER)
        card.revalidate()
        val pref = card.preferredSize
        // Keep each bubble at content height; do not let BoxLayout stretch one message to full viewport.
        card.maximumSize = Dimension(Int.MAX_VALUE, pref.height)
        card.alignmentX = LEFT_ALIGNMENT

        val wrapper = JPanel(BorderLayout())
        wrapper.isOpaque = false
        wrapper.alignmentX = LEFT_ALIGNMENT
        wrapper.add(card, BorderLayout.NORTH)
        wrapper.maximumSize = Dimension(Int.MAX_VALUE, pref.height)

        messagesPanel.add(wrapper)
    }

    private fun scrollMessagesToBottom() {
        SwingUtilities.invokeLater {
            val bar = messagesScrollPane.verticalScrollBar
            bar.value = bar.maximum
        }
    }

    private fun createAdaptiveMessageBody(markdown: String): JComponent {
        val forcePlain = ClaudeCodeSettingsState.getInstance().forcePlainTextRender
        val width = (messagesScrollPane.viewport.width - 40).coerceAtLeast(260)
        val textColorHex = ThemeColors.toHex(UIUtil.getLabelForeground())
        val uiFont = UIUtil.getLabelFont()
        val html = if (forcePlain) {
            null
        } else {
            IdeaMarkdownRenderer.renderForSwing(
                markdown = markdown,
                textColorHex = textColorHex,
                linkColorHex = ThemeColors.toHex(ThemeColors.link()),
                uiFont = uiFont
            )
        }

        if (html != null) {
            return try {
                val pane = JEditorPane("text/html", html)
                pane.font = uiFont
                pane.isEditable = false
                pane.isOpaque = false
                pane.border = JBUI.Borders.empty(2)
                pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true)
                pane.setSize(width, Int.MAX_VALUE)
                val preferred = pane.preferredSize
                if (preferred.height <= 0) {
                    plainTextBody(markdown, width)
                } else {
                    pane.preferredSize = Dimension(width, preferred.height)
                    pane.maximumSize = Dimension(Int.MAX_VALUE, preferred.height)
                    pane
                }
            } catch (_: Throwable) {
                plainTextBody(markdown, width)
            }
        }

        return plainTextBody(markdown, width)
    }

    private fun plainTextBody(markdown: String, width: Int): JComponent {
        return JBTextArea(markdown).apply {
            isEditable = false
            isOpaque = false
            lineWrap = true
            wrapStyleWord = true
            font = UIUtil.getLabelFont()
            border = JBUI.Borders.empty(2)
            setSize(width, Int.MAX_VALUE)
            val preferred = preferredSize
            preferredSize = Dimension(width, preferred.height)
            maximumSize = Dimension(Int.MAX_VALUE, preferred.height)
        }
    }
}

private enum class ChatRole {
    USER,
    ASSISTANT,
    SYSTEM
}

private data class ChatMessage(
    val role: ChatRole,
    val text: String,
    val timestamp: LocalDateTime
)

private data class ChatSession(
    val id: String,
    val resumeKey: String,
    val title: String,
    val messages: MutableList<ChatMessage> = mutableListOf(),
    val changedFiles: MutableList<String> = mutableListOf(),
    var hasStarted: Boolean = false,
    var needsResync: Boolean = false
)

private object IdeaMarkdownRenderer {
    private val log = Logger.getInstance(IdeaMarkdownRenderer::class.java)
    private val fencedCodePattern = Regex("(?is)<pre>\\s*<code(?: class=\"language-([^\"]+)\")?>(.*?)</code>\\s*</pre>")
    private val inlineCodePattern = Regex("(?is)<code>(.*?)</code>")

    fun renderForSwing(markdown: String, textColorHex: String, linkColorHex: String, uiFont: java.awt.Font): String? {
        return try {
            val flavour = GFMFlavourDescriptor()
            val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(markdown)
            val generated = HtmlGenerator(markdown, tree, flavour).generateHtml()
            log.debug("Markdown rendered successfully with Swing-safe IntelliJ markdown engine (length=${markdown.length})")
            val fragment = extractHtmlBody(generated)
            val styledFragment = styleCodeMarkup(fragment, uiFont)
            wrapForSwing(styledFragment, textColorHex, linkColorHex, uiFont)
        } catch (t: Throwable) {
            log.debug("Markdown render failed, fallback to plain text: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    private fun wrapForSwing(fragment: String, textColorHex: String, linkColorHex: String, uiFont: java.awt.Font): String {
        val borderHex = ThemeColors.toHex(ThemeColors.border())
        val fontFamily = cssFontFamily(uiFont)
        val bodyFontSizePx = uiFont.size.coerceAtLeast(11)
        val normalizedFragment = fragment
            .replace("<a ", "<a style='color:$linkColorHex;text-decoration:none;' ")

        return """
            <html>
            <head>
            <style>
                body {
                    margin: 0;
                    padding: 0;
                    color: $textColorHex;
                    font-family: $fontFamily;
                    font-size: ${bodyFontSizePx}px;
                }
                p, ul, ol, pre, blockquote {
                    margin-top: 0;
                }
                blockquote {
                    border-left: 3px solid $borderHex;
                    margin-left: 0;
                    padding-left: 8px;
                }
                a {
                    color: $linkColorHex;
                    text-decoration: none;
                }
            </style>
            </head>
            <body>
                <div>$normalizedFragment</div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun styleCodeMarkup(fragment: String, uiFont: java.awt.Font): String {
        val blockBackgroundHex = ThemeColors.toHex(ThemeColors.codeBlockBackground())
        val blockHeaderBackgroundHex = ThemeColors.toHex(ThemeColors.codeBlockHeaderBackground())
        val inlineBackgroundHex = ThemeColors.toHex(ThemeColors.inlineCodeBackground())
        val borderHex = ThemeColors.toHex(ThemeColors.border())
        val codeTextHex = ThemeColors.toHex(ThemeColors.codeForeground())
        val mutedTextHex = ThemeColors.toHex(ThemeColors.mutedText())
        val fontFamily = cssFontFamily(uiFont)
        val bodyFontSizePx = uiFont.size.coerceAtLeast(11)
        val codeFontSizePx = (bodyFontSizePx - 1).coerceAtLeast(10)
        val codeHeaderFontSizePx = (bodyFontSizePx - 2).coerceAtLeast(9)

        val fencedStyled = fencedCodePattern.replace(fragment) { match ->
            val language = match.groupValues.getOrNull(1).orEmpty().trim()
            val codeContent = match.groupValues.getOrNull(2).orEmpty()
            val languageHeader = if (language.isBlank()) {
                ""
            } else {
                """
                <tr>
                    <td style='padding:4px 10px;background-color:$blockHeaderBackgroundHex;border-bottom:1px solid $borderHex;color:$mutedTextHex;font-family:$fontFamily;font-size:${codeHeaderFontSizePx}px;'><b>${formatLanguageLabel(language)}</b></td>
                </tr>
                """.trimIndent()
            }

            """
            <table width='100%' cellspacing='0' cellpadding='0' style='margin-top:6px;margin-bottom:10px;border:1px solid $borderHex;background-color:$blockBackgroundHex;'>
                $languageHeader
                <tr>
                    <td style='padding:10px 12px;'>
                        <pre style='margin:0;color:$codeTextHex;font-family:$fontFamily;font-size:${codeFontSizePx}px;line-height:1.45;'>$codeContent</pre>
                    </td>
                </tr>
            </table>
            """.trimIndent()
        }

        return inlineCodePattern.replace(fencedStyled) { match ->
            val content = match.groupValues.getOrNull(1).orEmpty()
            "<code style='background-color:$inlineBackgroundHex;border:1px solid $borderHex;color:$codeTextHex;font-family:$fontFamily;font-size:${codeFontSizePx}px;padding:2px 4px;'>$content</code>"
        }
    }

    private fun cssFontFamily(font: java.awt.Font): String {
        return "'${font.family.replace("'", "\\'")}'"
    }

    private fun formatLanguageLabel(language: String): String {
        return language
            .replace('-', ' ')
            .replace('_', ' ')
            .uppercase()
    }

    private fun extractHtmlBody(htmlOrFragment: String): String {
        val bodyMatch = Regex("(?is)<body[^>]*>(.*)</body>").find(htmlOrFragment)
        if (bodyMatch != null) {
            return bodyMatch.groupValues[1]
        }

        return htmlOrFragment
            .replace(Regex("(?is)</?html[^>]*>"), "")
            .trim()
    }
}

private object ThemeColors {
    fun border(): Color = JBColor.border()

    fun link(): Color = JBColor.namedColor("Link.Foreground", JBColor(0x2D76CC, 0x589DF6))

    fun mutedText(): Color {
        val base = UIUtil.getLabelForeground()
        return if (ColorUtil.isDark(UIUtil.getPanelBackground())) ColorUtil.shift(base, 0.88) else ColorUtil.shift(base, 1.08)
    }

    fun codeForeground(): Color {
        return UIUtil.getLabelForeground()
    }

    fun codeBlockBackground(): Color {
        val panel = UIUtil.getPanelBackground()
        return if (ColorUtil.isDark(panel)) ColorUtil.shift(panel, 1.15) else ColorUtil.shift(panel, 0.96)
    }

    fun codeBlockHeaderBackground(): Color {
        val base = codeBlockBackground()
        return if (ColorUtil.isDark(base)) ColorUtil.shift(base, 1.08) else ColorUtil.shift(base, 0.98)
    }

    fun inlineCodeBackground(): Color {
        val panel = UIUtil.getPanelBackground()
        return if (ColorUtil.isDark(panel)) ColorUtil.shift(panel, 1.10) else ColorUtil.shift(panel, 0.94)
    }

    fun roleBackground(role: ChatRole): Color {
        val base = UIUtil.getPanelBackground()
        return when (role) {
            ChatRole.USER -> if (ColorUtil.isDark(base)) ColorUtil.shift(base, 1.12) else ColorUtil.shift(base, 0.95)
            ChatRole.ASSISTANT -> if (ColorUtil.isDark(base)) ColorUtil.shift(base, 1.06) else ColorUtil.shift(base, 0.98)
            ChatRole.SYSTEM -> if (ColorUtil.isDark(base)) ColorUtil.shift(base, 1.18) else ColorUtil.shift(base, 0.93)
        }
    }

    fun toHex(color: Color): String {
        return String.format("#%02x%02x%02x", color.red, color.green, color.blue)
    }
}

