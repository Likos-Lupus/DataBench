package top.likoslupus.databench.paper

import io.papermc.paper.datapack.Datapack
import io.papermc.paper.datapack.DatapackManager
import io.papermc.paper.datapack.DatapackSource
import net.kyori.adventure.text.Component
import org.bukkit.FeatureFlag
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.model.PackKind
import java.nio.file.Files
import java.nio.file.Path

class PaperPackCatalogTest {

    @TempDir
    lateinit var level: Path

    @Test
    fun capturesPaperMetadataOnlyForWorldFilesAndAllowsNewUnloadedDirectories() {
        val root = Files.createDirectory(level.resolve("datapacks"))
        for (name in listOf("test", "new")) {
            Files.writeString(
                Files.createDirectory(root.resolve(name)).resolve("pack.mcmeta"),
                "{}"
            )
        }
        Files.createDirectory(root.resolve("unrelated"))
        Files.createFile(root.resolve("archive.zip"))
        Files.createFile(root.resolve("plugin.zip"))
        Files.createSymbolicLink(root.resolve("linked"), root.resolve("test"))
        val catalog = PaperPackCatalog(level)
        val pack = Pack("file/test", enabled = true)
        catalog.capture(
            Packs(
                listOf(
                    pack,
                    Pack("file/archive.zip"),
                    Pack("file/plugin.zip", DatapackSource.PLUGIN),
                    Pack("file/linked"),
                    Pack("file/../test"),
                    Pack("file/missing"),
                )
            )
        )
        pack.isEnabled = false
        val entries = catalog.listPacks().associateBy { it.name }
        assertEquals(setOf("test", "new", "archive.zip"), entries.keys)
        assertEquals(true, entries.getValue("test").enabled)
        assertEquals("示例", entries.getValue("test").description)
        assertEquals(false, entries.getValue("new").enabled)
        assertEquals(PackKind.ZIP, entries.getValue("archive.zip").packKind)
        assertTrue(entries.getValue("archive.zip").readOnly)
        catalog.capture(Packs(listOf(pack)))
        assertEquals(false, catalog.listPacks().single { it.name == "test" }.enabled)
    }

    @Test
    fun rejectsSymlinkedRootAndMetadata() {
        val outside = Files.createDirectory(level.resolve("outside"))
        val root = level.resolve("datapacks")
        Files.createSymbolicLink(root, outside)
        assertThrows(IllegalArgumentException::class.java) { PaperPackCatalog(level) }
        Files.delete(root)
        val pack = Files.createDirectories(root.resolve("test"))
        Files.createSymbolicLink(
            pack.resolve("pack.mcmeta"),
            Files.createFile(outside.resolve("pack.mcmeta"))
        )
        assertTrue(PaperPackCatalog(level).listPacks().isEmpty())
    }

    private class Packs(
        private val packs: List<Datapack>,
    ) : DatapackManager {

        override fun getPacks() =
            packs

        override fun getEnabledPacks() =
            packs.filter { it.isEnabled }

        override fun getPack(name: String) =
            packs.find { it.name == name }

        override fun refreshPacks() =
            error("Server discovery is not part of catalog capture")

    }

    private class Pack(
        private val name: String,
        private val source: DatapackSource = DatapackSource.WORLD,
        private var enabled: Boolean = false,
    ) : Datapack {

        override fun getName() =
            name

        override fun getSource() =
            source

        override fun getTitle() =
            Component.text(name)

        override fun getDescription() =
            Component.text("示例")

        override fun getRequiredFeatures() =
            emptySet<FeatureFlag>()

        override fun isRequired() = false

        override fun getCompatibility() =
            Datapack.Compatibility.COMPATIBLE

        override fun computeDisplayName() =
            title

        override fun isEnabled() =
            enabled

        override fun setEnabled(enabled: Boolean) {
            this.enabled = enabled
        }

    }

}
