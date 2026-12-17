package io.github.dp_sys.multifolderftp

import java.util.Locale

class VirtualPathResolver(sharedNames: Collection<String>) {
    private val roots = sharedNames.toSet()

    fun normalize(path: String, workingDirectory: String = "/"): String? {
        if (path.contains('\\') || path.any { it.code < 0x20 }) return null
        val segments = if (path.startsWith('/')) {
            mutableListOf()
        } else {
            normalizeAbsolute(workingDirectory)?.split('/')?.filter(String::isNotEmpty)?.toMutableList()
                ?: return null
        }

        for (segment in path.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (segments.isEmpty()) return null else segments.removeAt(segments.lastIndex)
                else -> segments.add(segment)
            }
        }
        return "/" + segments.joinToString("/")
    }

    fun sharedRootFor(path: String): String? {
        val normalized = normalizeAbsolute(path) ?: return null
        val first = normalized.split('/').filter(String::isNotEmpty).firstOrNull() ?: return null
        return first.takeIf { it in roots }
    }

    fun isVirtualRoot(path: String): Boolean = normalizeAbsolute(path) == "/"

    companion object {
        fun isValidSharedName(name: String): Boolean {
            if (name.isBlank() || name == "." || name == "..") return false
            if (name.endsWith(' ') || name.endsWith('.')) return false
            if (name.any { it == '/' || it == '\\' || it.code < 0x20 || it.code == 0x7f || it in "<>:\"|?*" }) {
                return false
            }
            val reserved = setOf("CON", "PRN", "AUX", "NUL") +
                (1..9).flatMap { listOf("COM$it", "LPT$it") }
            return name.substringBefore('.').uppercase(Locale.ROOT) !in reserved
        }

        private fun normalizeAbsolute(path: String): String? {
            if (!path.startsWith('/') || path.contains('\\') || path.any { it.code < 0x20 }) return null
            val parts = mutableListOf<String>()
            for (segment in path.split('/')) {
                when (segment) {
                    "", "." -> Unit
                    ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
                    else -> parts.add(segment)
                }
            }
            return "/" + parts.joinToString("/")
        }
    }
}
