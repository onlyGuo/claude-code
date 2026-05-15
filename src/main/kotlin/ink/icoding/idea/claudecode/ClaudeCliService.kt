package ink.icoding.idea.claudecode

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

@Service(Service.Level.PROJECT)
class ClaudeCliService(private val project: Project) {
    private val log = Logger.getInstance(ClaudeCliService::class.java)

    fun ask(resumeKey: String, prompt: String, isFirstMessage: Boolean): CliResult {
        val claudeExecutable = resolveClaudeExecutable()
            ?: return missingClaudeExecutableResult(resumeKey, prompt, isFirstMessage)

        val settingsPath = ClaudeCodeSettingsState.getInstance().configFilePath
        if (!Files.exists(Paths.get(settingsPath))) {
            log.warn("Claude settings file does not exist: $settingsPath")
        }

        val args = mutableListOf(
            claudeExecutable,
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
        return runCommand(args, enrichPath = true)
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

    private fun runCommand(command: List<String>, logFailure: Boolean = true, enrichPath: Boolean = false): CliResult {
        val commandPreview = command.joinToString(" ")
        val workingDirectory = project.basePath

        return try {
            val builder = ProcessBuilder(command)
            if (enrichPath) {
                enrichExecutablePath(builder, command)
            }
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
                result.output.contains("Claude executable was not found", ignoreCase = true) ->
                    "Hint: set an absolute Claude executable path in plugin settings, or start the IDE from a shell where `command -v claude` works."
                isMissingNodeFromPathMessage(result.output) ->
                    "Hint: claude was found, but its Node.js runtime was not on PATH. Make sure GUI apps can resolve `node`, or point Claude executable to a stable install whose bin directory also contains `node`."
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
                    result.output.contains("not logged in", ignoreCase = true) ||
                    result.output.contains("please run /login", ignoreCase = true) ||
                    result.output.contains("auth login", ignoreCase = true) ->
                    "Hint: run `claude auth login` in Terminal first, or open `claude` interactively and run `/login`."
                result.output.contains("permission", ignoreCase = true) &&
                    (result.output.contains("allow", ignoreCase = true) ||
                        result.output.contains("grant", ignoreCase = true) ||
                        result.output.contains("approve", ignoreCase = true)
                            ) ->
                    "Hint: current run still requests permission; try `bypassPermissions` mode if you trust this workspace."
                result.output.contains("settings", ignoreCase = true) &&
                    result.output.contains("not", ignoreCase = true) ->
                    "Hint: check configured settings file path in plugin settings."
                else -> ""
            }

            return if (hint.isBlank()) "$base, output='${result.output}'" else "$base, output='${result.output}', $hint"
        }

        internal fun composeAugmentedPath(
            existingPath: String?,
            commandExecutable: String?,
            nodeExecutable: String?,
            loginShellEntries: List<String>,
            commonBinaryLocations: List<String>
        ): String {
            return mergePathEntries(
                listOfNotNull(executableDirectory(commandExecutable), executableDirectory(nodeExecutable)),
                splitPathEntries(existingPath),
                loginShellEntries,
                commonBinaryLocations
            )
        }

        internal fun splitPathEntries(path: String?): List<String> {
            return path
                ?.split(File.pathSeparator)
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
        }

        internal fun mergePathEntries(vararg groups: List<String>): String {
            return buildList {
                groups.forEach { entries ->
                    entries.forEach { entry ->
                        val normalized = entry.trim()
                        if (normalized.isNotBlank()) {
                            add(normalized)
                        }
                    }
                }
            }.distinct().joinToString(File.pathSeparator)
        }

        internal fun executableDirectory(path: String?): String? {
            if (path.isNullOrBlank()) return null

            return runCatching {
                Paths.get(path).parent?.toString()?.takeIf { it.isNotBlank() }
            }.getOrNull()
        }

        internal fun isMissingNodeFromPathMessage(output: String): Boolean {
            val normalized = output.lowercase()
            return normalized.contains("env: node: no such file or directory") ||
                normalized.contains("/usr/bin/env: node: no such file or directory") ||
                normalized.contains("/usr/bin/env: 'node': no such file or directory")
        }
    }

    private fun enrichExecutablePath(builder: ProcessBuilder, command: List<String>) {
        val currentPath = builder.environment()["PATH"]
        val loginShellEntries = loginShellPathEntries()
        val nodeExecutable = resolveNodeExecutable(loginShellEntries)
        val augmentedPath = composeAugmentedPath(
            existingPath = currentPath,
            commandExecutable = command.firstOrNull(),
            nodeExecutable = nodeExecutable,
            loginShellEntries = loginShellEntries,
            commonBinaryLocations = commonBinaryLocations()
        )

        if (augmentedPath.isNotBlank()) {
            builder.environment()["PATH"] = augmentedPath
        }
    }

    private fun resolveClaudeExecutable(): String? {
        val configured = ClaudeCodeSettingsState.getInstance().executablePath
        if (configured.isNotBlank()) {
            return configured.takeIf(::isUsableExecutable)
        }

        findOnPath("claude")?.let { return it }
        findFromLoginShell("claude")?.let { return it }
        commonClaudeLocations().firstOrNull(::isUsableExecutable)?.let { return it }

        return null
    }

    private fun missingClaudeExecutableResult(resumeKey: String, prompt: String, isFirstMessage: Boolean): CliResult {
        val settingsPath = ClaudeCodeSettingsState.getInstance().configFilePath
        val preview = buildList {
            add("claude")
            add("-p")
            add("--output-format")
            add("text")
            add("--permission-mode")
            add("acceptEdits")
            add(if (isFirstMessage) "--name" else "--resume")
            add(resumeKey)
            add("--settings")
            add(settingsPath)
            add(prompt)
        }.joinToString(" ")

        return CliResult(
            success = false,
            output = buildString {
                append("Claude executable was not found. ")
                append("Configure an absolute path in Settings > Claude Code GUI > Claude executable, ")
                append("or start the IDE from a shell where `command -v claude` succeeds. ")
                append("Auto-detection checked IDE PATH, the login shell, and common locations such as ")
                append(commonClaudeLocations().joinToString())
                append('.')
            },
            exitCode = null,
            commandPreview = preview,
            workingDirectory = project.basePath
        )
    }

    private fun findOnPath(command: String): String? {
        val pathEntries = System.getenv("PATH")
            ?.split(File.pathSeparator)
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

        return findOnPath(command, pathEntries)
    }

    private fun findOnPath(command: String, pathEntries: List<String>): String? {
        val normalizedEntries = pathEntries
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        return executableCandidates(command)
            .asSequence()
            .flatMap { candidateName ->
                normalizedEntries.asSequence().map { entry -> Path.of(entry, candidateName).toString() }
            }
            .firstOrNull(::isUsableExecutable)
    }

    private fun findFromLoginShell(command: String): String? {
        if (isWindows()) return null

        val shell = System.getenv("SHELL")
            ?.takeIf { it.isNotBlank() }
            ?: "/bin/zsh"

        if (!isUsableExecutable(shell)) return null

        return try {
            val process = ProcessBuilder(shell, "-lc", "command -v $command")
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(3, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return null
            }

            val output = process.inputStream.bufferedReader().readText().trim()
            if (process.exitValue() != 0) return null

            output.lineSequence()
                .map { it.trim() }
                .firstOrNull(::isUsableExecutable)
        } catch (_: Exception) {
            null
        }
    }

    private fun commonClaudeLocations(): List<String> {
        val userHome = System.getProperty("user.home")
        return buildList {
            if (userHome.isNotBlank()) {
                add(Path.of(userHome, ".local", "bin", "claude").toString())
                add(Path.of(userHome, "bin", "claude").toString())
            }
            add("/opt/homebrew/bin/claude")
            add("/usr/local/bin/claude")
            add("/usr/bin/claude")
        }.distinct()
    }

    private fun resolveNodeExecutable(loginShellEntries: List<String>): String? {
        return findOnPath("node")
            ?: findOnPath("node", loginShellEntries)
            ?: findFromLoginShell("node")
            ?: commonNodeLocations().firstOrNull(::isUsableExecutable)
    }

    private fun loginShellPathEntries(): List<String> {
        if (isWindows()) return emptyList()

        val shell = System.getenv("SHELL")
            ?.takeIf { it.isNotBlank() }
            ?: "/bin/zsh"

        if (!isUsableExecutable(shell)) return emptyList()

        return try {
            val process = ProcessBuilder(shell, "-lic", "printf %s \"\$PATH\"")
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(3, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return emptyList()
            }

            if (process.exitValue() != 0) return emptyList()

            process.inputStream.bufferedReader().readText()
                .split(File.pathSeparator)
                .map { it.trim() }
                .filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }


    private fun commonBinaryLocations(): List<String> {
        val userHome = System.getProperty("user.home")
        return buildList {
            add("/opt/homebrew/bin")
            add("/opt/homebrew/sbin")
            add("/usr/local/bin")
            add("/usr/local/sbin")
            add("/usr/bin")
            add("/bin")
            if (userHome.isNotBlank()) {
                add(Path.of(userHome, ".local", "bin").toString())
                add(Path.of(userHome, "bin").toString())
            }
        }.distinct()
    }

    private fun commonNodeLocations(): List<String> {
        val userHome = System.getProperty("user.home")
        return buildList {
            add("/opt/homebrew/bin/node")
            add("/usr/local/bin/node")
            add("/usr/bin/node")
            if (userHome.isNotBlank()) {
                add(Path.of(userHome, ".nvm", "current", "bin", "node").toString())
                add(Path.of(userHome, ".volta", "bin", "node").toString())
            }
        }.distinct()
    }

    private fun executableCandidates(command: String): List<String> {
        if (!isWindows()) return listOf(command)

        val suffixes = (System.getenv("PATHEXT") ?: ".EXE;.CMD;.BAT;.COM")
            .split(';')
            .map { it.trim() }
            .filter { it.isNotBlank() }

        return buildList {
            add(command)
            suffixes.forEach { suffix -> add(command + suffix.lowercase()) }
            suffixes.forEach { suffix -> add(command + suffix.uppercase()) }
        }.distinct()
    }

    private fun isUsableExecutable(path: String): Boolean {
        return runCatching {
            val target = Paths.get(path)
            Files.isRegularFile(target) && (Files.isExecutable(target) || isWindows())
        }.getOrDefault(false)
    }

    private fun isWindows(): Boolean = System.getProperty("os.name")?.contains("win", ignoreCase = true) == true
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

