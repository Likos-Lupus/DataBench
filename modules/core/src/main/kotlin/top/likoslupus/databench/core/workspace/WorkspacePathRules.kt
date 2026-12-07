package top.likoslupus.databench.core.workspace

import top.likoslupus.databench.core.workspace.model.WorkspacePath

object WorkspacePathRules {

    private val namespacePattern = Regex("[a-z0-9_.-]+")
    private val textExtensions = setOf("mcfunction", "json", "mcmeta")

    fun isTextFile(path: WorkspacePath): Boolean =
        when (val name = path.fileName) {
            null -> false
            "pack.mcmeta" -> true
            else -> textExtensions.contains(extension(name))
        }

    fun isEditableTextFile(path: WorkspacePath): Boolean =
        !path.isPackRoot && isTextFile(path)

    fun validateNewFile(path: WorkspacePath): String? =
        when {
            path.isPackRoot ->
                "A file path is required."

            !isEditableTextFile(path) ->
                "Only .mcfunction, .json and .mcmeta files are supported."

            path.relative.size == 1 ->
                when {
                    path.fileName == "pack.mcmeta" -> null
                    else -> "Only pack.mcmeta may be created at the pack root."
                }

            path.relative.first() != "data" ->
                "Files must be inside the data directory."

            path.relative.size < 3 ->
                "A namespace and file name are required."

            !namespacePattern.matches(path.relative[1]) ->
                "The namespace must match [a-z0-9_.-]+."

            else -> null
        }

    fun validateRename(path: WorkspacePath): String? =
        when {
            path.isPackRoot ->
                "Pack roots cannot be renamed here."

            path.relative.size == 1 && path.fileName == "pack.mcmeta" ->
                "pack.mcmeta cannot be renamed."

            else -> null
        }

    fun validateDelete(path: WorkspacePath): String? =
        when {
            path.isPackRoot ->
                "Pack roots cannot be deleted here."

            path.relative.size == 1 && path.fileName == "pack.mcmeta" ->
                "pack.mcmeta cannot be deleted."

            else -> null
        }

    fun extension(name: String): String =
        name.substringAfterLast('.', "").lowercase()

}
