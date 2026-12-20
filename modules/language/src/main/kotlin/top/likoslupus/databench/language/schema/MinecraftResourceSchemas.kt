package top.likoslupus.databench.language.schema

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.semantic.SymbolKind

object MinecraftResourceSchemas {

    private fun packFormat(profile: MinecraftVersionProfile): SchemaNode =
        UnionSchema(
            alternatives = listOf(
                ArraySchema(
                    items = NumberSchema(integer = true, minimum = 0.0),
                    minItems = 2,
                    maxItems = 2,
                ),
                NumberSchema(integer = true, minimum = 0.0),
            ),
            documentation = SchemaDocumentation(
                summary = "A pack format, either a number or a [major, minor] pair.",
                examples = listOf(
                    "[${profile.dataPackFormat.major}, ${profile.dataPackFormat.minor}]"
                ),
            ),
        )

    private fun packMetadata(profile: MinecraftVersionProfile): SchemaNode =
        ObjectSchema(
            properties = mapOf(
                "pack" to ObjectSchema(
                    properties = mapOf(
                        "description" to UnionSchema(
                            alternatives = listOf(
                                StringSchema(),
                                ArraySchema(minItems = 1),
                                ObjectSchema(allowUnknownProperties = true),
                            ),
                            documentation = SchemaDocumentation(
                                summary = "Pack description text or text component.",
                            ),
                        ),
                        "min_format" to packFormat(profile),
                        "max_format" to packFormat(profile),
                        "supported_formats" to UnionSchema(
                            alternatives = listOf(
                                ArraySchema(items = packFormat(profile)),
                                ObjectSchema(allowUnknownProperties = true),
                            ),
                            documentation = SchemaDocumentation(
                                summary = "Formats accepted by this pack.",
                            ),
                        ),
                        "pack_format" to NumberSchema(integer = true, minimum = 0.0),
                    ),
                    required = setOf("description"),
                    allowUnknownProperties = true,
                    documentation = SchemaDocumentation(
                        summary = "Data pack metadata.",
                        externalReference = "PackMetadataSection.SERVER_TYPE",
                    ),
                ),
            ),
            required = setOf("pack"),
            allowUnknownProperties = true,
            documentation = SchemaDocumentation(
                summary = "A pack.mcmeta document.",
                examples = listOf(packExample(profile)),
            ),
        )

    private fun packExample(profile: MinecraftVersionProfile): String {
        val format = profile.dataPackFormat
        val version = "[${format.major},${format.minor}]"
        return """{"pack":{"description":"Example","min_format":$version,"max_format":$version}}"""
    }

    private fun functionTag(): SchemaNode =
        ObjectSchema(
            properties = mapOf(
                "values" to ArraySchema(
                    items = UnionSchema(
                        alternatives = listOf(
                            StringSchema(
                                resource = ResourceReferenceSchema(
                                    expectedKind = SymbolKind.FUNCTION,
                                    acceptsTag = true,
                                ),
                            ),
                            ObjectSchema(
                                properties = mapOf(
                                    "id" to StringSchema(
                                        resource = ResourceReferenceSchema(
                                            expectedKind = SymbolKind.FUNCTION,
                                            acceptsTag = true,
                                        )
                                    ),
                                    "required" to BooleanSchema(),
                                ),
                                required = setOf("id"),
                                allowUnknownProperties = true,
                            ),
                        )
                    ),
                    documentation = SchemaDocumentation(
                        summary = "Functions or nested function tags.",
                    ),
                ),
                "replace" to BooleanSchema(),
            ),
            required = setOf("values"),
            allowUnknownProperties = false,
            documentation = SchemaDocumentation(
                summary = "A data/<namespace>/tags/function/<path>.json file.",
                externalReference = "TagFile.CODEC",
            ),
        )

    private fun advancement(): SchemaNode =
        ObjectSchema(
            properties = mapOf(
                "parent" to StringSchema(
                    resource = ResourceReferenceSchema(SymbolKind.ADVANCEMENT),
                    documentation = SchemaDocumentation(
                        summary = "Parent advancement resource location.",
                    ),
                ),
                "display" to ObjectSchema(allowUnknownProperties = true),
                "criteria" to ObjectSchema(allowUnknownProperties = true),
                "requirements" to AnySchema(),
                "rewards" to ObjectSchema(
                    properties = mapOf(
                        "experience" to NumberSchema(integer = true, minimum = 0.0),
                        "function" to StringSchema(
                            resource = ResourceReferenceSchema(SymbolKind.FUNCTION),
                        ),
                        "loot" to ArraySchema(
                            items = StringSchema(
                                resource = ResourceReferenceSchema(SymbolKind.LOOT_TABLE),
                            ),
                        ),
                        "recipes" to ArraySchema(
                            items = StringSchema(
                                resource = ResourceReferenceSchema(SymbolKind.RECIPE),
                            ),
                        ),
                    ),
                    allowUnknownProperties = true,
                    documentation = SchemaDocumentation(
                        summary = "Advancement rewards.",
                        externalReference = "AdvancementRewards.CODEC",
                    ),
                ),
                "sends_telemetry_event" to BooleanSchema(),
            ),
            required = setOf("criteria"),
            allowUnknownProperties = true,
            documentation = SchemaDocumentation(
                summary = "An advancement JSON file.",
                externalReference = "Advancement.CODEC",
            ),
        )

