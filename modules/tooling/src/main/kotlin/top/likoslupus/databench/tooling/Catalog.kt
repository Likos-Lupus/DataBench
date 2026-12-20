package top.likoslupus.databench.tooling

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.language.runtime.CommandTreeSnapshot
import top.likoslupus.databench.language.runtime.EnabledPackSnapshot
import top.likoslupus.databench.language.runtime.RegistrySnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.language.schema.SchemaProvenance
import top.likoslupus.databench.language.semantic.ResourceId
import java.nio.file.Path
import java.security.MessageDigest

internal object Catalog {

    private const val FORMAT = 1
    private const val MAX_CATALOG = 16 * 1024 * 1024

    fun generate(
        version: String,
        source: String,
        revision: String,
        license: String,
        report: Path,
        definitions: List<Path>,
    ): JsonObject {
        require(version.isNotBlank())
        val provenance =
            SchemaProvenance(source, revision, license, "MCDoc subset", generated = true)
        val contents = report.readTextBounded(MAX_CATALOG)
        val registries = Json.parse(contents).mapValues { (id, value) ->
            requireCanonical(id)
            val keys = value.obj()["entries"].obj().keys
            keys.forEach(::requireCanonical)
            keys.sorted()
        }.toSortedMap()
        require(registries.isNotEmpty()) { "Empty vanilla registry report" }
        val inputs = sortedMapOf<String, String>()
        val schemas = sortedMapOf<String, JsonObject>()
        var budget = MAX_CATALOG
        for (file in definitions) {
            val name = file.fileName.toString()
            require(name !in inputs) { "Duplicate MCDoc input: $name" }
            val text = file.readTextBounded(minOf(MAX_FILE, budget))
            budget -= text.encodeToByteArray().size
            inputs[name] = digest(text)
            val converted = try {
                Mcdoc(text, provenance.copy(notes = name)).convert()
            } catch (failure: IllegalArgumentException) {
                throw IllegalArgumentException("$name: " + failure.message, failure)
            }
            for (definition in converted) {
                val id = definition.id.value
                require(id !in schemas) { "Duplicate schema identifier: $id" }
                schemas[id] = definition.schema.catalogValue()
            }
        }
        return mapOf(
            "format" to FORMAT,
            "minecraft" to version,
            "vanilla" to mapOf(
                "report" to report.fileName.toString(),
                "sha256" to digest(contents)
            ),
            "mcdoc" to mapOf(
                "source" to source,
                "revision" to revision,
                "license" to license,
                "sha256" to inputs,
            ),
            "registries" to registries,
            "schemas" to schemas,
        )
    }

    fun load(path: Path): JsonObject =
        Json.parse(path.readTextBounded(MAX_CATALOG)).also {
            require(it.integer("format") == FORMAT) { "Unsupported catalog version" }
            require(it.string("minecraft").isNotBlank())
            it["registries"].obj()
            it["schemas"].obj()
        }

    fun runtime(catalog: JsonObject, profile: MinecraftVersionProfile): RuntimeLanguageSnapshot {
        val version = catalog.string("minecraft")
        require(version == profile.minecraftVersion) {
            "Registry report targets a different Minecraft version"
        }
        val registries = catalog["registries"].obj().mapValues { (id, entries) ->
            requireCanonical(id)
            val keys = requireNotNull(entries as? List<*>).map { requireCanonical(it as String) }
            RegistrySnapshot.of(id, keys)
        }
        return RuntimeLanguageSnapshot.of(
            generation = 0,
            minecraftVersion = version,
            dataPackFormat = profile.dataPackFormat,
            registries = registries,
            enabledPacks = EnabledPackSnapshot.UNKNOWN,
            commandTree = CommandTreeSnapshot.UNKNOWN,
            capturedAtEpochMillis = 0,
            features = setOf("registries"),
        )
    }

    fun diff(before: JsonObject, after: JsonObject): JsonObject {
        val old = before["registries"].obj()
        val new = after["registries"].obj()
        val common = old.keys.intersect(new.keys)
        val entries = common.sorted().filter { old[it] != new[it] }.associateWith { id ->
            val left = (old[id] as List<*>).toSet()
            val right = (new[id] as List<*>).toSet()
            mapOf("added" to (right - left), "removed" to (left - right))
        }
        return mapOf(
            "from" to before.string("minecraft"),
            "to" to after.string("minecraft"),
            "registries" to changes(old, new),
            "entries" to entries,
            "schemas" to changes(before["schemas"].obj(), after["schemas"].obj()),
        )
    }

    private fun changes(left: JsonObject, right: JsonObject): JsonObject =
        mapOf(
            "added" to (right.keys - left.keys).sorted(),
            "removed" to (left.keys - right.keys).sorted(),
            "changed" to left.keys.intersect(right.keys).filter { left[it] != right[it] }.sorted(),
        )

    private fun requireCanonical(id: String): String {
        require(ResourceId.parse(id)?.canonical == id) { "Invalid registry ID: $id" }
        return id
    }

    private fun digest(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).toHexString()

}
