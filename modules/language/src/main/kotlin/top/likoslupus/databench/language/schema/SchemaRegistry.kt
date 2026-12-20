package top.likoslupus.databench.language.schema

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.document.ResourceKind

data class ResourceSchemaKey(
    val kind: ResourceKind,
    val isTag: Boolean,
)

class SchemaRegistry private constructor(
    val profile: MinecraftVersionProfile,
    private val definitions: Map<SchemaId, SchemaDefinition>,
    private val resourceSchemas: Map<ResourceSchemaKey, SchemaId>,
) {

    fun definition(id: SchemaId): SchemaDefinition? =
        definitions[id]

    fun definitionFor(descriptor: ResourceFileDescriptor): SchemaDefinition? {
        val id = resourceSchemas[ResourceSchemaKey(descriptor.kind, descriptor.isTag)]
            ?: return null
        return definitions[id]
    }

    fun allDefinitions(): List<SchemaDefinition> =
        definitions.values.sortedBy { it.id.value }

    fun supportedKeys(): Set<ResourceSchemaKey> =
        resourceSchemas.keys.toSet()

    companion object {

        fun of(
            profile: MinecraftVersionProfile,
            definitions: List<SchemaDefinition>,
            resources: Map<ResourceSchemaKey, SchemaId>,
        ): SchemaRegistry {
            val byId = definitions.associateBy { it.id }
            require(byId.size == definitions.size) { "duplicate schema definition id" }
            resources.forEach { (key, id) ->
                require(id in byId) { "resource schema $key references missing definition $id" }
            }
            return SchemaRegistry(profile, byId, resources.toMap())
        }

        fun forProfile(profile: MinecraftVersionProfile): SchemaRegistry =
            MinecraftResourceSchemas.registry(profile)

        fun minecraft262(): SchemaRegistry =
            forProfile(MinecraftVersionProfile.CURRENT_26_2)

        fun current(): SchemaRegistry =
            MinecraftResourceSchemas.registry()

    }

}
