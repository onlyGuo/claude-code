package ink.icoding.idea.claudecode

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.Disposable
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
import com.intellij.ui.components.JBLabel
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBase
import com.intellij.ui.jcef.JBCefJSQuery
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLoadHandlerAdapter
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.MarkdownParser
import java.awt.BorderLayout
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities

class MyToolWindowFactory : ToolWindowFactory {
    override fun shouldBeAvailable(project: Project) = true

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = ClaudeCodeToolWindowPanel(project)
        val content = toolWindow.contentManager.factory.createContent(panel, null, false)
        content.setDisposer(panel)
        toolWindow.contentManager.addContent(content)
    }
}

private class ClaudeCodeToolWindowPanel(private val project: Project) : JPanel(BorderLayout()), Disposable {
    private val log = Logger.getInstance(ClaudeCodeToolWindowPanel::class.java)
    private val cliService = ClaudeCliService.getInstance(project)
    private val changeTracker = ClaudeChangeTrackerService.getInstance(project)
    private val sessionState = ClaudeChatSessionState.getInstance(project)
    private val settingsState = ClaudeCodeSettingsState.getInstance()
    private val objectMapper = jacksonObjectMapper()
    private val sessions = mutableListOf<ChatSession>()
    private lateinit var currentSession: ChatSession

    private var changedFilesExpanded = false
    private var isBusy = false
    private var pageLoaded = false

    private var browser: JBCefBrowser? = null
    private var bridgeQuery: JBCefJSQuery? = null

    init {
        border = JBUI.Borders.empty()
        restoreSessions()

        if (!JBCefApp.isSupported()) {
            add(buildUnsupportedPanel(), BorderLayout.CENTER)
        } else {
            recreateBrowser()
        }
    }

