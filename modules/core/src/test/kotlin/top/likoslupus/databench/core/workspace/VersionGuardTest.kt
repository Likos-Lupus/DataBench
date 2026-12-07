package top.likoslupus.databench.core.workspace

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.FileStamp

class VersionGuardTest {

    private val present = FileStamp.Present(10, 1000, "abc")

    @Test
    fun absentOnlyMatchesAbsent() {
        assertTrue(VersionGuard.matches(FileStamp.Absent, FileStamp.Absent))
        assertFalse(VersionGuard.matches(FileStamp.Absent, present))
        assertFalse(VersionGuard.matches(present, FileStamp.Absent))
    }

    @Test
    fun detectsEveryMetadataChange() {
        assertTrue(VersionGuard.matches(present, present.copy()))
        assertFalse(VersionGuard.matches(present, present.copy(size = 11)))
        assertFalse(VersionGuard.matches(present, present.copy(modifiedAtMillis = 1001)))
        assertFalse(VersionGuard.matches(present, present.copy(sha256 = "def")))
    }

}
