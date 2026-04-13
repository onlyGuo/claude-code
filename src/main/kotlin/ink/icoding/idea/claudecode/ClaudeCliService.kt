package ink.icoding.idea.claudecode

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import kotlin.system.measureTimeMillis

@Service(Service.Level.PROJECT)
class ClaudeCliService(private val project: Project) {
    private val log = Logger.getInstance(ClaudeCliService::class.java)

    fun ask(resumeKey: String, prompt: String, isFirstMessage: Boolean): CliResult {
        val settingsPath = ClaudeCodeSettingsState.getInstance().configFilePath
        if (!Files.exists(Paths.get(settingsPath))) {
            log.warn("Claude settings file does not exist: $settingsPath")
        }

        val args = mutableListOf(
            "claude",
            "-p",
            "--output-format",
            "text",
            "--permission-mode",
            "acceptEdits"
        )

        if (isFirstMessage) {
            args += listOf("--name", resumeKey)
        } else {
            args += listOf("--resume", resumeKey)
        }

        args += listOf("--settings", settingsPath, prompt)
        return runCommand(args)
    }

    fun changedFiles(): List<String> {
        val result = runCommand(listOf("git", "status", "--porcelain"), logFailure = false)
        if (!result.success) {
            // Non-git folders are valid for this plugin; avoid noisy WARN logs.
            if (!result.output.contains("not a git repository", ignoreCase = true)) {
                log.warn("git status failed: ${formatFailure(result)}")
            }
            return emptyList()
        }

        return result.output
            .lineSequence()
            .map { it.trimEnd() }
            .filter { it.length >= 4 }
            .map { it.substring(3) }
            .toList()
    }

    fun applyChanges(files: List<String>): CliResult {
        if (files.isEmpty()) return CliResult(success = true, output = "No files to apply")
        return runCommand(listOf("git", "add") + files)
    }

    fun discardChanges(files: List<String>): CliResult {
        if (files.isEmpty()) return CliResult(success = true, output = "No files to discard")
        val restoreResult = runCommand(listOf("git", "restore", "--") + files)
        if (restoreResult.success) return restoreResult
        return runCommand(listOf("git", "checkout", "--") + files)
    }

    private fun runCommand(command: List<String>, logFailure: Boolean = true): CliResult {
        val commandPreview = command.joinToString(" ")
        val workingDirectory = project.basePath

        return try {
            val builder = ProcessBuilder(command)
            if (!workingDirectory.isNullOrBlank()) {
                builder.directory(File(workingDirectory))
            }
            builder.redirectErrorStream(true)

            var output = ""
            var exitCode = -1
            val durationMs = measureTimeMillis {
                val process = builder.start()
                // Explicitly close stdin to avoid Claude waiting for piped input.
                process.outputStream.close()
                output = process.inputStream.bufferedReader().readText().trim()
                exitCode = process.waitFor()
            }

            val result = CliResult(
                success = exitCode == 0,
                output = output,
                exitCode = exitCode,
                commandPreview = commandPreview,
                workingDirectory = workingDirectory,
                durationMs = durationMs
            )

            if (!result.success && logFailure) {
                log.warn("Claude command failed: ${formatFailure(result)}")
            }

            result
        } catch (e: Exception) {
            val result = CliResult(
                success = false,
                output = e.message ?: "Unknown error",
                exitCode = null,
                commandPreview = commandPreview,
                workingDirectory = workingDirectory,
                durationMs = null,
                exceptionClass = e::class.java.name
            )
            log.warn("Claude command exception: ${formatFailure(result)}", e)
            result
        }
    }

    companion object {
        fun getInstance(project: Project): ClaudeCliService = project.service()

        internal fun formatFailure(result: CliResult): String {
            val base = buildString {
                append("cmd='")
                append(result.commandPreview)
                append("'")
                if (!result.workingDirectory.isNullOrBlank()) {
                    append(", cwd='")
                    append(result.workingDirectory)
                    append("'")
                }
                if (result.exitCode != null) {
                    append(", exitCode=")
                    append(result.exitCode)
                }
                if (result.durationMs != null) {
                    append(", durationMs=")
                    append(result.durationMs)
                }
                if (!result.exceptionClass.isNullOrBlank()) {
                    append(", exception=")
                    append(result.exceptionClass)
                }
            }

            val hint = when {
                result.output.contains("command not found", ignoreCase = true) ||
                    result.exceptionClass?.contains("IOException") == true ->
                    "Hint: claude command may be unavailable in IDE environment PATH."
                result.output.contains("session id", ignoreCase = true) &&
                    result.output.contains("already in use", ignoreCase = true) ->
                    "Hint: session key conflict detected; click New Session in UI and retry with a fresh session."
                result.output.contains("could not find session", ignoreCase = true) ||
                    result.output.contains("no session", ignoreCase = true) ->
                    "Hint: resume failed; send once as a new session, then continue in the same tab."
                result.output.contains("not authenticated", ignoreCase = true) ||
                    result.output.contains("auth login", ignoreCase = true) ->
                    "Hint: run `claude auth login` in terminal first."
                result.output.contains("permission", ignoreCase = true) &&
                    (result.output.contains("allow", ignoreCase = true) ||
                        result.output.contains("grant", ignoreCase = true) ||
                        result.output.contains("approve", ignoreCase = true)) ->
                    "Hint: current run still requests permission; try `bypassPermissions` mode if you trust this workspace."
                result.output.contains("settings", ignoreCase = true) &&
                    result.output.contains("not", ignoreCase = true) ->
                    "Hint: check configured settings file path in plugin settings."
                else -> ""
            }

            return if (hint.isBlank()) "$base, output='${result.output}'" else "$base, output='${result.output}', $hint"
        }
    }
}

data class CliResult(
    val success: Boolean,
    val output: String,
    val exitCode: Int? = null,
    val commandPreview: String = "",
    val workingDirectory: String? = null,
    val durationMs: Long? = null,
    val exceptionClass: String? = null
)