    private fun buildUnsupportedPanel(): JPanel {
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.empty(12)
            add(JBLabel("JCEF is not available in the current environment."), BorderLayout.CENTER)
        }
    }

    private fun installBridge(query: JBCefJSQuery) {
        query.addHandler { request ->
            try {
                val payload = objectMapper.readTree(request)
                handleBridgeRequest(payload)
                JBCefJSQuery.Response("ok")
            } catch (t: Throwable) {
                log.warn("Failed to handle JCEF bridge request: $request", t)
                JBCefJSQuery.Response("", 1, t.message ?: "Bridge error")
            }
        }
    }

    private fun installLoadHandler(browser: JBCefBrowser) {
        browser.jbCefClient.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadEnd(cefBrowser: CefBrowser?, frame: CefFrame?, httpStatusCode: Int) {
                if (frame != null && !frame.isMain) return
                SwingUtilities.invokeLater {
                    pageLoaded = true
                    pushStateToUi()
                    focusComposer()
                }
            }
        }, browser.cefBrowser)
    }

    private fun recreateBrowser() {
        if (!JBCefApp.isSupported()) return

        val oldBrowser = browser
        val oldQuery = bridgeQuery

        if (oldBrowser != null) {
            remove(oldBrowser.component)
        }

        oldQuery?.dispose()
        oldBrowser?.dispose()

        val newBrowser = JBCefBrowser()
        newBrowser.setOpenLinksInExternalBrowser(true)
        val newQuery = JBCefJSQuery.create(newBrowser as JBCefBrowserBase)

        browser = newBrowser
        bridgeQuery = newQuery
        pageLoaded = false

        add(newBrowser.component, BorderLayout.CENTER)
        installBridge(newQuery)
        installLoadHandler(newBrowser)
        newBrowser.loadHTML(buildInitialPageHtml(newQuery), "https://claude-code-gui.local/")
        revalidate()
        repaint()
    }

    private fun restoreBrowserInteractivity() {
        val currentBrowser = browser ?: return
        if (!pageLoaded) return
        currentBrowser.component.requestFocusInWindow()
        currentBrowser.cefBrowser.setFocus(true)
        pushStateToUi()
        focusComposer()
    }

    private fun handleBridgeRequest(payload: JsonNode) {
        when (payload.path("action").asText()) {
            "ready" -> SwingUtilities.invokeLater {
                pageLoaded = true
                pushStateToUi()
                focusComposer()
            }
            "sendMessage" -> SwingUtilities.invokeLater {
                sendMessageFromUi(payload.path("prompt").asText())
            }
            "newSession" -> SwingUtilities.invokeLater {
                currentSession = createSession()
                persistSessions()
                setComposerText("")
                pushStateToUi()
            }
            "switchSession" -> SwingUtilities.invokeLater {
                switchSession(payload.path("sessionId").asText())
            }
            "openHistory" -> SwingUtilities.invokeLater {
                showHistoryPicker()
            }
            "attachFiles" -> SwingUtilities.invokeLater {
                chooseAndInsertAttachments(payload.path("currentText").asText())
            }
            "toggleForcePlainText" -> SwingUtilities.invokeLater {
                settingsState.forcePlainTextRender = payload.path("selected").asBoolean(false)
                pushStateToUi()
            }
            "toggleChangedFiles" -> SwingUtilities.invokeLater {
                changedFilesExpanded = payload.path("selected").asBoolean(false)
                pushStateToUi()
            }
            "applyAll" -> applyAllChanges()
            "discardAll" -> discardAllChanges()
            "openChangedFile" -> SwingUtilities.invokeLater {
                val path = payload.path("path").asText()
                if (path.isNotBlank()) {
                    showChangedFileDiff(path)
                }
            }
        }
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

    private fun addMessage(role: ChatRole, text: String) {
        currentSession.messages.add(ChatMessage(role = role, text = text, timestamp = LocalDateTime.now()))
        pushStateToUi()
    }

    private fun sendMessageFromUi(prompt: String) {
        val normalizedPrompt = prompt.trim()
        if (normalizedPrompt.isEmpty() || isBusy) return

        val snapshotBeforeRun = changeTracker.captureSnapshot()
        val requestPrompt = buildRequestPrompt(normalizedPrompt)
        addMessage(ChatRole.USER, normalizedPrompt)
        setComposerText("")
        isBusy = true
        pushStateToUi()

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
                isBusy = false
                refreshChangedFiles()
                focusComposer()
            }
        }
    }

    private fun refreshChangedFiles() {
        currentSession.changedFiles.clear()
        currentSession.changedFiles.addAll(changeTracker.pendingFiles())
        pushStateToUi()
    }

    private fun applyAllChanges() {
        if (isBusy) return
        isBusy = true
        pushStateToUi()
        ApplicationManager.getApplication().executeOnPooledThread {
            val appliedCount = changeTracker.applyAll()
            SwingUtilities.invokeLater {
                addMessage(ChatRole.SYSTEM, MyMessageBundle.message("chat.changes.apply.ok", appliedCount))
                isBusy = false
                refreshChangedFiles()
            }
        }
    }

    private fun discardAllChanges() {
        if (isBusy) return
        isBusy = true
        pushStateToUi()
        ApplicationManager.getApplication().executeOnPooledThread {
            val discardedCount = changeTracker.discardAll()
            SwingUtilities.invokeLater {
                addMessage(ChatRole.SYSTEM, MyMessageBundle.message("chat.changes.cancel.ok", discardedCount))
                if (discardedCount > 0) {
                    currentSession.needsResync = true
                    persistSessions()
                }
                isBusy = false
                refreshChangedFiles()
            }
        }
    }

    private fun showHistoryPicker() {
        if (sessions.isEmpty()) return

        val picker = ComboBox(sessions.map { it.title }.toTypedArray())
        picker.selectedIndex = sessions.indexOf(currentSession)

        val actionPanel = JPanel(BorderLayout())
        actionPanel.border = JBUI.Borders.empty(8)
        actionPanel.add(JLabel(MyMessageBundle.message("chat.top.history")), BorderLayout.NORTH)
        actionPanel.add(picker, BorderLayout.CENTER)

        val swapButton = JLabel(MyMessageBundle.message("chat.top.switch")).let { label ->
            javax.swing.JButton(label.text)
        }
        swapButton.addActionListener {
            currentSession = sessions[picker.selectedIndex]
            persistSessions()
            setComposerText("")
            pushStateToUi()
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

    private fun switchSession(sessionId: String) {
        val targetSession = sessions.firstOrNull { it.id == sessionId } ?: return
        if (targetSession.id == currentSession.id) return
        currentSession = targetSession
        persistSessions()
        setComposerText("")
        pushStateToUi()
        focusComposer()
    }

    private fun chooseAndInsertAttachments(currentText: String) {
        val descriptor = FileChooserDescriptorFactory.createMultipleFilesNoJarsDescriptor()
        descriptor.title = MyMessageBundle.message("chat.input.attach")

        FileChooser.chooseFiles(descriptor, project, null) { files ->
            val baseDir = project.basePath?.let { LocalFileSystem.getInstance().findFileByPath(it) }
            val tokens = files.map {
                val relativePath = if (baseDir != null) VfsUtilCore.getRelativePath(it, baseDir) else null
                "@${relativePath ?: it.path}"
            }
            if (tokens.isNotEmpty()) {
                val suffix = if (currentText.endsWith(" ") || currentText.isBlank()) "" else " "
                setComposerText(currentText + suffix + tokens.joinToString(" ") + " ")
                focusComposer()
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

    private fun pushStateToUi() {
        if (!pageLoaded || browser == null) return
        val state = ToolWindowState(
            sessionTitle = currentSession.title,
            sessions = sessions.map { session ->
                ToolWindowSessionSummary(
                    id = session.id,
                    title = session.title,
                    active = session.id == currentSession.id
                )
            },
            messages = currentSession.messages.map { message ->
                ToolWindowMessage(
                    role = message.role.name.lowercase(),
                    roleLabel = message.role.displayName(),
                    timestamp = DateTimeFormatter.ofPattern("HH:mm:ss").format(message.timestamp),
                    html = IdeaMarkdownRenderer.renderForJcef(message.text, settingsState.forcePlainTextRender)
                )
            },
            changedFiles = currentSession.changedFiles.map { path ->
                val change = changeTracker.pendingChange(path)
                ToolWindowChangedFile(
                    path = path,
                    status = when {
                        change?.isNewFile == true -> "A"
                        change?.isDeletedFile == true -> "D"
                        else -> "M"
                    }
                )
            },
            changedFilesExpanded = changedFilesExpanded,
            changedFilesHeader = MyMessageBundle.message("chat.changes.summary", currentSession.changedFiles.size),
            forcePlainText = settingsState.forcePlainTextRender,
            busy = isBusy
        )
        executeJavaScript("window.app && window.app.receiveState(${objectMapper.writeValueAsString(state)});")
    }

    private fun setComposerText(text: String) {
        if (!pageLoaded || browser == null) return
        executeJavaScript("window.app && window.app.setComposerText(${objectMapper.writeValueAsString(text)});")
    }

    private fun focusComposer() {
        if (!pageLoaded || browser == null) return
        executeJavaScript("window.app && window.app.focusComposer();")
    }

    private fun executeJavaScript(script: String) {
        val currentBrowser = browser ?: return
        currentBrowser.cefBrowser.executeJavaScript(script, currentBrowser.cefBrowser.url ?: "about:blank", 0)
    }

    private fun buildInitialPageHtml(query: JBCefJSQuery): String {
        val indexHtml = readResource("/web/toolwindow/index.html")
        val styles = readResource("/web/toolwindow/styles.css")
        val script = readResource("/web/toolwindow/app.js")
            .replace("{{BRIDGE_CALL}}", query.inject("JSON.stringify(payload)"))
        return indexHtml
            .replace("{{THEME_MODE}}", currentThemeMode())
            .replace("{{INLINE_STYLE_TAG}}", "<style>\n$styles\n</style>")
            .replace("{{INLINE_JS}}", script)
    }

    private fun currentThemeMode(): String = if (ColorUtil.isDark(UIUtil.getPanelBackground())) "dark" else "light"

    private fun readResource(path: String): String {
        return javaClass.getResourceAsStream(path)?.use { input ->
            input.readBytes().toString(StandardCharsets.UTF_8)
        } ?: error("Missing resource: $path")
    }

    override fun addNotify() {
        super.addNotify()
        if (!JBCefApp.isSupported()) return
        SwingUtilities.invokeLater {
            restoreBrowserInteractivity()
        }
    }

    override fun dispose() {
        pageLoaded = false
        bridgeQuery?.dispose()
        bridgeQuery = null
        browser?.dispose()
        browser = null
    }
}

private enum class ChatRole {
    USER,
    ASSISTANT,
    SYSTEM;

    fun displayName(): String = when (this) {
        USER -> "You"
        ASSISTANT -> "Claude"
        SYSTEM -> "System"
    }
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

private data class ToolWindowState(
    val sessionTitle: String,
    val sessions: List<ToolWindowSessionSummary>,
    val messages: List<ToolWindowMessage>,
    val changedFiles: List<ToolWindowChangedFile>,
    val changedFilesExpanded: Boolean,
    val changedFilesHeader: String,
    val forcePlainText: Boolean,
    val busy: Boolean
)

private data class ToolWindowSessionSummary(
    val id: String,
    val title: String,
    val active: Boolean
)

private data class ToolWindowChangedFile(
    val path: String,
    val status: String
)

private data class ToolWindowMessage(
    val role: String,
    val roleLabel: String,
    val timestamp: String,
    val html: String
)

private object IdeaMarkdownRenderer {
    private val log = Logger.getInstance(IdeaMarkdownRenderer::class.java)
    private val fencedCodePattern = Regex("(?is)<pre>\\s*<code(?: class=\"language-([^\"]+)\")?>(.*?)</code>\\s*</pre>")
    private val inlineCodePattern = Regex("(?is)<code>(.*?)</code>")

    fun renderForJcef(markdown: String, forcePlainText: Boolean): String {
        if (forcePlainText) {
            return escapePlainText(markdown)
        }

        return try {
            val flavour = GFMFlavourDescriptor()
            val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(markdown)
            val generated = HtmlGenerator(markdown, tree, flavour).generateHtml()
            styleCodeMarkup(extractHtmlBody(generated))
        } catch (t: Throwable) {
            log.debug("Markdown render failed, fallback to plain text: ${t.javaClass.simpleName}: ${t.message}")
            escapePlainText(markdown)
        }
    }

    private fun styleCodeMarkup(fragment: String): String {
        val fencedStyled = fencedCodePattern.replace(fragment) { match ->
            val language = match.groupValues.getOrNull(1).orEmpty().trim()
            val codeContent = match.groupValues.getOrNull(2).orEmpty()
            val languageHeader = if (language.isBlank()) {
                ""
            } else {
                "<div class=\"cc-code-header\">${formatLanguageLabel(language)}</div>"
            }
            """
            <div class="cc-code-block">
                $languageHeader
                <pre class="cc-code-pre">$codeContent</pre>
            </div>
            """.trimIndent()
        }

        return inlineCodePattern.replace(fencedStyled) { match ->
            val content = match.groupValues.getOrNull(1).orEmpty()
            "<code class=\"cc-inline-code\">$content</code>"
        }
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

    private fun escapePlainText(text: String): String {
        return buildString(text.length) {
            text.forEach { ch ->
                append(
                    when (ch) {
                        '&' -> "&amp;"
                        '<' -> "&lt;"
                        '>' -> "&gt;"
                        '"' -> "&quot;"
                        '\'' -> "&#39;"
                        '\n' -> "<br/>"
                        else -> ch
                    }
                )
            }
        }
    }
}

