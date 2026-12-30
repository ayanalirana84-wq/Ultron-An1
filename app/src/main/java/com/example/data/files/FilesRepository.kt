package com.example.data.files

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val extension: String,
    val isTextEditable: Boolean
)

data class FileDetails(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeFormatted: String,
    val lastModifiedFormatted: String,
    val readable: Boolean,
    val writable: Boolean,
    val childCount: Int?
)

class FilesRepository(private val context: Context) {

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Throwable) {
                false
            }
        } else {
            true
        }
    }

    fun getRootDirectory(): File {
        return if (hasAllFilesAccess()) {
            Environment.getExternalStorageDirectory()
        } else {
            val base = context.getExternalFilesDir(null) ?: context.filesDir
            File(base, "UltronWorkspace").apply { if (!exists()) mkdirs() }
        }
    }

    fun listDirectory(directory: File = getRootDirectory()): List<FileEntry> {
        val target = if (directory.exists() && directory.isDirectory) directory else getRootDirectory()
        val children = target.listFiles()?.toList() ?: emptyList()
        return children
            .filter { !it.name.startsWith(".") }
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            .map { it.toEntry() }
    }

    fun searchFiles(query: String, startDir: File = getRootDirectory(), maxResults: Int = 50): List<FileEntry> {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) return listDirectory(startDir)
        val results = mutableListOf<FileEntry>()
        fun walk(dir: File, depth: Int) {
            if (depth > 4 || results.size >= maxResults) return
            val children = dir.listFiles() ?: return
            for (file in children) {
                if (file.name.startsWith(".")) continue
                if (file.name.lowercase().contains(clean)) {
                    results.add(file.toEntry())
                    if (results.size >= maxResults) return
                }
                if (file.isDirectory) {
                    walk(file, depth + 1)
                }
            }
        }
        walk(startDir, 0)
        return results
    }

    fun readTextFile(path: String, maxChars: Int = 12_000): Result<String> = runCatching {
        val file = resolveSafePath(path)
        require(file.exists() && file.isFile) { "File not found: $path" }
        val text = file.readText()
        if (text.length > maxChars) text.take(maxChars) + "\n...[truncated]" else text
    }

    fun createFile(
        parentDir: File,
        name: String,
        content: String = "",
        isDirectory: Boolean = false
    ): Result<FileEntry> = runCatching {
        val cleanName = name.trim().replace("/", "_")
        require(cleanName.isNotEmpty()) { "File name cannot be empty" }
        if (!parentDir.exists()) parentDir.mkdirs()
        val target = File(parentDir, cleanName)
        require(!target.exists()) { "An item named '$cleanName' already exists" }
        if (isDirectory) {
            require(target.mkdirs()) { "Could not create folder" }
        } else {
            target.writeText(content)
        }
        target.toEntry()
    }

    fun editTextFile(path: String, newContent: String): Result<FileEntry> = runCatching {
        val file = resolveSafePath(path)
        require(file.exists() && file.isFile) { "File not found" }
        file.writeText(newContent)
        file.toEntry()
    }

    fun renameFile(path: String, newName: String): Result<FileEntry> = runCatching {
        val cleanName = newName.trim().replace("/", "_")
        require(cleanName.isNotEmpty()) { "New name cannot be empty" }
        val file = resolveSafePath(path)
        require(file.exists()) { "Item not found" }
        val dest = File(file.parentFile, cleanName)
        require(!dest.exists()) { "Target name already exists" }
        require(file.renameTo(dest)) { "Rename failed" }
        dest.toEntry()
    }

    fun moveFile(path: String, destinationDirPath: String): Result<FileEntry> = runCatching {
        val source = resolveSafePath(path)
        val destDir = resolveSafePath(destinationDirPath)
        require(source.exists()) { "Source not found" }
        if (!destDir.exists()) destDir.mkdirs()
        require(destDir.isDirectory) { "Destination is not a folder" }
        val dest = File(destDir, source.name)
        require(!dest.exists()) { "Destination already has '${source.name}'" }
        if (!source.renameTo(dest)) {
            if (source.isDirectory) {
                source.copyRecursively(dest, overwrite = false)
                source.deleteRecursively()
            } else {
                source.copyTo(dest, overwrite = false)
                source.delete()
            }
        }
        dest.toEntry()
    }

    fun deleteFile(path: String): Result<Unit> = runCatching {
        val file = resolveSafePath(path)
        require(file.exists()) { "Item not found" }
        val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()
        require(deleted) { "Could not delete item" }
    }

    fun getFileDetails(path: String): Result<FileDetails> = runCatching {
        val file = resolveSafePath(path)
        require(file.exists()) { "Item not found" }
        val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
        FileDetails(
            name = file.name,
            path = file.absolutePath,
            isDirectory = file.isDirectory,
            sizeFormatted = if (file.isDirectory) {
                "${file.listFiles()?.size ?: 0} items"
            } else {
                formatSize(file.length())
            },
            lastModifiedFormatted = fmt.format(Date(file.lastModified())),
            readable = file.canRead(),
            writable = file.canWrite(),
            childCount = if (file.isDirectory) file.listFiles()?.size ?: 0 else null
        )
    }

    fun resolveSafePath(path: String): File {
        val candidate = File(path)
        return if (candidate.isAbsolute) candidate else File(getRootDirectory(), path)
    }

    private fun File.toEntry(): FileEntry {
        val ext = extension.lowercase()
        val editable = !isDirectory && ext in TEXT_EXTENSIONS
        return FileEntry(
            name = name,
            path = absolutePath,
            isDirectory = isDirectory,
            sizeBytes = if (isDirectory) 0L else length(),
            lastModified = lastModified(),
            extension = ext,
            isTextEditable = editable
        )
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    companion object {
        private val TEXT_EXTENSIONS = setOf(
            "txt", "md", "json", "csv", "xml", "log", "kt", "java", "py", "js", "html", "css", "ini", "yaml", "yml"
        )
    }
}
