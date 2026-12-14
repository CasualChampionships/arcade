/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer

import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.casual.arcade.commands.utils.requiresPlayer
import net.casual.arcade.replay.ducks.ReplayViewable
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.ProtocolInfo
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.configuration.ConfigurationProtocols
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.server.network.ServerGamePacketListenerImpl
import com.replaymod.replaystudio.protocol.Packet as ReplayPacket

public object ReplayViewerUtils {
    private val NOT_VIEWING_REPLAY = SimpleCommandExceptionType(Component.literal("You are not viewing a replay"))

    public fun ReplayPacket.toClientboundPlayPacket(protocol: ProtocolInfo<ClientGamePacketListener>): Packet<*> {
        val wrapper = FriendlyByteBuf(Unpooled.buffer())
        useByteBuf(this.buf) { buf ->
            try {
                wrapper.writeVarInt(this.id)
                wrapper.writeBytes(buf)
                return protocol.codec().decode(wrapper)
            } finally {
                wrapper.release()
            }
        }
    }

    public fun ReplayPacket.toClientboundConfigurationPacket(): Packet<*> {
        val wrapper = FriendlyByteBuf(Unpooled.buffer())
        useByteBuf(this.buf) { buf ->
            try {
                wrapper.writeVarInt(this.id)
                wrapper.writeBytes(buf)
                return ConfigurationProtocols.CLIENTBOUND.codec().decode(wrapper)
            } finally {
                wrapper.release()
            }
        }
    }

    private inline fun <T> useByteBuf(buf: com.github.steveice10.netty.buffer.ByteBuf, block: (ByteBuf) -> T): T {
        // When we compile we map steveice10.netty -> io.netty
        // We just need this check for dev environment
        @Suppress("USELESS_IS_CHECK", "IMPOSSIBLE_IS_CHECK_WARNING")
        if ((buf as Any) is ByteBuf) {
            @Suppress("CAST_NEVER_SUCCEEDS")
            return block(buf as ByteBuf)
        }

        val array = ByteArray(buf.readableBytes())
        buf.readBytes(array)
        val copy = Unpooled.wrappedBuffer(array)
        try {
            return block(copy)
        } finally {
            copy.release()
        }
    }

    public fun ServerGamePacketListenerImpl.getReplayViewer(): ReplayViewer? {
        return (this as ReplayViewable).arcade_getViewingReplay()
    }

    @Throws(CommandSyntaxException::class)
    public fun CommandSourceStack.getReplayViewer(): ReplayViewer {
        return this.playerOrException.connection.getReplayViewer() ?: throw NOT_VIEWING_REPLAY.create()
    }

    public fun <T: ArgumentBuilder<CommandSourceStack, T>> ArgumentBuilder<CommandSourceStack, T>.requiresReplayOwner(): T {
        return this.requiresPlayer { player -> player.connection.getReplayViewer()?.isOwner == true }
    }

    public fun <T: ArgumentBuilder<CommandSourceStack, T>> ArgumentBuilder<CommandSourceStack, T>.requiresReplayControl(): T {
        return this.requiresPlayer { player -> player.connection.getReplayViewer()?.canControl == true }
    }

    internal fun ServerGamePacketListenerImpl.sendReplayPacket(packet: Packet<*>) {
        (this as ReplayViewable).arcade_sendReplayViewerPacket(packet)
    }

    internal fun ServerGamePacketListenerImpl.startViewingReplay(viewer: ReplayViewer) {
        (this as ReplayViewable).arcade_startViewingReplay(viewer)
    }

    internal fun ServerGamePacketListenerImpl.stopViewingReplay() {
        (this as ReplayViewable).arcade_stopViewingReplay()
    }
}
