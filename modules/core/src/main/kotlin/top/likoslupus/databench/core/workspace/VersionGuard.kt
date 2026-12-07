package top.likoslupus.databench.core.workspace

import top.likoslupus.databench.core.workspace.model.FileStamp

object VersionGuard {

    fun matches(expected: FileStamp, current: FileStamp): Boolean =
        when (expected) {
            FileStamp.Absent -> current is FileStamp.Absent
            is FileStamp.Present -> current is FileStamp.Present &&
                    expected.size == current.size &&
                    expected.modifiedAtMillis == current.modifiedAtMillis &&
                    expected.sha256 == current.sha256
        }

}
