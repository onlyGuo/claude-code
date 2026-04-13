package ink.icoding.idea.claudecode

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

@Service(Service.Level.APP)
@State(name = "ClaudeCodeSettingsState", storages = [Storage("claudeCodeSettings.xml")])
class ClaudeCodeSettingsState : PersistentStateComponent<ClaudeCodeSettingsState.Data> {
    data class Data(
        var configFilePath: String = defaultConfigFilePath(),
        var forcePlainTextRender: Boolean = false
    )

    private var data = Data()

    override fun getState(): Data = data

    override fun loadState(state: Data) {
        data = state
        data.configFilePath = normalizeToAbsolutePath(data.configFilePath)
    }

    var configFilePath: String
        get() = normalizeToAbsolutePath(data.configFilePath)
        set(value) {
            data.configFilePath = normalizeToAbsolutePath(value)
        }

    var forcePlainTextRender: Boolean
        get() = data.forcePlainTextRender
        set(value) {
            data.forcePlainTextRender = value
        }

    data class ExternalSettings(
        var env: EnvSettings = EnvSettings(),
        var permissions: PermissionsSettings = PermissionsSettings(),
        var alwaysThinkingEnabled: Boolean = false,
        var enabledPlugins: MutableMap<String, Boolean> = linkedMapOf(DEFAULT_PLUGIN_KEY to true)
    )

    data class EnvSettings(
        var ANTHROPIC_BASE_URL: String = "",
        var ANTHROPIC_AUTH_TOKEN: String = "",
        var ANTHROPIC_DEFAULT_OPUS_MODEL: String = "",
        var ANTHROPIC_DEFAULT_SONNET_MODEL: String = "",
        var ANTHROPIC_DEFAULT_HAIKU_MODEL: String = ""
    )

    data class PermissionsSettings(
        var allow: MutableList<String> = mutableListOf(),
        var deny: MutableList<String> = mutableListOf()
    )

    fun loadExternalSettings(path: String = configFilePath): ExternalSettings {
        val normalized = normalizeToAbsolutePath(path)
        val file = Paths.get(normalized)
        if (!Files.exists(file)) {
            return ExternalSettings()
        }

        return try {
            val loaded = OBJECT_MAPPER.readValue<ExternalSettings>(file.toFile())
            loaded.normalize()
        } catch (_: Exception) {
            ExternalSettings()
        }
    }

    fun saveExternalSettings(settings: ExternalSettings, path: String = configFilePath) {
        val normalized = normalizeToAbsolutePath(path)
        val file = Paths.get(normalized)
        file.parent?.let { Files.createDirectories(it) }
        OBJECT_MAPPER.writeValue(file.toFile(), settings.normalize())
    }

    companion object {
        fun getInstance(): ClaudeCodeSettingsState = service()
        private const val DEFAULT_PLUGIN_KEY = "swift-lsp@claude-plugins-official"
        private val OBJECT_MAPPER: ObjectMapper = jacksonObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)

        fun defaultConfigFilePath(): String {
            val userHome = System.getProperty("user.home")
            return Path.of(userHome, ".claude", "settings.json").toString()
        }

        fun normalizeToAbsolutePath(rawPath: String?): String {
            val value = rawPath?.trim().orEmpty()
            if (value.isBlank()) return defaultConfigFilePath()

            val userHome = System.getProperty("user.home")
            val expanded = when {
                value == "~" -> userHome
                value.startsWith("~/") || value.startsWith("~\\") -> userHome + value.substring(1)
                else -> value
            }

            return try {
                Paths.get(expanded).toAbsolutePath().normalize().toString()
            } catch (_: Exception) {
                defaultConfigFilePath()
            }
        }
    }

    private fun ExternalSettings.normalize(): ExternalSettings {
        if (enabledPlugins.isEmpty()) {
            enabledPlugins = linkedMapOf(DEFAULT_PLUGIN_KEY to true)
        } else {
            enabledPlugins = linkedMapOf<String, Boolean>().apply { putAll(enabledPlugins) }
        }
        permissions.allow = permissions.allow.filter { it.isNotBlank() }.toMutableList()
        permissions.deny = permissions.deny.filter { it.isNotBlank() }.toMutableList()
        return this
    }
}

