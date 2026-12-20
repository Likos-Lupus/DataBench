package top.likoslupus.databench.minecraft.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import top.likoslupus.databench.protocol.WorkspaceProtocol

class WorkspacePayload(val bytes: ByteArray) : CustomPacketPayload {

    override fun type() =
        TYPE

    companion object {

        val TYPE =
            CustomPacketPayload.Type<WorkspacePayload>(Identifier.parse(WorkspaceProtocol.CHANNEL))
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, WorkspacePayload> {
            override fun encode(buffer: RegistryFriendlyByteBuf, payload: WorkspacePayload) {
                require(payload.bytes.size in 1..WorkspaceProtocol.MAX_FRAME)
                buffer.writeBytes(payload.bytes)
            }

            override fun decode(buffer: RegistryFriendlyByteBuf): WorkspacePayload {
                val size = buffer.readableBytes()
                require(size in 1..WorkspaceProtocol.MAX_FRAME)
                return WorkspacePayload(ByteArray(size).also { buffer.readBytes(it) })
            }
        }

    }

}
