package ink.icoding.idea.claudecode

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.ui.TextBrowseFolderListener
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

class ClaudeCodeSettingsConfigurable : SearchableConfigurable {
    private var panel: JPanel? = null
    private var executablePathField: TextFieldWithBrowseButton? = null
    private var configPathField: TextFieldWithBrowseButton? = null
    private var baseUrlField: JBTextField? = null
    private var authTokenField: JBTextField? = null
    private var defaultOpusModelField: JBTextField? = null
    private var defaultSonnetModelField: JBTextField? = null
    private var defaultHaikuModelField: JBTextField? = null
    private var allowListArea: JBTextArea? = null
    private var denyListArea: JBTextArea? = null
    private var alwaysThinkingCheckbox: JBCheckBox? = null
    private var enabledPluginsArea: JBTextArea? = null
    private var statusLabel: JBLabel? = null
    private var isUpdatingUi = false

    override fun getId(): String = "ink.icoding.idea.claudecode.settings"

    override fun getDisplayName(): String = MyMessageBundle.message("settings.display.name")

    override fun createComponent(): JComponent {
        val executableField = TextFieldWithBrowseButton()
        val executableDescriptor = FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor().apply {
            title = MyMessageBundle.message("settings.executable.path.browse.title")
            description = MyMessageBundle.message("settings.executable.path.browse.description")
        }
        executableField.addBrowseFolderListener(TextBrowseFolderListener(executableDescriptor, null))

        val pathField = TextFieldWithBrowseButton()
        val descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor("json").apply {
            title = MyMessageBundle.message("settings.config.path.browse.title")
            description = MyMessageBundle.message("settings.config.path.browse.description")
        }
        pathField.addBrowseFolderListener(TextBrowseFolderListener(descriptor, null))

        executablePathField = executableField
        configPathField = pathField
        baseUrlField = JBTextField()
        authTokenField = JBTextField()
        defaultOpusModelField = JBTextField()
        defaultSonnetModelField = JBTextField()
        defaultHaikuModelField = JBTextField()
        allowListArea = createTextArea()
        denyListArea = createTextArea()
        enabledPluginsArea = createTextArea()
        alwaysThinkingCheckbox = JBCheckBox(MyMessageBundle.message("settings.json.always.thinking"))
        statusLabel = JBLabel(MyMessageBundle.message("settings.json.status.idle"))

        installAutoSync()

        panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(MyMessageBundle.message("settings.executable.path.label"), executableField, 1, false)
            .addComponent(JBLabel(MyMessageBundle.message("settings.executable.path.comment")))
            .addLabeledComponent(MyMessageBundle.message("settings.config.path.label"), pathField, 1, false)
            .addComponent(JBLabel(MyMessageBundle.message("settings.config.path.comment")))
            .addSeparator()
            .addLabeledComponent(MyMessageBundle.message("settings.json.base.url"), baseUrlField!!, 1, false)
            .addLabeledComponent(MyMessageBundle.message("settings.json.auth.token"), authTokenField!!, 1, false)
            .addComponent(createHelperText(MyMessageBundle.message("settings.json.auth.token.hint")))
            .addLabeledComponent(MyMessageBundle.message("settings.json.model.opus"), defaultOpusModelField!!, 1, false)
            .addLabeledComponent(MyMessageBundle.message("settings.json.model.sonnet"), defaultSonnetModelField!!, 1, false)
            .addLabeledComponent(MyMessageBundle.message("settings.json.model.haiku"), defaultHaikuModelField!!, 1, false)
            .addComponent(alwaysThinkingCheckbox!!)
            .addLabeledComponent(MyMessageBundle.message("settings.json.permissions.allow"), wrapInScroll(allowListArea!!), 1, false)
            .addComponent(JBLabel(MyMessageBundle.message("settings.json.permissions.comment")))
            .addLabeledComponent(MyMessageBundle.message("settings.json.permissions.deny"), wrapInScroll(denyListArea!!), 1, false)
            .addLabeledComponent(MyMessageBundle.message("settings.json.enabled.plugins"), wrapInScroll(enabledPluginsArea!!), 1, false)
            .addComponent(JBLabel(MyMessageBundle.message("settings.json.enabled.plugins.comment")))
            .addComponent(statusLabel!!)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        reset()
        return panel as JPanel
    }

