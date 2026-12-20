package top.likoslupus.databench.language.document

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.LanguageId

/**
 * Minecraft resource kinds that the language engine understands.
 *
 * [UNKNOWN] means "parse the file, but do not invent a schema or a semantic meaning for it".
 */
enum class ResourceKind {

    PACK_METADATA,
    FUNCTION,
    ADVANCEMENT,
    RECIPE,
    LOOT_TABLE,
    PREDICATE,
    ITEM_MODIFIER,
    DAMAGE_TYPE,
    ENCHANTMENT,
    ENCHANTMENT_PROVIDER,
    GENERIC_TAG,
    UNKNOWN,

}

data class ResourceFileDescriptor(
    val path: WorkspacePath,
    val fileName: String,
    val language: LanguageId,
    val kind: ResourceKind,
    val isTag: Boolean,
    val namespace: String?,
    val resourcePath: String?,
) {

    val resourceId: String?
        get() = if (namespace != null && resourcePath != null) {
            "$namespace:$resourcePath"
        } else {
            null
        }

    val isPackMetadata: Boolean
        get() = kind == ResourceKind.PACK_METADATA

    val isSupportedDataResource: Boolean
        get() = kind != ResourceKind.UNKNOWN && kind != ResourceKind.GENERIC_TAG

}

/**
 * Directory names for one Minecraft version.
 *
 * These are deliberately data, not string comparisons scattered through parsers. Minecraft 26.1.2
 * and 26.2
 * use singular resource directories (`function`, `advancement`, `recipe`, ...), matching the
 * registry key names. Legacy plural directories are not accepted for this profile.
 */
class VersionedResourceLayout private constructor(
    val profile: MinecraftVersionProfile,
    private val resourceFolders: Map<String, ResourceKind>,
    private val tagFolders: Map<String, ResourceKind>,
) {

    fun kindForResourceFolder(folder: String): ResourceKind? =
        resourceFolders[folder]

    fun kindForTagFolder(folder: String): ResourceKind? =
        tagFolders[folder]

    companion object {

        private val RESOURCE_FOLDERS = mapOf(
            "function" to ResourceKind.FUNCTION,
            "advancement" to ResourceKind.ADVANCEMENT,
            "recipe" to ResourceKind.RECIPE,
            "loot_table" to ResourceKind.LOOT_TABLE,
            "predicate" to ResourceKind.PREDICATE,
            "item_modifier" to ResourceKind.ITEM_MODIFIER,
            "damage_type" to ResourceKind.DAMAGE_TYPE,
            "enchantment" to ResourceKind.ENCHANTMENT,
            "enchantment_provider" to ResourceKind.ENCHANTMENT_PROVIDER,
        )

        private val TAG_FOLDERS = mapOf(
            "function" to ResourceKind.FUNCTION,
            "advancement" to ResourceKind.ADVANCEMENT,
            "recipe" to ResourceKind.RECIPE,
            "loot_table" to ResourceKind.LOOT_TABLE,
            "predicate" to ResourceKind.PREDICATE,
            "item_modifier" to ResourceKind.ITEM_MODIFIER,
            "damage_type" to ResourceKind.DAMAGE_TYPE,
            "enchantment" to ResourceKind.ENCHANTMENT,
            "enchantment_provider" to ResourceKind.ENCHANTMENT_PROVIDER,
        )

        val MINECRAFT_26_1_2 = VersionedResourceLayout(
            profile = MinecraftVersionProfile.CURRENT_26_1_2,
            resourceFolders = RESOURCE_FOLDERS,
            tagFolders = TAG_FOLDERS,
        )

        val MINECRAFT_26_2 = VersionedResourceLayout(
            profile = MinecraftVersionProfile.CURRENT_26_2,
            resourceFolders = RESOURCE_FOLDERS,
            tagFolders = TAG_FOLDERS,
        )

        fun forProfile(profile: MinecraftVersionProfile): VersionedResourceLayout? =
            when (profile) {
                MinecraftVersionProfile.CURRENT_26_1_2 -> MINECRAFT_26_1_2
                MinecraftVersionProfile.CURRENT_26_2 -> MINECRAFT_26_2
                else -> null
            }

    }

}
