package ink.icoding.idea.claudecode

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.streams.asSequence

@Service(Service.Level.PROJECT)
class ClaudeChangeTrackerService(private val project: Project) {

    class SnapshotEntry(
        val exists: Boolean,
        val bytes: ByteArray?
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is SnapshotEntry) return false
            if (exists != other.exists) return false
            return when {
                bytes == null && other.bytes == null -> true
                bytes == null || other.bytes == null -> false
                else -> bytes.contentEquals(other.bytes)
            }
        }

        override fun hashCode(): Int {
            return 31 * exists.hashCode() + (bytes?.contentHashCode() ?: 0)
        }
    }

    data class Snapshot(val files: Map<String, SnapshotEntry>)

    private data class PendingChange(
        val path: String,
        val before: SnapshotEntry,
        val after: SnapshotEntry
    )

    data class ChangeView(
        val path: String,
        val before: String,
        val after: String,
        val isNewFile: Boolean,
        val isDeletedFile: Boolean
    )

    private val pendingChanges = linkedMapOf<String, PendingChange>()

    fun captureSnapshot(): Snapshot {
        val basePath = project.basePath ?: return Snapshot(emptyMap())
        val root = Path.of(basePath)
        if (!Files.exists(root)) return Snapshot(emptyMap())

        val data = linkedMapOf<String, SnapshotEntry>()
        Files.walk(root).use { stream ->
            stream.asSequence()
                .filter { it.isRegularFile() }
                .filterNot { shouldIgnore(root, it) }
                .forEach { file ->
                    val relative = root.relativize(file).toString().replace('\\', '/')
                    data[relative] = SnapshotEntry(exists = true, bytes = readBytesSafe(file))
                }
        }

        return Snapshot(data)
    }

    fun trackChanges(before: Snapshot) {
        val after = captureSnapshot()
        val allPaths = linkedSetOf<String>()
        allPaths.addAll(before.files.keys)
        allPaths.addAll(after.files.keys)

        allPaths.forEach { path ->
            val beforeEntry = before.files[path] ?: SnapshotEntry(exists = false, bytes = null)
            val afterEntry = after.files[path] ?: SnapshotEntry(exists = false, bytes = null)
            if (!snapshotEntriesEqual(beforeEntry, afterEntry)) {
                val existing = pendingChanges[path]
                if (existing == null) {
                    pendingChanges[path] = PendingChange(path = path, before = beforeEntry, after = afterEntry)
                } else if (snapshotEntriesEqual(existing.before, afterEntry)) {
                    // The file is effectively back to its original baseline.
                    pendingChanges.remove(path)
                } else {
                    pendingChanges[path] = existing.copy(after = afterEntry)
                }
            }
        }

        // Keep workspace on baseline until user clicks "Apply changes".
        rollbackToBefore(before)
    }

    fun pendingChange(path: String): ChangeView? {
        val change = pendingChanges[path] ?: return null
        return ChangeView(
            path = path,
            before = decodePreview(change.before),
            after = decodePreview(change.after),
            isNewFile = !change.before.exists && change.after.exists,
            isDeletedFile = change.before.exists && !change.after.exists
        )
    }

    fun updatePendingAfter(path: String, newAfter: String) {
        val existing = pendingChanges[path] ?: return
        pendingChanges[path] = existing.copy(after = SnapshotEntry(exists = true, bytes = newAfter.toByteArray(StandardCharsets.UTF_8)))
    }

    fun pendingFiles(): List<String> = pendingChanges.keys.toList()

    fun applyAll(): Int {
        val paths = pendingChanges.keys.toList()
        paths.forEach { applySingle(it) }
        val count = paths.size
        return count
    }

    fun applySingle(path: String): Boolean {
        val change = pendingChanges[path] ?: return false
        writeSnapshotEntry(path, change.after)
        pendingChanges.remove(path)
        refreshProjectFiles()
        return true
    }

    fun discardAll(): Int {
        val paths = pendingChanges.keys.toList()
        paths.forEach { discardSingle(it) }
        return paths.size
    }

    fun discardSingle(path: String): Boolean {
        val change = pendingChanges[path] ?: return false
        writeSnapshotEntry(path, change.before)
        pendingChanges.remove(path)
        refreshProjectFiles()
        return true
    }

    private fun rollbackToBefore(before: Snapshot) {
        val basePath = project.basePath ?: return
        val root = Path.of(basePath)

        pendingChanges.values.forEach { change ->
            writeSnapshotEntry(change.path, before.files[change.path] ?: SnapshotEntry(exists = false, bytes = null), root)
        }

        refreshProjectFiles()
    }

    companion object {
        fun getInstance(project: Project): ClaudeChangeTrackerService = project.service()

        private val ignoredRoots = setOf(".git", ".idea", "build", "out", ".gradle")
        private val ignoredExtensions = setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar")

        private fun shouldIgnore(root: Path, file: Path): Boolean {
            val relative = root.relativize(file)
            return relative.any { part -> part.isDirectoryNameIgnored() } || file.hasIgnoredExtension()
        }

        private fun Path.isDirectoryNameIgnored(): Boolean {
            return ignoredRoots.contains(fileName.toString())
        }

        private fun Path.hasIgnoredExtension(): Boolean {
            val name = fileName.toString()
            val extension = name.substringAfterLast('.', missingDelimiterValue = "")
            return ignoredExtensions.contains(extension.lowercase())
        }

        private fun readBytesSafe(path: Path): ByteArray? {
            return try {
                Files.readAllBytes(path)
            } catch (_: Exception) {
                null
            }
        }

        private fun snapshotEntriesEqual(first: SnapshotEntry, second: SnapshotEntry): Boolean = first == second

        private fun decodePreview(entry: SnapshotEntry): String {
            if (!entry.exists || entry.bytes == null) return ""
            return try {
                String(entry.bytes, StandardCharsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
        }
    }

    private fun writeSnapshotEntry(path: String, entry: SnapshotEntry, rootOverride: Path? = null) {
        val basePath = project.basePath ?: return
        val root = rootOverride ?: Path.of(basePath)
        val target = root.resolve(path)
        when {
            !entry.exists -> Files.deleteIfExists(target)
            else -> {
                target.parent?.let { Files.createDirectories(it) }
                val bytes = entry.bytes ?: ByteArray(0)
                Files.write(target, bytes)
            }
        }
    }

    private fun refreshProjectFiles() {
        val basePath = project.basePath ?: return
        val root = LocalFileSystem.getInstance().refreshAndFindFileByPath(basePath)
        VfsUtil.markDirtyAndRefresh(false, true, true, root)
    }
}


