package top.likoslupus.databench.protocol

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.*
import java.nio.ByteBuffer

class WorkspaceProtocolTest {

    private val source = WorkspacePath.parseFull("pack/data/demo/function/load.mcfunction")!!
    private val target = WorkspacePath.parseFull("pack/data/demo/function/tick.mcfunction")!!
    private val stamp = FileStamp.Present(42, 1750000000, "41".repeat(32))

    @Test
    fun versionOneWireTagsAndMetadataRoundTrip() {
        assertArrayEquals(
            byteArrayOf(1, 0, 0, 0, 1, 0, 0, 0, 1),
            WorkspaceCodec.request(RemoteRequest(Operation.HELLO)),
        )
        val requests = listOf(
            RemoteRequest(Operation.ROOT),
            RemoteRequest(Operation.LIST, source.parent()),
            RemoteRequest(Operation.READ, source),
            RemoteRequest(Operation.CREATE, source, text = "say 🐈"),
            RemoteRequest(
                Operation.CREATE_PACK,
                WorkspacePath.packRoot(source.packId),
                text = "{}",
            ),
            RemoteRequest(Operation.WRITE, source, expected = stamp, text = "say 你好"),
            RemoteRequest(Operation.RENAME, source, target, stamp),
            RemoteRequest(Operation.DELETE, source, expected = stamp),
            RemoteRequest(Operation.RELOAD),
        )
        for (request in requests) assertEquals(
            request,
            WorkspaceCodec.request(WorkspaceCodec.request(request))
        )
        val pack = FileEntry(
            WorkspacePath.packRoot(source.packId),
            "pack",
            EntryKind.DIRECTORY,
            PackKind.ZIP,
            readOnly = true,
            description = "示例",
            enabled = false,
            supportedFormats = PackFormatRange(PackFormat(101, 1), PackFormat(102)),
        )
        val results = listOf(
            RemoteResponse.Accepted(RemoteCapability.entries.toSet()),
            RemoteResponse.Listing(listOf(pack)),
            RemoteResponse.Content(FileContent(source, "say hi", stamp, true)),
            RemoteResponse.Changed(stamp),
            RemoteResponse.Changed(FileStamp.Absent),
            RemoteResponse.Failure(RemoteError.CONFLICT, stamp),
            RemoteResponse.Reloaded(false),
        )
        for (response in results) assertEquals(
            response,
            WorkspaceCodec.response(WorkspaceCodec.response(response))
        )
    }

    @Test
    fun batchReadPreservesStampsAndRejectsAmbiguousTargets() {
        val batch = RemoteRequest(
            Operation.READ_BATCH,
            reads = listOf(ReadTarget(source, stamp), ReadTarget(target))
        )
        val payload = WorkspaceCodec.request(batch)
        assertEquals(batch, WorkspaceCodec.request(payload))
        for (count in listOf(0, WorkspaceProtocol.MAX_BATCH + 1)) {
            val malformed = payload.copyOf().apply { this[1] = count.toByte() }
            assertThrows(Exception::class.java) { WorkspaceCodec.request(malformed) }
        }
        val duplicate = batch.copy(reads = listOf(ReadTarget(source), ReadTarget(source, stamp)))
        assertThrows(Exception::class.java) {
            WorkspaceCodec.request(
                WorkspaceCodec.request(
                    duplicate
                )
            )
        }
        val response = RemoteResponse.Batch(
            listOf(ReadResult.Unchanged(source), ReadResult.Failed(target, RemoteError.NOT_FOUND))
        )
        assertEquals(response, WorkspaceCodec.response(WorkspaceCodec.response(response)))
    }

    @Test
    fun rejectsMalformedLengthsTraversalTrailingBytesAndUnknownTags() {
        val read = WorkspaceCodec.request(RemoteRequest(Operation.READ, source))
        val badLength = read.copyOf()
        ByteBuffer.wrap(badLength).putInt(1, Int.MAX_VALUE)
        val invalidPath = "pack/data/../file.json".toByteArray()
        val traversal = ByteBuffer.allocate(invalidPath.size + 5)
                .put(4).putInt(invalidPath.size).put(invalidPath).array()
        listOf(
            badLength,
            traversal,
            read + 1,
            read.copyOf(6),
            byteArrayOf(99),
            byteArrayOf(4, 0, 0, 0, 1, -1),
        ).forEach { bytes ->
            assertThrows(Exception::class.java) { WorkspaceCodec.request(bytes) }
        }
        assertThrows(Exception::class.java) {
            WorkspaceCodec.response(byteArrayOf(2, 127, -1, -1, -1))
        }
    }

    @Test
    fun transfersAreOrderedBoundedChecksummedAndExpiring() {
        val data = ByteArray(100_000) { it.toByte() }
        val frames = FrameCodec.frames(25, 7, data).toList()
        assertTrue(frames.size > 1)
        assertTrue(frames.all { it.size <= WorkspaceProtocol.MAX_FRAME })
        var elapsed = 0L
        val assembler = FrameCodec.Assembler { elapsed }
        assertThrows(Exception::class.java) { assembler.receive(frames[1]) }
        assertNull(assembler.receive(frames[0]))
        elapsed += 16_000_000_000L
        assertThrows(Exception::class.java) { assembler.receive(frames[1]) }
        frames.dropLast(1).forEach { assertNull(assembler.receive(it)) }
        val corrupted = frames.last().copyOf()
        corrupted[corrupted.lastIndex]++
        val error = assertThrows(ProtocolException::class.java) { assembler.receive(corrupted) }
        assertEquals(RemoteError.CHECKSUM, error.reason)
        val transfer = frames.mapNotNull { assembler.receive(it) }.single()
        assertEquals(25L, transfer.id)
        assertEquals(7L, transfer.session)
        assertArrayEquals(data, transfer.payload)
    }

}
