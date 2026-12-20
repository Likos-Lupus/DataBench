package top.likoslupus.databench.tooling

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.language.schema.*
import java.nio.file.Files
import java.nio.file.Path

class CatalogTest {

    @TempDir
    lateinit var directory: Path

    @Test
    fun recordsProvenanceAndDiffsRemovedAndChangedResources() {
        val report = directory.resolve("registries.json")
        val types = directory.resolve("resources.mcdoc")
        fun generate(version: String, revision: String) =
            Catalog.generate(version, "fixture", revision, "CC0", report, listOf(types))
        Files.writeString(
            report,
            """{
            "minecraft:item":{"entries":{"minecraft:stone": {"protocol_id":1}}},
            "minecraft:old":{"entries":{}}
        }""",
        )
        Files.writeString(types, "struct Recipe { name: string }\nstruct Old {}")
        val before = generate("26.1.2", "v1")
        Files.writeString(
            report,
            """{"minecraft:item":{"entries":{"minecraft:carrot": {"protocol_id":2}}}}"""
        )
        Files.writeString(types, "struct Recipe { name: string, count?: int }\nstruct New {}")
        val after = generate("26.2", "v2")
        assertEquals("v2", after["mcdoc"].obj()["revision"])
        assertNotEquals(before["vanilla"], after["vanilla"])
        val diff = Catalog.diff(before, after)
        assertEquals(listOf("minecraft:old"), diff["registries"].obj()["removed"])
        assertEquals(listOf("Recipe"), diff["schemas"].obj()["changed"])
        assertEquals(listOf("Old"), diff["schemas"].obj()["removed"])
        assertEquals(listOf("New"), diff["schemas"].obj()["added"])
        assertEquals(
            setOf("minecraft:carrot"),
            diff["entries"].obj()["minecraft:item"].obj()["added"]
        )
        val path = Files.writeString(directory.resolve("catalog.json"), Json.encode(after))
        val loaded = Catalog.load(path)
        val runtime = Catalog.runtime(loaded, MinecraftVersionProfile.CURRENT_26_2)
        assertEquals(setOf("minecraft:carrot"), runtime.registry("minecraft:item")?.entries)
        assertThrows(IllegalArgumentException::class.java) {
            Catalog.runtime(loaded, MinecraftVersionProfile.CURRENT_26_1_2)
        }
    }

    @Test
    fun convertsMcdocToLanguageNodesAndRejectsUnresolvedOrUnrepresentableDefinitions() {
        val provenance = SchemaProvenance("fixture", "1", "CC0", "", generated = true)
        val source = """
            /// Resource
            struct Recipe {
              label?: string,
              items: [Entry],
              mode: ("any" | "all"),
            }
            type Entry = struct { id: string }
        """.trimIndent()
        val definitions = Mcdoc(source, provenance).convert()
        val recipe = definitions.first().schema as ObjectSchema
        assertEquals(setOf("items", "mode"), recipe.required)
        assertEquals(
            ReferenceSchema(SchemaId("Entry")),
            (recipe.properties["items"] as ArraySchema).items
        )
        assertEquals(2, (recipe.properties["mode"] as UnionSchema).alternatives.size)
        for (invalid in listOf(
            "type Unknown = Missing",
            "struct Test { id: #[id] string }",
            "type Size = int @ 0..",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                Mcdoc(invalid, provenance).convert()
            }
        }
    }

}
