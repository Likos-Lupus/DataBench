package top.likoslupus.databench.tooling

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExternalPackTest {

    @TempDir
    lateinit var folder: Path

    @Test
    fun exampleAndBinaryFilesRoundTripWithoutExportingEditorState() {
        val pack = folder.resolve("source")
        val zip = folder.resolve("pack.zip")
        val target = folder.resolve("destination")
        ExternalPack.example("example").extract(pack)
        val bytes = byteArrayOf(-1, 0, 1)
        Files.write(pack.resolve("pack.png"), bytes)
        Files.writeString(Files.createDirectory(pack.resolve(".git")).resolve("config"), "private")
        ExternalPack.folder(pack).export(zip)
        val loaded = ExternalPack.zip(zip)
        assertTrue(PackProject(loaded).diagnostics.isEmpty())
        loaded.extract(target)
        assertArrayEquals(bytes, Files.readAllBytes(target.resolve("pack.png")))
        assertFalse(Files.exists(target.resolve(".git")))
        assertTrue(
            Files.readString(target.resolve("data/minecraft/tags/function/load.json"))
                    .contains("example:load")
        )
        assertThrows(IllegalArgumentException::class.java) { loaded.extract(target) }
        assertThrows(IllegalArgumentException::class.java) { loaded.export(zip) }
    }

    @Test
    fun rejectsTraversalAlternateCaseReservedPathsAndZipBombBeforeExtraction() {
        for ((n, paths) in listOf(
            listOf("../escaped"),
            listOf("/outside"),
            listOf("dir\\escaped"),
            listOf("C:escaped"),
            listOf("Data/a", "data/b"),
            listOf("data/f", "data/f/x"),
            listOf(".git/hooks/sample"),
            listOf("a/NUL.json"),
            listOf("data/huge"),
        ).withIndex()) {
            val zip = folder.resolve("$n.zip")
            ZipOutputStream(Files.newOutputStream(zip)).use { stream ->
                for (path in listOf("pack.mcmeta") + paths) {
                    stream.putNextEntry(ZipEntry(path))
                    if (path == "data/huge") stream.write(ByteArray(MAX_FILE + 1))
                    stream.closeEntry()
                }
            }
            val target = folder.resolve("output")
            assertThrows(IllegalArgumentException::class.java) {
                ExternalPack.zip(zip).extract(target)
            }
            assertFalse(Files.exists(target))
            assertFalse(Files.exists(folder.resolve("escaped")))
        }
    }

    @Test
    fun rejectsLinkToOutsideThePack() {
        val pack = folder.resolve("source")
        ExternalPack.example("a").extract(pack)
        val secret = Files.writeString(folder.resolve("secret"), "outside")
        Files.createSymbolicLink(pack.resolve("data/secret.json"), secret)
        assertThrows(RuntimeException::class.java) { ExternalPack.folder(pack) }
    }

    @Test
    fun validatesBothProfilesAndRestrictsGitReportsToNulDelimitedPaths() {
        for (profile in MinecraftVersionProfile.supported) {
            val version = profile.minecraftVersion
            val path = folder.resolve(version)
            val args = listOf("--minecraft", version)
            val report = ByteArrayOutputStream()
            val output = PrintStream(report)
            fun command(name: String, input: String = ""): Int =
                runTool(args + listOf(name, path.toString()), input.byteInputStream(), output)
            runTool(args + listOf("new", path.toString(), "example"), "".byteInputStream(), output)
            assertEquals(0, command("validate"))
            val tag = "data/minecraft/tags/function/load.json"
            Files.writeString(path.resolve(tag), "{!")
            assertEquals(1, command("validate"))
            assertEquals(0, command("validate-changed", "pack.mcmeta\u0000"))
            assertEquals(1, command("validate-changed", "$tag\u0000"))
            assertThrows(IllegalArgumentException::class.java) {
                command("validate-changed", "../other.json\u0000")
            }
            assertTrue(report.toString().contains(tag))
        }
    }

}
