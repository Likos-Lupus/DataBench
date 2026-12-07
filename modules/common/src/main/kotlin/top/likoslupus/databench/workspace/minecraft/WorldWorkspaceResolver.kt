package top.likoslupus.databench.workspace.minecraft

import net.minecraft.client.Minecraft
import net.minecraft.client.server.IntegratedServer
import net.minecraft.world.level.storage.LevelResource
import net.minecraft.world.level.validation.DirectoryValidator
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import java.nio.file.Path

sealed interface WorkspaceResolution {

    data class Available(
        val server: IntegratedServer,
        val root: Path,
        val validator: DirectoryValidator,
    ) : WorkspaceResolution

    data object NoWorld : WorkspaceResolution

    data object RemoteServer : WorkspaceResolution

    data class Unavailable(val error: WorkspaceError) : WorkspaceResolution

}

object WorldWorkspaceResolver {

    fun resolve(minecraft: Minecraft): WorkspaceResolution {
        val server = minecraft.singleplayerServer
            ?: return when {
                minecraft.connection != null -> WorkspaceResolution.RemoteServer
                else -> WorkspaceResolution.NoWorld
            }
        if (!server.isRunning || server.isStopped) {
            return WorkspaceResolution.NoWorld
        }

        return try {
            val root = server.getWorldPath(LevelResource.DATAPACK_DIR)
                    .toAbsolutePath()
                    .normalize()
            WorkspaceResolution.Available(
                server = server,
                root = root,
                validator = minecraft.levelSource.worldDirValidator,
            )
        } catch (exception: Exception) {
            WorkspaceResolution.Unavailable(
                WorkspaceError.Io(exception.message)
            )
        }
    }

}
