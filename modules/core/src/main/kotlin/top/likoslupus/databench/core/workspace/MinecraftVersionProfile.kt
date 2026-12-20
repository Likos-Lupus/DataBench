package top.likoslupus.databench.core.workspace

import top.likoslupus.databench.core.workspace.model.PackFormat
import top.likoslupus.databench.core.workspace.model.PackMetadata

data class MinecraftVersionProfile(
    val minecraftVersion: String,
    val dataPackFormat: PackFormat,
    val resourcePackFormat: PackFormat,
) {

    fun isCompatible(metadata: PackMetadata): Boolean {
        val legacy = metadata.legacyPackFormat
        if (legacy != null) {
            return legacy == dataPackFormat.major
        }

        val supported = metadata.supportedFormats
            ?: return false

        return supported.contains(dataPackFormat)
    }

    companion object {

        val CURRENT_26_1_2 = MinecraftVersionProfile(
            minecraftVersion = "26.1.2",
            dataPackFormat = PackFormat(major = 101, minor = 1),
            resourcePackFormat = PackFormat(major = 84),
        )

        val CURRENT_26_2 = MinecraftVersionProfile(
            minecraftVersion = "26.2",
            dataPackFormat = PackFormat(major = 107, minor = 1),
            resourcePackFormat = PackFormat(major = 88),
        )

        val supported = listOf(CURRENT_26_1_2, CURRENT_26_2)

        fun forVersion(version: String): MinecraftVersionProfile? =
            supported.firstOrNull { it.minecraftVersion == version }

        val current: MinecraftVersionProfile by lazy {
            val version = MinecraftVersionProfile::class.java
                    .getResourceAsStream("/databench-minecraft.txt")
                    ?.bufferedReader()
                    ?.use { it.readText().trim() }
                ?: return@lazy CURRENT_26_1_2

            requireNotNull(forVersion(version)) {
                "Unsupported Minecraft profile: $version"
            }
        }

    }

}
