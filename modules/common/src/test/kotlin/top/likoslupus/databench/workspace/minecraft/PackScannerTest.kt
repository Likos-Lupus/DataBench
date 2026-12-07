package top.likoslupus.databench.workspace.minecraft

import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import net.minecraft.SharedConstants
import net.minecraft.server.Bootstrap
import net.minecraft.server.packs.metadata.pack.PackMetadataSection
import net.minecraft.world.level.validation.DirectoryValidator
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.application.workspace.NewFileTemplates
import top.likoslupus.databench.core.workspace.model.PackKind
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackScannerTest {

    companion object {

        @JvmStatic
        @BeforeAll
        fun bootstrapMinecraft() {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }

    }

    @TempDir
    lateinit var root: Path

    @Test
    fun discoversDirectoryAndZipPacks() {
        val directoryPack = root.resolve("directory-pack")
        Files.createDirectories(directoryPack)
        Files.writeString(
            directoryPack.resolve("pack.mcmeta"),
            /* language=JSON */ """{"pack":{"pack_format":80,"description":"directory"}}""",
        )

        val zipPack = root.resolve("zip-pack.zip")
        ZipOutputStream(Files.newOutputStream(zipPack)).use { output ->
            output.putNextEntry(ZipEntry("pack.mcmeta"))
            output.write(/* language=JSON */ """{"pack":{"pack_format":80,"description":"zip"}}""".toByteArray())
            output.closeEntry()
        }

        val scanner = PackScanner(
            root = root,
            validator = DirectoryValidator { false },
        )
        val packs = scanner.listPacks()
        assertEquals(2, packs.size)
        assertTrue(packs.any { it.name == "directory-pack" && it.packKind == PackKind.DIRECTORY })
        assertTrue(packs.any { it.name == "zip-pack.zip" && it.packKind == PackKind.ZIP })
        assertEquals(null, packs.first { it.name == "directory-pack" }.metadataError)
        assertFalse(packs.first { it.name == "directory-pack" }.compatible)
    }

    @Test
    fun discoversModernMetadataWithArrayFormatAndComponentDescription() {
        val directoryPack = root.resolve("modern-pack")
        Files.createDirectories(directoryPack)
        Files.writeString(
            directoryPack.resolve("pack.mcmeta"),
            /* language=JSON */
            """{"pack":{"description":{"text":"modern"},"min_format":[101,1],"max_format":[101,1]}}""",
        )

        val zipPack = root.resolve("modern.zip")
        ZipOutputStream(Files.newOutputStream(zipPack)).use { output ->
            output.putNextEntry(ZipEntry("pack.mcmeta"))
            output.write(
                /* language=JSON */ """{"pack":{"description":["one","two"],"min_format":101,"max_format":[101,1]}}"""
                        .toByteArray()
            )
            output.closeEntry()
        }

        val packs = PackScanner(
            root = root,
            validator = DirectoryValidator { false },
        ).listPacks()

        val directory = packs.first { it.name == "modern-pack" }
        assertEquals("modern", directory.description)
        assertTrue(directory.compatible)
        assertEquals(null, directory.metadataError)

        val zip = packs.first { it.name == "modern.zip" }
        assertEquals("onetwo", zip.description)
        assertTrue(zip.compatible)
        assertTrue(zip.readOnly)
        assertEquals(PackKind.ZIP, zip.packKind)
    }

    @Test
    fun generatedTemplateIsAcceptedByRuntimeCodec() {
        val template = NewFileTemplates.packMcmeta()
        val pack = JsonParser.parseString(template).asJsonObject.getAsJsonObject("pack")
        val parsed = PackMetadataSection.SERVER_TYPE.codec().parse(JsonOps.INSTANCE, pack)

        assertTrue(parsed.result().isPresent)
        val section = parsed.result().get()
        assertEquals(101, section.supportedFormats().minInclusive().major())
        assertEquals(1, section.supportedFormats().minInclusive().minor())
        assertEquals(101, section.supportedFormats().maxInclusive().major())
        assertEquals(1, section.supportedFormats().maxInclusive().minor())
    }

    @Test
    fun keepsMalformedMetadataVisibleWithDiagnostic() {
        val broken = root.resolve("broken-pack")
        Files.createDirectories(broken)
        Files.writeString(broken.resolve("pack.mcmeta"), """{"pack":""")

        val packs = PackScanner(
            root = root,
            validator = DirectoryValidator { false },
        ).listPacks()

        val entry = packs.firstOrNull { it.name == "broken-pack" }
        assertNotNull(entry)
        assertEquals(false, entry!!.compatible)
        assertNotNull(entry.metadataError)
    }

}
