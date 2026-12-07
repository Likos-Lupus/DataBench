package top.likoslupus.databench.core.workspace

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.PackFormat
import top.likoslupus.databench.core.workspace.model.PackFormatRange
import top.likoslupus.databench.core.workspace.model.PackMetadata

class MinecraftVersionProfileTest {

    private val profile = MinecraftVersionProfile.CURRENT_26_1_2

    @Test
    fun comparesMajorAndMinorFormats() {
        assertTrue(PackFormat(101, 0) < PackFormat(101, 1))
        assertTrue(PackFormat(101, 1) < PackFormat(102, 0))
        assertTrue(
            PackFormatRange(
                PackFormat(101, 0),
                PackFormat(101, 1)
            ).contains(
                PackFormat(
                    101,
                    1
                )
            )
        )
    }

    @Test
    fun modernRangeMustContainCurrentFormat() {
        assertTrue(
            profile.isCompatible(
                PackMetadata(
                    description = null,
                    supportedFormats = PackFormatRange(
                        PackFormat(101, 0),
                        PackFormat(101, 2)
                    ),
                    legacyPackFormat = null,
                )
            )
        )
        assertFalse(
            profile.isCompatible(
                PackMetadata(
                    description = null,
                    supportedFormats = PackFormatRange(
                        PackFormat(80),
                        PackFormat(90)
                    ),
                    legacyPackFormat = null,
                )
            )
        )
    }

    @Test
    fun legacyFormatUsesMajorCompatibility() {
        assertTrue(
            profile.isCompatible(
                PackMetadata(
                    null,
                    null,
                    101
                )
            )
        )
        assertFalse(
            profile.isCompatible(
                PackMetadata(
                    null,
                    null,
                    80
                )
            )
        )
    }

}