    override fun isModified(): Boolean = false

    override fun apply() {
        syncPathToState()
        saveExternalSettings()
    }

    override fun reset() {
        isUpdatingUi = true
        try {
            executablePathField?.text = ClaudeCodeSettingsState.getInstance().executablePath
            configPathField?.text = ClaudeCodeSettingsState.getInstance().configFilePath
            loadExternalSettingsIntoUi()
            updateStatus(MyMessageBundle.message("settings.json.status.loaded"))
        } finally {
            isUpdatingUi = false
        }
    }

    override fun getPreferredFocusedComponent(): JComponent? = configPathField?.textField

    override fun disposeUIResources() {
        panel = null
        executablePathField = null
        configPathField = null
        baseUrlField = null
        authTokenField = null
        defaultOpusModelField = null
        defaultSonnetModelField = null
        defaultHaikuModelField = null
        allowListArea = null
        denyListArea = null
        alwaysThinkingCheckbox = null
        enabledPluginsArea = null
        statusLabel = null
    }

    private fun installAutoSync() {
        executablePathField?.textField?.document?.addDocumentListener(documentListener {
            if (isUpdatingUi) return@documentListener
            syncExecutablePathToState()
        })

        configPathField?.textField?.document?.addDocumentListener(documentListener {
            if (isUpdatingUi) return@documentListener
            syncPathToState()
            loadExternalSettingsIntoUi()
        })

        listOfNotNull(
            baseUrlField,
            authTokenField,
            defaultOpusModelField,
            defaultSonnetModelField,
            defaultHaikuModelField,
            allowListArea,
            denyListArea,
            enabledPluginsArea
        ).forEach { component ->
            component.document.addDocumentListener(documentListener {
                if (!isUpdatingUi) {
                    saveExternalSettings()
                }
            })
        }

        alwaysThinkingCheckbox?.addActionListener {
            if (!isUpdatingUi) {
                saveExternalSettings()
            }
        }
    }

    private fun syncExecutablePathToState() {
        val normalizedPath = ClaudeCodeSettingsState.normalizeExecutablePath(executablePathField?.text)
        ClaudeCodeSettingsState.getInstance().executablePath = normalizedPath
        if (executablePathField?.text != normalizedPath) {
            isUpdatingUi = true
            try {
                executablePathField?.text = normalizedPath
            } finally {
                isUpdatingUi = false
            }
        }
    }

    private fun syncPathToState() {
        val normalizedPath = ClaudeCodeSettingsState.normalizeToAbsolutePath(configPathField?.text)
        ClaudeCodeSettingsState.getInstance().configFilePath = normalizedPath
        if (configPathField?.text != normalizedPath) {
            isUpdatingUi = true
            try {
                configPathField?.text = normalizedPath
            } finally {
                isUpdatingUi = false
            }
        }
    }

    private fun loadExternalSettingsIntoUi() {
        val settingsState = ClaudeCodeSettingsState.getInstance()
        val externalSettings = settingsState.loadExternalSettings()
        isUpdatingUi = true
        try {
            baseUrlField?.text = externalSettings.env.ANTHROPIC_BASE_URL
            authTokenField?.text = externalSettings.env.ANTHROPIC_AUTH_TOKEN
            defaultOpusModelField?.text = externalSettings.env.ANTHROPIC_DEFAULT_OPUS_MODEL.ifBlank {
                externalSettings.env.ANTHROPIC_MODEL
            }
            defaultSonnetModelField?.text = externalSettings.env.ANTHROPIC_DEFAULT_SONNET_MODEL.ifBlank {
                externalSettings.env.ANTHROPIC_MODEL
            }
            defaultHaikuModelField?.text = externalSettings.env.ANTHROPIC_DEFAULT_HAIKU_MODEL.ifBlank {
                externalSettings.env.ANTHROPIC_SMALL_FAST_MODEL
            }
            allowListArea?.text = externalSettings.permissions.allow.joinToString("\n")
            denyListArea?.text = externalSettings.permissions.deny.joinToString("\n")
            alwaysThinkingCheckbox?.isSelected = externalSettings.alwaysThinkingEnabled
            enabledPluginsArea?.text = externalSettings.enabledPlugins.entries.joinToString("\n") { "${it.key}=${it.value}" }
        } finally {
            isUpdatingUi = false
        }
    }

