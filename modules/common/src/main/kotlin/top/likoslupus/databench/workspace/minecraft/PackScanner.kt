package top.likoslupus.databench.workspace.minecraft

import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import net.minecraft.server.packs.FilePackResources
import net.minecraft.server.packs.PathPackResources
import net.minecraft.server.packs.metadata.pack.PackMetadataSection
import net.minecraft.server.packs.repository.FolderRepositorySource
import net.minecraft.world.level.validation.DirectoryValidator
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.workspace.PackCatalog
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.util.zip.ZipFile

class PackScanner(
    private val root: Path,
    private val validator: DirectoryValidator,
    private val profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
) : PackCatalog {

    override fun listPacks(): List<FileEntry> {
        val result = ArrayList<FileEntry>()
        try {
            FolderRepositorySource.discoverPacks(root, validator) { path, supplier ->
                if (Files.isSymbolicLink(path))
                    return@discoverPacks

                val name = path.fileName.toString()
                val packId = PackId.parse(name)
                    ?: return@discoverPacks

                val kind = when (supplier) {
                    is PathPackResources.PathResourcesSupplier -> PackKind.DIRECTORY
                    is FilePackResources.FileResourcesSupplier -> PackKind.ZIP
                    else -> return@discoverPacks
                }

                val metadata = readMetadata(path, kind)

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
                    description = metadata.metadata?.description,
                    compatible = metadata.metadata?.let(profile::isCompatible) ?: false,
                    metadataError = metadata.problem,
                    supportedFormats = metadata.metadata?.supportedFormats,
                )
            }
        } catch (_: NoSuchFileException) {
            return emptyList()
        } catch (_: IOException) {
            return emptyList()
        }
        return result
    }

    private fun readMetadata(path: Path, kind: PackKind): MetadataRead {
        val bytes = try {
            when (kind) {
                PackKind.DIRECTORY ->
                    Files.newInputStream(path.resolve("pack.mcmeta"), LinkOption.NOFOLLOW_LINKS)
                            .use { input ->
                                input.readNBytes((MAX_METADATA_SIZE + 1L).toInt())
                            }

                PackKind.ZIP ->
                    ZipFile(path.toFile()).use { zip ->
                        val entry = zip.getEntry("pack.mcmeta")
                            ?: return MetadataRead.Invalid("pack.mcmeta is missing")
                        zip.getInputStream(entry).use { input ->
                            if (entry.size > MAX_METADATA_SIZE) {
                                return MetadataRead.Invalid("pack.mcmeta is too large")
                            }
                            input.readNBytes((MAX_METADATA_SIZE + 1L).toInt())
                        }
                    }
            }
        } catch (_: Exception) {
            return MetadataRead.Invalid("pack.mcmeta could not be read")
        }

        if (bytes.size > MAX_METADATA_SIZE) {
            return MetadataRead.Invalid("pack.mcmeta is too large")
        }

        return try {
            val rootObject = JsonParser.parseString(
                String(bytes, StandardCharsets.UTF_8)
            ).asJsonObject
            val pack = rootObject.getAsJsonObject("pack")
                ?: return MetadataRead.Invalid("pack object is missing")
            val parsed = PackMetadataSection.SERVER_TYPE.codec()
                    .parse(JsonOps.INSTANCE, pack)
            val section = parsed.result().orElse(null)
                ?: return MetadataRead.Invalid(
                    parsed.error().map { it.message() }.orElse("pack metadata is invalid")
                )
            val range = section.supportedFormats()
            val metadata = PackMetadata(
                description = section.description().string,
                supportedFormats = PackFormatRange(
                    min = range.minInclusive().toPackFormat(),
                    max = range.maxInclusive().toPackFormat(),
                ),
                legacyPackFormat = if (hasModernFormatFields(pack)) {
                    null
                } else {
                    pack.get("pack_format")
                            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                            ?.asInt
                },
            )
            MetadataRead.Valid(metadata)
        } catch (exception: Exception) {
            MetadataRead.Invalid(exception.message ?: "pack metadata could not be parsed")
        }
    }

    private fun hasModernFormatFields(pack: com.google.gson.JsonObject): Boolean =
        pack.has("min_format")
                || pack.has("max_format")
                || pack.has("supported_formats")

    private fun net.minecraft.server.packs.metadata.pack.PackFormat.toPackFormat(): PackFormat =
        PackFormat(major = major(), minor = minor())

    private sealed interface MetadataRead {

        val metadata: PackMetadata?

        val problem: String?

        data class Valid(
            override val metadata: PackMetadata,
        ) : MetadataRead {

            override val problem: String? = null

        }

        data class Invalid(
            override val problem: String,
        ) : MetadataRead {

            override val metadata: PackMetadata? = null

        }

    }

    companion object {

        private const val MAX_METADATA_SIZE = 1L * 1024L * 1024L

    }

}
