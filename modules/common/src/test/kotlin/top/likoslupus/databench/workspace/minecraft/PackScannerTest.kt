package top.likoslupus.databench.workspace.minecraft

import net.minecraft.world.level.validation.DirectoryValidator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.model.PackKind
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.PathMatcher
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackScannerTest {

    @TempDir
    lateinit var root: Path

    @Test
    fun discoversDirectoryAndZipPacks() {
        val directoryPack = root.resolve("directory-pack")
        Files.createDirectories(directoryPack)
        Files.writeString(
            directoryPack.resolve("pack.mcmeta"),
            """{"pack":{"pack_format":101,"description":"directory"}}""",
        )

        val zipPack = root.resolve("zip-pack.zip")
        ZipOutputStream(Files.newOutputStream(zipPack)).use { output ->
            output.putNextEntry(ZipEntry("pack.mcmeta"))
            output.write("""{"pack":{"pack_format":101,"description":"zip"}}""".toByteArray())
            output.closeEntry()
        }

        val scanner = PackScanner(
            root = root,
            validator = DirectoryValidator(PathMatcher { false }),
        )
        val packs = scanner.listPacks()
        assertEquals(2, packs.size)
        assertTrue(packs.any { it.name == "directory-pack" && it.packKind == PackKind.DIRECTORY })
        assertTrue(packs.any { it.name == "zip-pack.zip" && it.packKind == PackKind.ZIP })
    }

}
