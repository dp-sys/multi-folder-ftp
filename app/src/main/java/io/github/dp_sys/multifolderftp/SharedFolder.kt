package io.github.dp_sys.multifolderftp

data class SharedFolder(
    val name: String,
    val treeUri: String,
    val readOnly: Boolean
)
