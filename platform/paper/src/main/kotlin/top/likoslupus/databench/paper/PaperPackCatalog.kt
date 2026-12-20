package top.likoslupus.databench.paper

import io.papermc.paper.datapack.Datapack
import io.papermc.paper.datapack.DatapackManager
import io.papermc.paper.datapack.DatapackSource
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.protocol.WorkspaceProtocol
import top.likoslupus.databench.workspace.PackCatalog
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal class PaperPackCatalog(levelDirectory: Path) : PackCatalog {

    val policy: PathPolicy

    init {
        val root = levelDirectory.toRealPath().resolve("datapacks")
        require(Files.isDirectory(root, NOFOLLOW_LINKS)) {
            "Expected a data pack directory without symlinks"
        }
        policy = PathPolicy(root)
        require(policy.realRoot == root) { "Unexpected data pack directory" }
    }

    private data class Metadata(
        val description: String,
        val enabled: Boolean,
        val compatible: Boolean,
    )

    @Volatile
    private var known = emptyMap<PackId, Metadata>()

    fun capture(manager: DatapackManager) {
        val plain = PlainTextComponentSerializer.plainText()
        known = buildMap {
            for (pack in manager.packs) {
                if (pack.source != DatapackSource.WORLD || !pack.name.startsWith("file/")) continue
                val id = PackId.parse(pack.name.removePrefix("file/")) ?: continue
                put(
                    id,
                    Metadata(
                        plain.serialize(pack.description).take(2000),
                        pack.isEnabled,
                        pack.compatibility == Datapack.Compatibility.COMPATIBLE,
                    ),
                )
            }
        }
    }

    override fun listPacks(): List<FileEntry> {
        val snapshot = known
        val root = policy.realRoot
        if (!Files.isDirectory(root, NOFOLLOW_LINKS))
            throw WorkspaceException(WorkspaceError.PathRejected(null))
        val entries = mutableListOf<FileEntry>()
        Files.newDirectoryStream(root).use { children ->
            for (child in children) {
                val id = PackId.parse(child.fileName.toString()) ?: continue
                val metadata = snapshot[id]
                val kind = when {
                    Files.isDirectory(child, NOFOLLOW_LINKS) &&
                            Files.isRegularFile(child.resolve("pack.mcmeta"), NOFOLLOW_LINKS) ->
                        PackKind.DIRECTORY

                    metadata != null &&
                            id.value.endsWith(".zip") &&
                            Files.isRegularFile(child, NOFOLLOW_LINKS) ->
                        PackKind.ZIP

                    else -> continue
                }
                if (entries.size >= WorkspaceProtocol.MAX_ENTRIES) throw WorkspaceException(
                    WorkspaceError.TooLarge(WorkspaceProtocol.MAX_ENTRIES.toLong())
                )
                entries += FileEntry(
                    path = WorkspacePath.packRoot(id),
                    name = id.value,
                    kind = EntryKind.DIRECTORY,
                    packKind = kind,
                    readOnly = kind == PackKind.ZIP || !Files.isWritable(child),
                    lastModifiedMillis = Files.getLastModifiedTime(child, NOFOLLOW_LINKS)
                            .toMillis(),
                    description = metadata?.description,
                    compatible = metadata?.compatible ?: true,
                    enabled = metadata?.enabled ?: false,
                )
            }
        }
        return entries.sortedBy { it.name }
    }

}
