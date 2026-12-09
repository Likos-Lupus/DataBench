package top.likoslupus.databench.language.api

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath

/**
 * Identity of one analysis input.
 *
 * A result may only be published while every field that can change its meaning still matches the
 * current document, workspace, runtime and Minecraft profile.
 */
data class AnalysisStamp(
    val documentId: DocumentId?,
    val path: WorkspacePath,
    val documentVersion: Long,
    val workspaceGeneration: Long,
    val runtimeGeneration: Long?,
    val profile: MinecraftVersionProfile,
    val contentHash: Long,
) {

    init {
        require(documentVersion >= 0) {
            "documentVersion must not be negative"
        }
        require(workspaceGeneration >= 0) {
            "workspaceGeneration must not be negative"
        }
        require(runtimeGeneration == null || runtimeGeneration >= 0) {
            "runtimeGeneration must not be negative"
        }
    }

    val minecraftVersion: String
        get() = profile.minecraftVersion

    fun matches(other: AnalysisStamp): Boolean =
        path == other.path
                && documentId == other.documentId
                && documentVersion == other.documentVersion
                && workspaceGeneration == other.workspaceGeneration
                && runtimeGeneration == other.runtimeGeneration
                && profile == other.profile
                && contentHash == other.contentHash

    companion object {

        fun of(
            text: String,
            path: WorkspacePath,
            documentId: DocumentId?,
            documentVersion: Long,
            workspaceGeneration: Long,
            runtimeGeneration: Long?,
            profile: MinecraftVersionProfile,
        ): AnalysisStamp =
            AnalysisStamp(
                documentId = documentId,
                path = path,
                documentVersion = documentVersion,
                workspaceGeneration = workspaceGeneration,
                runtimeGeneration = runtimeGeneration,
                profile = profile,
                contentHash = contentHash(text),
            )

        fun contentHash(text: String): Long {
            var hash = -0x340d631b7bdddcdbL
            text.forEach { character ->
                hash = hash xor character.code.toLong()
                hash *= 0x100000001b3L
            }
            return hash xor (text.length.toLong() shl 32)
        }

    }

}
