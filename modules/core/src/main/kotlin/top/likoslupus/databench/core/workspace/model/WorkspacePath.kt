package top.likoslupus.databench.core.workspace.model

@JvmInline
value class PackId private constructor(val value: String) {

    companion object {

        fun parse(raw: String): PackId? =
            raw.trim().let {
                when {
                    it.isEmpty() || it != raw -> null
                    !isPortableSegment(it) -> null
                    it == "." || it == ".." -> null
                    else -> PackId(it)
                }
            }

    }

}

data class WorkspacePath(
    val packId: PackId,
    val relative: List<String>,
) {

    init {
        relative.forEach {
            require(isPortableSegment(it)) {
                "invalid workspace path segment: $it"
            }
        }
    }

    val isPackRoot: Boolean
        get() = relative.isEmpty()

    val fileName: String?
        get() = relative.lastOrNull()

    val segments: List<String>
        get() = listOf(packId.value) + relative

    fun child(segment: String): WorkspacePath =
        WorkspacePath(packId, relative + segment)

    fun parent(): WorkspacePath? =
        if (relative.isEmpty()) null
        else WorkspacePath(packId, relative.dropLast(1))

    fun relativeString(): String =
        relative.joinToString("/")

    @Volatile
    private var displayPath: String? = null

    override fun toString(): String =
        displayPath ?: (if (isPackRoot) packId.value else relative.joinToString(
            "/",
            "${packId.value}/"
        )).also { displayPath = it }

    companion object {

        fun packRoot(packId: PackId): WorkspacePath =
            WorkspacePath(packId, emptyList())

        fun parse(packId: PackId, relativePath: String): WorkspacePath? =
            when {
                relativePath.isEmpty() -> packRoot(packId)
                relativePath.startsWith('/') || relativePath.endsWith('/') -> null
                relativePath.contains('\\') -> null
                else -> relativePath.split('/').let { s ->
                    when {
                        s.any { it.isEmpty() || !isPortableSegment(it) } -> null
                        else -> WorkspacePath(packId, s)
                    }
                }
            }

        fun parseFull(raw: String): WorkspacePath? {
            if (raw.isEmpty() || raw.startsWith('/') || raw.contains('\\'))
                return null

            val segments = raw.split('/')
            val packId = PackId.parse(
                segments.firstOrNull()
                    ?: return null
            ) ?: return null

            if (segments.size == 1)
                return packRoot(packId)

            return parse(packId, segments.drop(1).joinToString("/"))
        }

    }

}

internal fun isPortableSegment(segment: String): Boolean =
    when {
        segment.isEmpty() -> false
        segment == "." || segment == ".." -> false
        segment.any { it == '/' || it == '\\' || it == '\u0000' || it == ':' } -> false
        segment.any { it.isISOControl() } -> false
        segment.length > 255 -> false
        segment.endsWith('.') -> false
        segment.trim() != segment -> false
        else -> true
    }
