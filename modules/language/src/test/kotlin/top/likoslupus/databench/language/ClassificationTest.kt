package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackFormat
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.document.VersionedResourceLayout
import top.likoslupus.databench.language.semantic.ResourceId

class DataPackFileClassifierTest {

    private val classifier = DataPackFileClassifier()

    @Test
    fun singular26_1_2ResourceFoldersAreRecognised() {
        assertKind(
            "data/demo/function/main.mcfunction",
            LanguageId.MCFUNCTION,
            ResourceKind.FUNCTION
        )
        assertKind("data/demo/advancement/root.json", LanguageId.JSON, ResourceKind.ADVANCEMENT)
        assertKind("data/demo/recipe/stone.json", LanguageId.JSON, ResourceKind.RECIPE)
        assertKind("data/demo/loot_table/chest.json", LanguageId.JSON, ResourceKind.LOOT_TABLE)
        assertKind("data/demo/predicate/check.json", LanguageId.JSON, ResourceKind.PREDICATE)
        assertKind("data/demo/item_modifier/glow.json", LanguageId.JSON, ResourceKind.ITEM_MODIFIER)
    }

    @Test
    fun functionTagIsClassifiedAsTag() {
        val descriptor = classify("data/demo/tags/function/load.json")
        assertEquals(ResourceKind.FUNCTION, descriptor.kind)
        assertTrue(descriptor.isTag)
        assertEquals("demo", descriptor.namespace)
        assertEquals("load", descriptor.resourcePath)
    }

    @Test
    fun legacyPluralFoldersAreUnknownForCurrentProfile() {
        val descriptor = classify("data/demo/advancements/root.json")
        assertEquals(ResourceKind.UNKNOWN, descriptor.kind)
        assertFalse(descriptor.isSupportedDataResource)
    }

    @Test
    fun packMetadataIsClassifiedWithoutNamespace() {
        val descriptor = classify("pack.mcmeta")
        assertEquals(ResourceKind.PACK_METADATA, descriptor.kind)
        assertEquals(LanguageId.JSON, descriptor.language)
        assertNull(descriptor.namespace)
    }

    @Test
    fun unknownJsonStillUsesJsonLanguage() {
        val descriptor = classify("assets/demo/lang/en_us.json")
        assertEquals(ResourceKind.UNKNOWN, descriptor.kind)
        assertEquals(LanguageId.JSON, descriptor.language)
    }

    @Test
    fun dottedDirectoriesKeepTheirDots() {
        val descriptor = classify("data/demo/function/group.a/tick.mcfunction")
        assertEquals("demo:group.a/tick", descriptor.resourceId)
    }

    @Test
    fun layoutIsBoundToTheCurrentProfile() {
        assertNotNull(VersionedResourceLayout.forProfile(MinecraftVersionProfile.CURRENT_26_1_2))
        assertNull(
            VersionedResourceLayout.forProfile(
                MinecraftVersionProfile(
                    minecraftVersion = "1.21.4",
                    dataPackFormat = PackFormat(61),
                    resourcePackFormat = PackFormat(46),
                )
            )
        )
    }

    private fun assertKind(path: String, language: LanguageId, kind: ResourceKind) {
        val descriptor = classify(path)
        assertEquals(language, descriptor.language, path)
        assertEquals(kind, descriptor.kind, path)
        assertFalse(descriptor.isTag, path)
    }

    private fun classify(path: String) =
        classifier.classify(
            WorkspacePath.parse(requireNotNull(PackId.parse("pack")), path)!!
        )

}

class ResourceIdTest {

    @Test
    fun defaultNamespaceIsMinecraft() {
        assertEquals("minecraft:stone", ResourceId.parse("stone")?.canonical)
        assertEquals("demo:foo/bar", ResourceId.parse("demo:foo/bar")?.canonical)
    }

    @Test
    fun invalidIdentifiersAreRejected() {
        assertNull(ResourceId.parse(""))
        assertNull(ResourceId.parse(":"))
        assertNull(ResourceId.parse("Demo:foo"))
        assertNull(ResourceId.parse("demo:"))
        assertNull(ResourceId.parse("demo:foo bar"))
        assertNull(ResourceId.parse("demo:foo:bar"))
        assertNull(ResourceId.parse(" demo:foo"))
    }

    @Test
    fun nestedPathsAndAllowedCharactersAreAccepted() {
        assertEquals("demo:a/b_c.d-e", ResourceId.parse("demo:a/b_c.d-e")?.canonical)
        assertEquals("a.b-c:d/e", ResourceId.parse("a.b-c:d/e")?.canonical)
    }

}
