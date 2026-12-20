package top.likoslupus.databench.protocol

import top.likoslupus.databench.core.workspace.model.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

object WorkspaceCodec {

    private const val MAX_PATH = 4096
    private const val MAX_DETAIL = 8192
    private val hash = Regex("[a-fA-F0-9]{64}")

    fun request(value: RemoteRequest): ByteArray =
        encode {
            writeByte(value.operation.code)
            when (value.operation) {
                Operation.HELLO -> {
                    writeInt(value.minimumVersion)
                    writeInt(value.maximumVersion)
                }

                Operation.READ_BATCH -> {
                    require(value.reads.size in 1..WorkspaceProtocol.MAX_BATCH)
                    writeByte(value.reads.size)
                    for (target in value.reads) {
                        path(target.path)
                        stamp(target.known ?: FileStamp.Absent)
                    }
                }

                Operation.ROOT, Operation.RELOAD -> Unit
                Operation.LIST, Operation.READ -> path(requireNotNull(value.path))
                Operation.DELETE, Operation.RENAME, Operation.WRITE -> {
                    path(requireNotNull(value.path))
                    stamp(requireNotNull(value.expected))
                    if (value.operation == Operation.RENAME) path(requireNotNull(value.target))
                    if (value.operation == Operation.WRITE) {
                        string(requireNotNull(value.text), WorkspaceProtocol.MAX_FILE)
                    }
                }

                Operation.CREATE, Operation.CREATE_PACK -> {
                    path(requireNotNull(value.path))
                    string(requireNotNull(value.text), WorkspaceProtocol.MAX_FILE)
                }
            }
        }

    fun request(data: ByteArray): RemoteRequest =
        decode(data) {
            val code = readUnsignedByte()
            val operation = Operation.entries.firstOrNull { it.code == code }
                ?: throw ProtocolException(RemoteError.UNSUPPORTED)
            when (operation) {
                Operation.HELLO ->
                    RemoteRequest(operation, minimumVersion = readInt(), maximumVersion = readInt())

                Operation.READ_BATCH -> {
                    val size = readUnsignedByte()
                    require(size in 1..WorkspaceProtocol.MAX_BATCH)
                    val targets = List(size) { ReadTarget(path(), stamp() as? FileStamp.Present) }
                    require(targets.distinctBy { it.path }.size == size)
                    RemoteRequest(operation, reads = targets)
                }

                Operation.ROOT, Operation.RELOAD -> RemoteRequest(operation)
                Operation.LIST, Operation.READ -> RemoteRequest(operation, path())
                Operation.DELETE, Operation.RENAME, Operation.WRITE -> {
                    val file = path()
                    val expected = stamp()
                    require(expected is FileStamp.Present)
                    RemoteRequest(
                        operation = operation,
                        path = file,
                        target = if (operation == Operation.RENAME) path() else null,
                        expected = expected,
                        text = if (operation == Operation.WRITE) {
                            string(WorkspaceProtocol.MAX_FILE)
                        } else {
                            null
                        },
                    )
                }

                Operation.CREATE, Operation.CREATE_PACK ->
                    RemoteRequest(operation, path(), text = string(WorkspaceProtocol.MAX_FILE))
            }
        }