    private fun recipe(): SchemaNode =
        ObjectSchema(
            properties = mapOf(
                "type" to StringSchema(
                    registryId = "minecraft:recipe_serializer",
                    documentation = SchemaDocumentation(
                        summary = "Recipe serializer identifier.",
                    ),
                ),
                "group" to StringSchema(),
                "category" to StringSchema(),
                "result" to ObjectSchema(allowUnknownProperties = true),
                "ingredients" to ArraySchema(items = AnySchema()),
            ),
            required = setOf("type"),
            allowUnknownProperties = true,
            documentation = SchemaDocumentation(
                summary = "A recipe JSON file. Serializer payloads remain open in P7.",
                externalReference = "Recipe.CODEC",
            ),
        )

    private fun lootTable(): SchemaNode =
        ObjectSchema(
            properties = mapOf(
                "random_sequence" to StringSchema(),
                "pools" to ArraySchema(items = ObjectSchema(allowUnknownProperties = true)),
                "functions" to ArraySchema(items = ObjectSchema(allowUnknownProperties = true)),
            ),
            required = emptySet(),
            allowUnknownProperties = true,
            documentation = SchemaDocumentation(
                summary = "A loot table JSON file. Pool entries remain open in P7.",
                externalReference = "LootTable.DIRECT_CODEC",
            ),
        )

    private fun predicate(): SchemaNode =
        ObjectSchema(
            properties = mapOf(
                "condition" to StringSchema(
                    registryId = "minecraft:loot_condition_type",
                    documentation = SchemaDocumentation(
                        summary = "Loot condition type identifier.",
                    ),
                ),
            ),
            required = setOf("condition"),
            allowUnknownProperties = true,
            documentation = SchemaDocumentation(
                summary = "A predicate JSON file.",
                externalReference = "LootItemCondition.DIRECT_CODEC",
            ),
        )

    private fun itemModifier(): SchemaNode =
        ObjectSchema(
            properties = mapOf(
                "function" to StringSchema(
                    registryId = "minecraft:loot_function_type",
                    documentation = SchemaDocumentation(
                        summary = "Loot function type identifier.",
                    ),
                ),
            ),
            required = setOf("function"),
            allowUnknownProperties = true,
            documentation = SchemaDocumentation(
                summary = "An item modifier JSON file.",
                externalReference = "LootItemFunction.DIRECT_CODEC",
            ),
        )

    private val registries by lazy {
        MinecraftVersionProfile.supported.associateWith(::buildRegistry)
    }

    fun registry(
        profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
    ): SchemaRegistry =
        registries.getValue(profile)

    private fun buildRegistry(profile: MinecraftVersionProfile): SchemaRegistry {
        val authored = SchemaProvenance(
            source = "DataBench (authored from the Minecraft ${profile.minecraftVersion} " +
                    "data-pack format)",
            version = profile.minecraftVersion,
            license = "Apache-2.0",
            notes = "Shared top-level fields only. Unknown serializer payloads remain open.",
        )
        val definitions = listOf(
            SchemaDefinition(
                id = SchemaId("databench:pack_mcmeta"),
                schema = packMetadata(profile),
                provenance = authored,
                resourceKind = ResourceKind.PACK_METADATA,
            ),
            SchemaDefinition(
                id = SchemaId("databench:function_tag"),
                schema = functionTag(),
                provenance = authored,
                resourceKind = ResourceKind.FUNCTION,
            ),
            SchemaDefinition(
                id = SchemaId("databench:advancement"),
                schema = advancement(),
                provenance = authored,
                resourceKind = ResourceKind.ADVANCEMENT,
            ),
            SchemaDefinition(
                id = SchemaId("databench:recipe"),
                schema = recipe(),
                provenance = authored,
                resourceKind = ResourceKind.RECIPE,
            ),
            SchemaDefinition(
                id = SchemaId("databench:loot_table"),
                schema = lootTable(),
                provenance = authored,
                resourceKind = ResourceKind.LOOT_TABLE,
            ),
            SchemaDefinition(
                id = SchemaId("databench:predicate"),
                schema = predicate(),
                provenance = authored,
                resourceKind = ResourceKind.PREDICATE,
            ),
            SchemaDefinition(
                id = SchemaId("databench:item_modifier"),
                schema = itemModifier(),
                provenance = authored,
                resourceKind = ResourceKind.ITEM_MODIFIER,
            ),
        )
        val resources = mapOf(
            ResourceSchemaKey(ResourceKind.PACK_METADATA, false) to
                    SchemaId("databench:pack_mcmeta"),
            ResourceSchemaKey(ResourceKind.FUNCTION, true) to
                    SchemaId("databench:function_tag"),
            ResourceSchemaKey(ResourceKind.ADVANCEMENT, false) to
                    SchemaId("databench:advancement"),
            ResourceSchemaKey(ResourceKind.RECIPE, false) to
                    SchemaId("databench:recipe"),
            ResourceSchemaKey(ResourceKind.LOOT_TABLE, false) to
                    SchemaId("databench:loot_table"),
            ResourceSchemaKey(ResourceKind.PREDICATE, false) to
                    SchemaId("databench:predicate"),
            ResourceSchemaKey(ResourceKind.ITEM_MODIFIER, false) to
                    SchemaId("databench:item_modifier"),
        )
        return SchemaRegistry.of(
            profile = profile,
            definitions = definitions,
            resources = resources,
        )
    }

}
