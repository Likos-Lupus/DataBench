package top.likoslupus.databench.language.semantic

import top.likoslupus.databench.language.document.ResourceKind

/**
 * A Minecraft resource identifier without a dependency on `net.minecraft.resources.Identifier`.
 *
 * Parsing follows the target game's namespace and path character rules. The default namespace is
 * `minecraft` when the input omits one. Tag markers are handled by [ReferenceTarget], not by this
 * type.
 */
data class ResourceId(
    val namespace: String,
    val path: String,
) {

    init {
        require(NAMESPACE.matches(namespace)) { "invalid resource namespace: $namespace" }
        require(PATH.matches(path)) { "invalid resource path: $path" }
    }

    val canonical: String
        get() = "$namespace:$path"

    override fun toString(): String =
        canonical

    companion object {

        const val DEFAULT_NAMESPACE: String = "minecraft"
        private val NAMESPACE = Regex("[a-z0-9_.-]+")
        private val PATH = Regex("[a-z0-9/._-]+")

        fun parse(raw: String, defaultNamespace: String = DEFAULT_NAMESPACE): ResourceId? {
            if (raw.isEmpty() || raw != raw.trim()) return null
            val separator = raw.indexOf(':')
            val namespace: String
            val path: String
            if (separator < 0) {
                namespace = defaultNamespace
                path = raw
            } else {
                if (raw.indexOf(':', separator + 1) >= 0) return null
                namespace = raw.substring(0, separator)
                path = raw.substring(separator + 1)
            }
            if (!NAMESPACE.matches(namespace)) return null
            if (!PATH.matches(path)) return null
            return ResourceId(namespace, path)
        }

        fun of(namespace: String, path: String): ResourceId? {
            if (!NAMESPACE.matches(namespace)) return null
            if (!PATH.matches(path)) return null
            return ResourceId(namespace, path)
        }

    }

}

data class ResourceReference(
    val id: ResourceId,
    val expectedKind: SymbolKind,
    val isTag: Boolean,
    val registryId: String? = null,
) {

    init {
        require(expectedKind != SymbolKind.NAMESPACE) {
            "namespace symbols are not resource references"
        }
    }

}

fun ResourceKind.toSymbolKind(): SymbolKind? =
    when (this) {
        ResourceKind.FUNCTION -> SymbolKind.FUNCTION
        ResourceKind.ADVANCEMENT -> SymbolKind.ADVANCEMENT
        ResourceKind.RECIPE -> SymbolKind.RECIPE
        ResourceKind.LOOT_TABLE -> SymbolKind.LOOT_TABLE
        ResourceKind.PREDICATE -> SymbolKind.PREDICATE
        ResourceKind.ITEM_MODIFIER -> SymbolKind.ITEM_MODIFIER
        ResourceKind.DAMAGE_TYPE -> SymbolKind.DAMAGE_TYPE
        ResourceKind.ENCHANTMENT -> SymbolKind.ENCHANTMENT
        ResourceKind.ENCHANTMENT_PROVIDER -> SymbolKind.ENCHANTMENT_PROVIDER
        ResourceKind.GENERIC_TAG,
        ResourceKind.PACK_METADATA,
        ResourceKind.UNKNOWN,
            -> null
    }
