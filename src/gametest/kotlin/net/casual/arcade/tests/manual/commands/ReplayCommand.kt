package net.casual.arcade.tests.manual.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import kotlinx.atomicfu.atomic
import net.casual.arcade.commands.utils.argument
import net.casual.arcade.commands.utils.executes
import net.casual.arcade.commands.utils.literal
import net.casual.arcade.commands.utils.success
import net.casual.arcade.events.GlobalEventHandler
import net.casual.arcade.events.server.player.PlayerLoginEvent
import net.casual.arcade.events.utils.register
import net.casual.arcade.replay.command.BasicReplayCommand
import net.casual.arcade.replay.io.ReplayFormat
import net.casual.arcade.replay.recorder.player.ReplayPlayerRecorder
import net.casual.arcade.replay.recorder.player.ReplayPlayerRecorders
import net.casual.arcade.replay.recorder.settings.SimpleRecorderSettings
import net.casual.arcade.pack.PackInfo
import net.casual.arcade.pack.utils.ResourcePackUtils.sendResourcePack
import net.casual.arcade.replay.viewer.ReplayViewerSession
import net.casual.arcade.replay.viewer.ReplayViewerSessions
import net.casual.arcade.replay.viewer.settings.ReplayViewerSettings
import net.casual.arcade.replay.viewer.settings.SimpleReplayViewerSettings
import net.casual.arcade.utils.ArcadeUtils
import net.casual.arcade.utils.network.ResolvableURL
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.arguments.StringArgument
import net.minecraft.server.level.ServerPlayer
import java.nio.file.Path
import kotlin.io.path.createDirectories

@Suppress("unused")
object ReplayCommand: BasicReplayCommand(ArcadeUtils.path.resolve("replays").createDirectories()) {
    private val auto = atomic(false)

    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return super.create(buildContext).apply {
            literal("resource-pack") {
                literal("push") {
                    argument("url", StringArgument.string()) {
                        executes(::pushResourcePack)
                    }
                }
            }
            literal("enable-auto") {
                executes(::enableAutomaticRecording)
            }
        }
    }

    override fun createPlayerRecorder(player: ServerPlayer, path: Path, format: ReplayFormat): ReplayPlayerRecorder {
        return ReplayPlayerRecorders.create(
            player, path, format, SimpleRecorderSettings.DEFAULT.copy(recordVoiceChat = true, recordHotbar = true)
        )
    }

    override fun createSession(
        path: Path,
        player: ServerPlayer
    ): ReplayViewerSession {
        val settings = SimpleReplayViewerSettings.DEFAULT.copy(
            session = ReplayViewerSettings.Session.DEFAULT
        )
        return ReplayViewerSessions.create(path, player, settings)
    }

    private fun pushResourcePack(context: CommandContext<CommandSourceStack>): Int {
        val url = StringArgument.getString(context, "url")
        val player = context.source.playerOrException
        player.sendResourcePack(PackInfo(ResolvableURL.from(url), "", false, null), buffer = true)
        return context.source.success("Successfully sent resource pack")
    }

    private fun enableAutomaticRecording(context: CommandContext<CommandSourceStack>) {
        if (!this.auto.compareAndSet(expect = false, update = true)) {
            return
        }

        GlobalEventHandler.Server.register<PlayerLoginEvent> { (server, profile, connection) ->
            val recorder = ReplayPlayerRecorders.create(
                server, profile, connection, this.path, ReplayFormat.Flashback, SimpleRecorderSettings.DEFAULT
            )
            recorder.onStart()
            recorder.afterLogin()
        }
    }
}