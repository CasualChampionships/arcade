/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.suggestion.Suggestions
import net.casual.arcade.commands.manager.ServerCommandManager
import net.casual.arcade.replay.viewer.ReplayViewerUtils.getReplayViewer
import net.minecraft.commands.CommandSource
import net.minecraft.commands.Commands
import net.minecraft.commands.ParseContext
import net.minecraft.commands.ServerPlayerSuggestionContext
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.server.MinecraftServer
import java.util.concurrent.CompletableFuture

internal class ReplayViewerCommandManager(
    private val session: ReplayViewerSession,
    server: MinecraftServer
): ServerCommandManager(server) {
    fun sendCommands(viewer: ReplayViewer) {
        viewer.send(this.suggestionBox.toPacket(viewer.player))
    }

    fun performCommand(viewer: ReplayViewer, command: String) {
        val source = viewer.player.createCommandSourceStack().withSource(ReplayViewerCommandSource(viewer))
        val result = this.parseBox.parse(command, ParseContext.of(source))
        Commands.performCommand(source, result, command)
    }

    fun suggest(viewer: ReplayViewer, command: String): CompletableFuture<Suggestions> {
        val reader = StringReader(command)
        if (reader.canRead() && reader.peek() == '/') {
            reader.skip()
        }
        val result = this.suggestionBox.parse(reader, ServerPlayerSuggestionContext(viewer.player))
        return result.computeSuggestions().thenApply { suggestions ->
            if (suggestions.list.size <= MAX_SUGGESTIONS) {
                suggestions
            } else {
                Suggestions(suggestions.range, suggestions.list.subList(0, MAX_SUGGESTIONS))
            }
        }
    }

    override fun resendCommands() {
        for (viewer in this.session.viewers()) {
            if (viewer.connection.getReplayViewer() === viewer) {
                this.sendCommands(viewer)
            }
        }
    }

    private class ReplayViewerCommandSource(private val viewer: ReplayViewer): CommandSource {
        override fun sendSystemMessage(component: Component) {
            this.viewer.send(ClientboundSystemChatPacket(component, false))
        }

        override fun acceptsSuccess(): Boolean {
            return true
        }

        override fun acceptsFailure(): Boolean {
            return true
        }

        override fun shouldInformAdmins(): Boolean {
            return true
        }
    }

    private companion object {
        const val MAX_SUGGESTIONS = 1000
    }
}