    fun response(value: RemoteResponse): ByteArray =
        encode {
            when (value) {
                is RemoteResponse.Accepted -> {
                    writeByte(1)
                    writeInt(value.version)
                    writeInt(value.capabilities.sumOf { it.bit })
                }

                is RemoteResponse.Listing -> {
                    writeByte(2)
                    if (value.entries.size > WorkspaceProtocol.MAX_ENTRIES) {
                        throw ProtocolException(RemoteError.TOO_LARGE)
                    }
                    writeInt(value.entries.size)
                    value.entries.forEach { entry ->
                        path(entry.path)
                        writeBoolean(entry.isDirectory)
                        writeByte(
                            when (entry.packKind) {
                                null -> 0
                                PackKind.DIRECTORY -> 1
                                PackKind.ZIP -> 2
                            }
                        )
                        writeBoolean(entry.readOnly)
                        writeLong(entry.size)
                        writeLong(entry.lastModifiedMillis)
                        optional(entry.description)
                        writeBoolean(entry.compatible)
                        optional(entry.metadataError)
                        val formats = entry.supportedFormats
                        writeBoolean(formats != null)
                        if (formats != null) {
                            writeInt(formats.min.major)
                            writeInt(formats.min.minor)
                            writeInt(formats.max.major)
                            writeInt(formats.max.minor)
                        }
                        writeByte(
                            when (entry.enabled) {
                                null -> 0
                                false -> 1
                                true -> 2
                            }
                        )
                        if (size() > WorkspaceProtocol.MAX_MESSAGE) {
                            throw ProtocolException(RemoteError.TOO_LARGE)
                        }
                    }
                }

                is RemoteResponse.Batch -> {
                    require(value.results.size in 1..WorkspaceProtocol.MAX_BATCH)
                    writeByte(7)
                    writeByte(value.results.size)
                    for (item in value.results) {
                        path(item.path)
                        when (item) {
                            is ReadResult.Unchanged -> writeByte(0)
                            is ReadResult.Changed -> {
                                writeByte(1)
                                stamp(item.file.stamp)
                                writeBoolean(item.file.readOnly)
                                string(item.file.text, WorkspaceProtocol.MAX_FILE)
                            }

                            is ReadResult.Failed -> {
                                writeByte(2)
                                writeByte(item.reason.code)
                            }
                        }
                        if (size() > WorkspaceProtocol.MAX_MESSAGE) {
                            throw ProtocolException(RemoteError.TOO_LARGE)
                        }
                    }
                }

                is RemoteResponse.Content -> {
                    writeByte(3)
                    path(value.file.path)
                    stamp(value.file.stamp)
                    writeBoolean(value.file.readOnly)
                    string(value.file.text, WorkspaceProtocol.MAX_FILE)
                }

                is RemoteResponse.Changed -> {
                    writeByte(4)
                    stamp(value.stamp)
                }

                is RemoteResponse.Reloaded -> {
                    writeByte(5)
                    writeBoolean(value.success)
                }

                is RemoteResponse.Failure -> {
                    writeByte(6)
                    writeByte(value.reason.code)
                    writeBoolean(value.current != null)
                    value.current?.let { stamp(it) }
                }
            }
        }

    fun response(data: ByteArray): RemoteResponse =
        decode(data) {
            when (readUnsignedByte()) {
                1 -> {
                    val version = readInt()
                    val bits = readInt()
                    require(bits in 0..7)
                    RemoteResponse.Accepted(RemoteCapability.entries.filterTo(mutableSetOf()) {
                        it.bit and bits != 0
                    }, version)
                }

                2 -> {
                    val count = readInt()
                    require(count in 0..WorkspaceProtocol.MAX_ENTRIES)
                    val entries = List(count) {
                        val file = path()
                        val directory = flag()
                        val kind = when (readUnsignedByte()) {
                            0 -> null
                            1 -> PackKind.DIRECTORY
                            2 -> PackKind.ZIP
                            else -> error("Unknown pack type")
                        }
                        val readOnly = flag()
                        val size = readLong()
                        val modified = readLong()
                        val description = optional()
                        val compatible = flag()
                        val metadata = optional()
                        val range = if (flag()) {
                            PackFormatRange(
                                PackFormat(readInt(), readInt()),
                                PackFormat(readInt(), readInt())
                            )
                        } else null
                        val enabled = when (readUnsignedByte()) {
                            0 -> null
                            1 -> false
                            2 -> true
                            else -> error("Unknown pack state")
                        }
                        FileEntry(
                            path = file,
                            name = file.fileName ?: file.packId.value,
                            kind = if (directory) EntryKind.DIRECTORY else EntryKind.FILE,
                            packKind = kind,
                            readOnly = readOnly,
                            size = size,
                            lastModifiedMillis = modified,
                            description = description,
                            compatible = compatible,
                            metadataError = metadata,
                            supportedFormats = range,
                            enabled = enabled,
                        )
                    }
                    RemoteResponse.Listing(entries)
                }

                3 -> {
                    val file = path()
                    val expected = stamp()
                    val readOnly = flag()
                    RemoteResponse.Content(
                        FileContent(file, string(WorkspaceProtocol.MAX_FILE), expected, readOnly)
                    )
                }

                4 -> RemoteResponse.Changed(stamp())
                5 -> RemoteResponse.Reloaded(flag())
                6 -> {
                    val code = readUnsignedByte()
                    val error = RemoteError.entries.first { it.code == code }
                    RemoteResponse.Failure(error, if (flag()) stamp() else null)
                }

                7 -> {
                    val count = readUnsignedByte()
                    require(count in 1..WorkspaceProtocol.MAX_BATCH)
                    RemoteResponse.Batch(List(count) {
                        val path = path()
                        when (readUnsignedByte()) {
                            0 -> ReadResult.Unchanged(path)
                            1 -> {
                                val stamp = stamp()
                                require(stamp is FileStamp.Present)
                                val readOnly = flag()
                                val text = string(WorkspaceProtocol.MAX_FILE)
                                ReadResult.Changed(FileContent(path, text, stamp, readOnly))
                            }

                            2 -> {
                                val code = readUnsignedByte()
                                ReadResult.Failed(
                                    path,
                                    RemoteError.entries.first { it.code == code })
                            }

                            else -> throw ProtocolException(RemoteError.MALFORMED)
                        }
                    })
                }

                else -> throw ProtocolException(RemoteError.UNSUPPORTED)
            }
        }

