package top.likoslupus.databench.language.document

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.DefaultLexicalHighlighter
import top.likoslupus.databench.language.api.LanguageId

/**
 * Maps a workspace path to a language and, where the active profile supports it, to a Minecraft
 * resource kind. The classifier is the only place that knows resource directory names.
 */
class DataPackFileClassifier(
    private val layout: VersionedResourceLayout = requireNotNull(
        VersionedResourceLayout.forProfile(MinecraftVersionProfile.current)
    ),
) {

    val profile: MinecraftVersionProfile
        get() = layout.profile

    fun classify(path: WorkspacePath): ResourceFileDescriptor {
        val fileName = path.fileName.orEmpty()
        val language = DefaultLexicalHighlighter.languageFor(fileName)
        val relative = path.relative

        if (relative == listOf("pack.mcmeta")) {
            return ResourceFileDescriptor(
                path = path,
                fileName = fileName,
                language = language,
                kind = ResourceKind.PACK_METADATA,
                isTag = false,
                namespace = null,
                resourcePath = null,
            )
        }

        if (language == LanguageId.MCFUNCTION) {
            val function = functionCoordinates(relative)
            return ResourceFileDescriptor(
                path = path,
                fileName = fileName,
                language = language,
                kind = if (function != null) ResourceKind.FUNCTION else ResourceKind.UNKNOWN,
                isTag = false,
                namespace = function?.first,
                resourcePath = function?.second,
            )
        }

        if (language != LanguageId.JSON) {
            return ResourceFileDescriptor(
                path = path,
                fileName = fileName,
                language = language,
                kind = ResourceKind.UNKNOWN,
                isTag = false,
                namespace = null,
                resourcePath = null,
            )
        }

        if (relative.size < 4 || relative[0] != "data") {
            return ResourceFileDescriptor(
                path = path,
                fileName = fileName,
                language = language,
                kind = ResourceKind.UNKNOWN,
                isTag = false,
                namespace = null,
                resourcePath = null,
            )
        }

        val namespace = relative[1]
        val folder = relative[2]
        val rest = relative.drop(3)
        if (rest.isEmpty()) {
            return unknown(path, fileName, language, namespace)
        }

        if (folder == "tags") {
            if (rest.size < 2) {
                return unknown(path, fileName, language, namespace)
            }
            val targetFolder = rest.first()
            val targetKind = layout.kindForTagFolder(targetFolder)
            val resourcePath = stripExtension(rest.drop(1).joinToString("/"))
            return ResourceFileDescriptor(
                path = path,
                fileName = fileName,
                language = language,
                kind = targetKind ?: ResourceKind.GENERIC_TAG,
                isTag = true,
                namespace = namespace,
                resourcePath = resourcePath,
            )
        }

        val kind = layout.kindForResourceFolder(folder) ?: ResourceKind.UNKNOWN
        val resourcePath = stripExtension(rest.joinToString("/"))
        return ResourceFileDescriptor(
            path = path,
            fileName = fileName,
            language = language,
            kind = kind,
            isTag = false,
            namespace = namespace,
            resourcePath = resourcePath,
        )
    }

    private fun functionCoordinates(relative: List<String>): Pair<String, String>? {
        if (relative.size < 4 || relative[0] != "data" || relative[2] != "function") {
            return null
        }
        val path = stripExtension(relative.drop(3).joinToString("/"))
        if (path.isEmpty()) return null
        return relative[1] to path
    }

    private fun unknown(
        path: WorkspacePath,
        fileName: String,
        language: LanguageId,
        namespace: String?,
    ): ResourceFileDescriptor =
        ResourceFileDescriptor(
            path = path,
            fileName = fileName,
            language = language,
            kind = ResourceKind.UNKNOWN,
            isTag = false,
            namespace = namespace,
            resourcePath = null,
        )

    private fun stripExtension(value: String): String {
        val slash = value.lastIndexOf('/')
        val dot = value.lastIndexOf('.')
        return if (dot <= slash + 1) value else value.substring(0, dot)
    }

}
