package top.likoslupus.databench.workspace.minecraft

import com.google.gson.JsonParser
import net.minecraft.server.packs.FilePackResources
import net.minecraft.server.packs.PathPackResources
import net.minecraft.server.packs.repository.FolderRepositorySource
import net.minecraft.world.level.validation.DirectoryValidator
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.workspace.PackCatalog
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.zip.ZipFile

class PackScanner(
    private val root: Path,
    private val validator: DirectoryValidator,
) : PackCatalog {

    override fun listPacks(): List<FileEntry> {
        val result = ArrayList<FileEntry>()
        try {
            FolderRepositorySource.discoverPacks(root, validator) { path, supplier ->
                if (Files.isSymbolicLink(path)) return@discoverPacks
                val name = path.fileName.toString()
                val packId = PackId.parse(name) ?: return@discoverPacks
                val kind = when (supplier) {
                    is PathPackResources.PathResourcesSupplier -> PackKind.DIRECTORY
                    is FilePackResources.FileResourcesSupplier -> PackKind.ZIP
                    else -> return@discoverPacks
                }
                val metadata = readMetadata(path, kind) ?: return@discoverPacks

                result += FileEntry(
                    path = WorkspacePath.packRoot(packId),
                    name = name,
                    kind = EntryKind.DIRECTORY,
                    packKind = kind,
                    readOnly = kind == PackKind.ZIP || !Files.isWritable(path),
                    lastModifiedMillis = try {
                        Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis()
                    } catch (_: Exception) {
                        0L
                    },
                    description = metadata.description,
                    compatible = true,
                )
            }
        } catch (_: java.nio.file.NoSuchFileException) {
            return emptyList()
        } catch (_: java.io.IOException) {
            return emptyList()
        }
        return result
    }

    private fun readMetadata(path: Path, kind: PackKind): Metadata? {
        val bytes = try {
            when (kind) {
                PackKind.DIRECTORY -> Files.newInputStream(path.resolve("pack.mcmeta"))
                        .use { input ->
                            input.readNBytes((MAX_METADATA_SIZE + 1L).toInt())
                        }

                PackKind.ZIP -> ZipFile(path.toFile()).use { zip ->
                    val entry = zip.getEntry("pack.mcmeta") ?: return null
                    zip.getInputStream(entry).use { input ->
                        if (entry.size > MAX_METADATA_SIZE) return null
                        input.readNBytes((MAX_METADATA_SIZE + 1L).toInt())
                    }
                }
            }
        } catch (_: Exception) {
            return null
        }
        if (bytes.size > MAX_METADATA_SIZE) return null

        return try {
            val rootObject = JsonParser.parseString(
                String(bytes, StandardCharsets.UTF_8)
            ).asJsonObject
            val pack = rootObject.getAsJsonObject("pack") ?: return null
            pack.get("pack_format")?.asInt ?: return null
            val description = pack.get("description")?.let {
                if (it.isJsonPrimitive) it.asString else ""
            } ?: ""
            Metadata(description)
        } catch (_: Exception) {
            null
        }
    }

    private data class Metadata(val description: String)

    companion object {

        private const val MAX_METADATA_SIZE = 1L * 1024L * 1024L

    }

}
