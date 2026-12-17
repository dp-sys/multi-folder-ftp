package io.github.dp_sys.multifolderftp

import java.io.File

internal class FileSharePathResolver(rootPath: String) {
    val root: File = File(rootPath).canonicalFile
    private val canonicalRoot = root.toPath()

    fun resolve(segments: List<String>): File? {
        if (segments.any { segment ->
                segment.isEmpty() || segment == "." || segment == ".." ||
                    segment.contains('/') || segment.contains('\\') || segment.any { it.code < 0x20 }
            }
        ) {
            return null
        }
        return try {
            File(segments.fold(root) { parent, segment -> File(parent, segment) }.canonicalPath)
                .takeIf { it.toPath().startsWith(canonicalRoot) }
        } catch (_: Exception) {
            null
        }
    }
}
