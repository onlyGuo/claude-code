package ink.icoding.idea.claudecode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClaudeCliServiceTest {
    @Test
    fun `composeAugmentedPath puts claude and node bin directory first and deduplicates`() {
        val nvmBin = "/Users/test/.nvm/versions/node/v25.6.1/bin"

        val path = ClaudeCliService.composeAugmentedPath(
            existingPath = "/usr/bin:/bin:/usr/local/bin",
            commandExecutable = "$nvmBin/claude",
            nodeExecutable = "$nvmBin/node",
            loginShellEntries = listOf(nvmBin, "/opt/homebrew/bin"),
            commonBinaryLocations = listOf("/opt/homebrew/bin", "/usr/local/bin")
        )

        assertEquals(
            listOf(nvmBin, "/usr/bin", "/bin", "/usr/local/bin", "/opt/homebrew/bin"),
            ClaudeCliService.splitPathEntries(path)
        )
    }

    @Test
    fun `composeAugmentedPath still produces a usable path when only login shell entries are available`() {
        val path = ClaudeCliService.composeAugmentedPath(
            existingPath = null,
            commandExecutable = null,
            nodeExecutable = null,
            loginShellEntries = listOf("/Users/test/.local/bin", "/opt/homebrew/bin"),
            commonBinaryLocations = listOf("/opt/homebrew/bin", "/usr/local/bin")
        )

        assertEquals(
            listOf("/Users/test/.local/bin", "/opt/homebrew/bin", "/usr/local/bin"),
            ClaudeCliService.splitPathEntries(path)
        )
    }

    @Test
    fun `formatFailure adds a node-specific hint when env cannot find node`() {
        val formatted = ClaudeCliService.formatFailure(
            CliResult(
                success = false,
                output = "env: node: No such file or directory",
                exitCode = 127,
                commandPreview = "/Users/test/.nvm/versions/node/v25.6.1/bin/claude -p hello",
                workingDirectory = "/tmp/project",
                durationMs = 18
            )
        )

        assertTrue(formatted.contains("Node.js runtime was not on PATH"))
    }
}

