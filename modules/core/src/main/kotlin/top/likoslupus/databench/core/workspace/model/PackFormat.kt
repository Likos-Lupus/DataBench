package top.likoslupus.databench.core.workspace.model

data class PackFormat(
    val major: Int,
    val minor: Int = 0,
) : Comparable<PackFormat> {

    init {
        require(major >= 0) { "major must not be negative" }
        require(minor >= 0) { "minor must not be negative" }
    }

    override fun compareTo(other: PackFormat): Int =
        compareValuesBy(this, other, PackFormat::major, PackFormat::minor)

    override fun toString(): String =
        "$major.$minor"

}

data class PackFormatRange(
    val min: PackFormat,
    val max: PackFormat,
) {

    init {
        require(min <= max) { "minimum format must not be greater than maximum format" }
    }

    fun contains(format: PackFormat): Boolean =
        format in min..max

}

data class PackMetadata(
    val description: String?,
    val supportedFormats: PackFormatRange?,
    val legacyPackFormat: Int?,
)
