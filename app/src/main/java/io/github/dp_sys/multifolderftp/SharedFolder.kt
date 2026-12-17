package io.github.dp_sys.multifolderftp

data class SharedFolder(
    val name: String,
    val treeUri: String,
    val readOnly: Boolean,
    val filePath: String? = null
) {
    val isFileSystemShare: Boolean
        get() = filePath != null

    val displayLocation: String
        get() = filePath ?: treeUri

    companion object {
        fun fromFilePath(name: String, path: String, readOnly: Boolean = false) =
            SharedFolder(name, treeUri = "", readOnly = readOnly, filePath = path)
    }
}
