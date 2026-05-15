package ink.icoding.idea.claudecode

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.charset.StandardCharsets.UTF_8

@Service(Service.Level.APP)
@State(name = "ClaudeCodeSettingsState", storages = [Storage("claudeCodeSettings.xml")])
class ClaudeCodeSettingsState : PersistentStateComponent<ClaudeCodeSettingsState.Data> {
    data class Data(
        var configFilePath: String = defaultConfigFilePath(),
        var executablePath: String = "",
        var forcePlainTextRender: Boolean = false
    )

    private var data = Data()

    override fun getState(): Data = data

    override fun loadState(state: Data) {
        data = state
        data.configFilePath = normalizeToAbsolutePath(data.configFilePath)
        data.executablePath = normalizeExecutablePath(data.executablePath)
    }

    var configFilePath: String
        get() = normalizeToAbsolutePath(data.configFilePath)
        set(value) {
            data.configFilePath = normalizeToAbsolutePath(value)
        }

    var executablePath: String
        get() = normalizeExecutablePath(data.executablePath)
        set(value) {
            data.executablePath = normalizeExecutablePath(value)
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
        @get:JsonProperty("ANTHROPIC_BASE_URL")
        @field:JsonProperty("ANTHROPIC_BASE_URL")
        @JsonAlias("anthropic_BASE_URL")
        var ANTHROPIC_BASE_URL: String = "",

        @get:JsonProperty("ANTHROPIC_AUTH_TOKEN")
        @field:JsonProperty("ANTHROPIC_AUTH_TOKEN")
        @JsonAlias("ANTHROPIC_API_KEY", "anthropic_API_KEY")
        var ANTHROPIC_AUTH_TOKEN: String = "",

        @get:JsonProperty("ANTHROPIC_MODEL")
        @field:JsonProperty("ANTHROPIC_MODEL")
        @JsonAlias("anthropic_MODEL")
        var ANTHROPIC_MODEL: String = "",

        @get:JsonProperty("CLAUDE_CODE_SUBAGENT_MODEL")
        @field:JsonProperty("CLAUDE_CODE_SUBAGENT_MODEL")
        @JsonAlias("claude_code_SUBAGENT_MODEL")
        var CLAUDE_CODE_SUBAGENT_MODEL: String = "",

        @get:JsonProperty("ANTHROPIC_SMALL_FAST_MODEL")
        @field:JsonProperty("ANTHROPIC_SMALL_FAST_MODEL")
        @JsonAlias("anthropic_SMALL_FAST_MODEL")
        var ANTHROPIC_SMALL_FAST_MODEL: String = "",

        // Claude Code default model fields
        @get:JsonProperty("ANTHROPIC_DEFAULT_OPUS_MODEL")
        @field:JsonProperty("ANTHROPIC_DEFAULT_OPUS_MODEL")
        var ANTHROPIC_DEFAULT_OPUS_MODEL: String = "",

        @get:JsonProperty("ANTHROPIC_DEFAULT_SONNET_MODEL")
        @field:JsonProperty("ANTHROPIC_DEFAULT_SONNET_MODEL")
        var ANTHROPIC_DEFAULT_SONNET_MODEL: String = "",

        @get:JsonProperty("ANTHROPIC_DEFAULT_HAIKU_MODEL")
        @field:JsonProperty("ANTHROPIC_DEFAULT_HAIKU_MODEL")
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
            val root = OBJECT_MAPPER.readTree(file.toFile())
            val loaded = OBJECT_MAPPER.treeToValue(root, ExternalSettings::class.java)
            loaded.normalizeWithLegacyFallbacks(root)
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

            return try {
                Paths.get(expandUserHome(value)).toAbsolutePath().normalize().toString()
            } catch (_: Exception) {
                defaultConfigFilePath()
            }
        }

        fun normalizeExecutablePath(rawPath: String?): String {
            val value = rawPath?.trim().orEmpty()
            if (value.isBlank()) return ""

            return try {
                Paths.get(expandUserHome(value)).toAbsolutePath().normalize().toString()
            } catch (_: Exception) {
                ""
            }
        }

        private fun expandUserHome(value: String): String {
            val userHome = System.getProperty("user.home")
            return when {
                value == "~" -> userHome
                value.startsWith("~/") || value.startsWith("~\\") -> userHome + value.substring(1)
                else -> value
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

    private fun ExternalSettings.normalizeWithLegacyFallbacks(root: JsonNode): ExternalSettings {
        val normalized = normalize()
        val envNode = root.path("env")
        normalized.env = normalized.env.copy(
            ANTHROPIC_BASE_URL = normalized.env.ANTHROPIC_BASE_URL.ifBlank {
                envNode.textValue("ANTHROPIC_BASE_URL")
            },
            ANTHROPIC_AUTH_TOKEN = normalized.env.ANTHROPIC_AUTH_TOKEN.ifBlank {
                envNode.textValue("ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY")
            },
            ANTHROPIC_MODEL = normalized.env.ANTHROPIC_MODEL.ifBlank {
                envNode.textValue("ANTHROPIC_MODEL")
            },
            CLAUDE_CODE_SUBAGENT_MODEL = normalized.env.CLAUDE_CODE_SUBAGENT_MODEL.ifBlank {
                envNode.textValue("CLAUDE_CODE_SUBAGENT_MODEL")
            },
            ANTHROPIC_SMALL_FAST_MODEL = normalized.env.ANTHROPIC_SMALL_FAST_MODEL.ifBlank {
                envNode.textValue("ANTHROPIC_SMALL_FAST_MODEL")
            },
            ANTHROPIC_DEFAULT_OPUS_MODEL = normalized.env.ANTHROPIC_DEFAULT_OPUS_MODEL.ifBlank {
                envNode.textValue("ANTHROPIC_DEFAULT_OPUS_MODEL")
            },
            ANTHROPIC_DEFAULT_SONNET_MODEL = normalized.env.ANTHROPIC_DEFAULT_SONNET_MODEL.ifBlank {
                envNode.textValue("ANTHROPIC_DEFAULT_SONNET_MODEL")
            },
            ANTHROPIC_DEFAULT_HAIKU_MODEL = normalized.env.ANTHROPIC_DEFAULT_HAIKU_MODEL.ifBlank {
                envNode.textValue("ANTHROPIC_DEFAULT_HAIKU_MODEL")
            }
        )
        return normalized
    }

    private fun JsonNode.textValue(vararg fieldNames: String): String {
        return fieldNames.asSequence()
            .mapNotNull { fieldName -> get(fieldName)?.asText()?.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
    }
}