    private fun saveExternalSettings() {
        val settingsState = ClaudeCodeSettingsState.getInstance()
        val settings = ClaudeCodeSettingsState.ExternalSettings(
            env = ClaudeCodeSettingsState.EnvSettings(
                ANTHROPIC_BASE_URL = baseUrlField?.text.orEmpty().trim(),
                ANTHROPIC_AUTH_TOKEN = authTokenField?.text.orEmpty().trim(),
                ANTHROPIC_DEFAULT_OPUS_MODEL = defaultOpusModelField?.text.orEmpty().trim(),
                ANTHROPIC_DEFAULT_SONNET_MODEL = defaultSonnetModelField?.text.orEmpty().trim(),
                ANTHROPIC_DEFAULT_HAIKU_MODEL = defaultHaikuModelField?.text.orEmpty().trim()
            ),
            permissions = ClaudeCodeSettingsState.PermissionsSettings(
                allow = linesFrom(allowListArea),
                deny = linesFrom(denyListArea)
            ),
            alwaysThinkingEnabled = alwaysThinkingCheckbox?.isSelected == true,
            enabledPlugins = pluginMapFrom(enabledPluginsArea)
        )

        runCatching {
            settingsState.saveExternalSettings(settings)
        }.onSuccess {
            updateStatus(MyMessageBundle.message("settings.json.status.saved"))
        }.onFailure {
            updateStatus(MyMessageBundle.message("settings.json.status.error", it.message ?: "unknown error"))
        }
    }

    private fun linesFrom(textArea: JBTextArea?): MutableList<String> {
        return textArea?.text
            .orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toMutableList()
    }

    private fun pluginMapFrom(textArea: JBTextArea?): MutableMap<String, Boolean> {
        val result = linkedMapOf<String, Boolean>()
        textArea?.text.orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { line ->
                val parts = line.split('=', limit = 2)
                val key = parts[0].trim()
                if (key.isBlank()) return@forEach
                val value = parts.getOrNull(1)?.trim()?.equals("true", ignoreCase = true) ?: true
                result[key] = value
            }
        return result
    }

    private fun updateStatus(message: String) {
        statusLabel?.text = message
    }

    private fun createTextArea(): JBTextArea {
        return JBTextArea(4, 40).apply {
            lineWrap = true
            wrapStyleWord = true
        }
    }

    private fun wrapInScroll(component: JComponent): JComponent {
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyTop(2)
            add(JScrollPane(component), BorderLayout.CENTER)
        }
    }

    private fun createHelperText(text: String): JComponent {
        val helperPane = JEditorPane("text/html", text).apply {
            isEditable = false
            isOpaque = false
            putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true)
            font = UIUtil.getLabelFont().deriveFont((UIUtil.getLabelFont().size2D - 1f).coerceAtLeast(11f))
            foreground = UIUtil.getContextHelpForeground()
            border = BorderFactory.createEmptyBorder()
        }

        return JPanel(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.emptyBottom(6)
            add(helperPane, BorderLayout.CENTER)
        }
    }

    private fun documentListener(onChange: () -> Unit): DocumentListener {
        return object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) = onChange()
            override fun removeUpdate(e: DocumentEvent?) = onChange()
            override fun changedUpdate(e: DocumentEvent?) = onChange()
        }
    }
}