    private fun encode(body: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use(body)
        require(bytes.size() <= WorkspaceProtocol.MAX_MESSAGE)
        return bytes.toByteArray()
    }

    private fun <T> decode(data: ByteArray, read: DataInputStream.() -> T): T {
        require(data.size in 1..WorkspaceProtocol.MAX_MESSAGE)
        val input = DataInputStream(ByteArrayInputStream(data))
        val result = read(input)
        require(input.available() == 0)
        return result
    }

    private fun DataOutputStream.string(text: String, limit: Int) {
        if (text.length > limit) throw ProtocolException(RemoteError.TOO_LARGE)
        val data = text.encodeToByteArray(throwOnInvalidSequence = true)
        if (data.size > limit) throw ProtocolException(RemoteError.TOO_LARGE)
        writeInt(data.size)
        write(data)
    }

    private fun DataInputStream.string(limit: Int): String {
        val length = readInt()
        require(length in 0..limit && length <= available())
        return readNBytes(length).decodeToString(throwOnInvalidSequence = true)
    }

    private fun DataOutputStream.path(value: WorkspacePath) {
        require(value.relative.size <= 64)
        string(value.toString(), MAX_PATH)
    }

    private fun DataInputStream.path(): WorkspacePath {
        val raw = string(MAX_PATH)
        val path = WorkspacePath.parseFull(raw)
        if (path == null || path.relative.size > 64) throw ProtocolException(RemoteError.PATH)
        return path
    }

    private fun DataOutputStream.stamp(value: FileStamp) {
        writeBoolean(value is FileStamp.Present)
        if (value is FileStamp.Present) {
            require(
                value.size in 0..WorkspaceProtocol.MAX_FILE.toLong() && hash.matches(value.sha256)
            )
            writeLong(value.size)
            writeLong(value.modifiedAtMillis)
            string(value.sha256, 64)
        }
    }

    private fun DataInputStream.stamp(): FileStamp {
        if (!flag()) return FileStamp.Absent
        val value = FileStamp.Present(readLong(), readLong(), string(64))
        require(value.size in 0..WorkspaceProtocol.MAX_FILE.toLong() && hash.matches(value.sha256))
        return value
    }

    private fun DataInputStream.flag(): Boolean {
        val value = readUnsignedByte()
        require(value in 0..1)
        return value == 1
    }

    private fun DataInputStream.optional() =
        if (flag()) string(MAX_DETAIL) else null

    private fun DataOutputStream.optional(text: String?) {
        writeBoolean(text != null)
        if (text != null) string(text, MAX_DETAIL)
    }

}
