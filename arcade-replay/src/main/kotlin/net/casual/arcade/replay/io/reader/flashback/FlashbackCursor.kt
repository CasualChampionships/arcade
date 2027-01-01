/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.io.reader.flashback

import net.casual.arcade.replay.io.reader.ReplayCursor
import net.casual.arcade.replay.io.reader.ReplayPacketData
import net.casual.arcade.replay.io.writer.flashback.ExactEntityPosition
import net.casual.arcade.replay.util.flashback.FlashbackAction
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.network.ConnectionProtocol
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.protocol.configuration.ConfigurationProtocols
import net.minecraft.network.protocol.game.*
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import kotlin.math.max
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

internal class FlashbackCursor(
    private val reader: FlashbackReader,
    private val chunked: FlashbackChunkedReader
): ReplayCursor {
    private var initial: Boolean = true
    private var player: Int = -1
    private var chunk: ChunkPos = ChunkPos.ZERO

    private var tick = 0
    private var respawned = false

    private val tickAsDuration: Duration
        get() = (this.tick * 50).milliseconds

    override fun jumpTo(timestamp: Duration): Boolean {
        val tick = ((timestamp.inWholeMilliseconds / 50) - 1).toInt()
        val updated = this.chunked.jumpTo(max(0, tick), this.tick)
        if (updated != null) {
            this.tick = updated
            this.initial = true
            return true
        }
        return false
    }

    override fun readPackets(): Sequence<ReplayPacketData> {
        return sequence {
            do {
                if (initial || chunked.shouldPlaySnapshot()) {
                    initial = false
                    val packets = ArrayList<ReplayPacketData>()
                    chunked.consumeSnapshot { action, buffer ->
                        processAction(action, buffer, packets::add)
                    }
                    yieldAll(packets)
                }

                while (true) {
                    val packets = ArrayList<ReplayPacketData>()
                    val success = chunked.consumeNextAction { action, buffer ->
                        processAction(action, buffer, packets::add)
                    }
                    yieldAll(packets)
                    if (!success) {
                        break
                    }
                }
            } while (chunked.moveToNextChunk())
        }
    }

    override fun close() {
        this.chunked.close()
    }

    private fun processAction(
        action: FlashbackAction,
        buffer: RegistryFriendlyByteBuf,
        consumer: (ReplayPacketData) -> Unit
    ) {
        when (action) {
            FlashbackAction.NextTick -> this.tick++
            FlashbackAction.ConfigurationPacket -> this.processConfigurationAction(buffer, consumer)
            FlashbackAction.GamePacket -> this.processPlayAction(buffer, consumer)
            FlashbackAction.CacheChunk -> this.processCachedChunk(buffer, consumer)
            FlashbackAction.CreatePlayer -> this.processCreatePlayer(buffer, consumer)
            FlashbackAction.MoveEntities -> this.processMoveEntities(buffer, consumer)
            FlashbackAction.VoiceChat, FlashbackAction.EncodedVoiceChat -> { }
        }
    }

    private fun processConfigurationAction(buffer: RegistryFriendlyByteBuf, consumer: (ReplayPacketData) -> Unit) {
        val packet = ConfigurationProtocols.CLIENTBOUND.codec().decode(buffer)
        consumer.invoke(ReplayPacketData(ConnectionProtocol.CONFIGURATION, packet, this.tickAsDuration))
    }

    private fun processPlayAction(buffer: RegistryFriendlyByteBuf, consumer: (ReplayPacketData) -> Unit) {
        val packet = this.reader.protocol.codec().decode(buffer)
        if (packet is ClientboundLoginPacket) {
            this.player = packet.playerId
        }
        if (packet is ClientboundRespawnPacket) {
            this.respawned = true
        }
        if (packet is ClientboundEntityPositionSyncPacket && packet.id == this.player) {
            val position = packet.position.endPosition()
            this.updateChunkCacheCenter(position.x, position.y, position.z, consumer)
            val change = PositionMoveRotation(position, Vec3.ZERO, packet.yRot, packet.xRot)
            val teleport = ClientboundPlayerPositionPacket(-1, change, setOf())
            consumer.invoke(ReplayPacketData(ConnectionProtocol.PLAY, teleport, this.tickAsDuration, this.respawned))
            this.respawned = false
        }

        consumer.invoke(ReplayPacketData(ConnectionProtocol.PLAY, packet, this.tickAsDuration))
    }

    private fun processCachedChunk(buffer: RegistryFriendlyByteBuf, consumer: (ReplayPacketData) -> Unit) {
        val index = buffer.readVarInt()
        val packet = this.reader.getCachedChunk(index)
        if (packet != null) {
            consumer.invoke(ReplayPacketData(ConnectionProtocol.PLAY, packet, this.tickAsDuration))
        }
    }

    @Suppress("UnusedVariable", "Unused")
    private fun processCreatePlayer(buffer: RegistryFriendlyByteBuf, consumer: (ReplayPacketData) -> Unit) {
        val uuid = buffer.readUUID()
        val x = buffer.readDouble()
        val y = buffer.readDouble()
        val z = buffer.readDouble()
        val xRot = buffer.readFloat()
        val yRot = buffer.readFloat()
        val headRot = buffer.readFloat()
        val velocity = Vec3.STREAM_CODEC.decode(buffer)
        val profile = ByteBufCodecs.GAME_PROFILE.decode(buffer)
        val gamemode = buffer.readVarInt()
        val packet = ClientboundAddEntityPacket(
            this.player, uuid, x, y, z, xRot, yRot, EntityTypes.PLAYER, 0, velocity, headRot.toDouble()
        )
        consumer.invoke(ReplayPacketData(ConnectionProtocol.PLAY, packet, this.tickAsDuration))
        // We teleport the player for chunk recordings
        val teleport = ClientboundPlayerPositionPacket(
            this.player, PositionMoveRotation(Vec3(x, y, z), Vec3.ZERO, yRot, xRot), setOf()
        )
        consumer.invoke(ReplayPacketData(ConnectionProtocol.PLAY, teleport, this.tickAsDuration))
        this.updateChunkCacheCenter(x, y, z, consumer)
    }

    @Suppress("UnusedVariable", "Unused")
    private fun processMoveEntities(buffer: RegistryFriendlyByteBuf, consumer: (ReplayPacketData) -> Unit) {
        val dimensions = buffer.readVarInt()
        for (i in 0..<dimensions) {
            val dimension = buffer.readResourceKey(Registries.DIMENSION)
            val deltas = buffer.readVarInt()
            for (j in 0..<deltas) {
                val id = buffer.readVarInt()
                val exact = ExactEntityPosition.read(buffer)
                val packet = ClientboundTeleportEntityPacket(
                    id,
                    PositionMoveRotation(exact.position, Vec3.ZERO, exact.rotation.y, exact.rotation.x),
                    setOf(),
                    exact.onGround
                )
                consumer.invoke(ReplayPacketData(ConnectionProtocol.PLAY, packet, this.tickAsDuration))
                if (id != this.player) {
                    continue
                }
                val position = ClientboundPlayerPositionPacket(-1, packet.change, setOf())
                consumer.invoke(ReplayPacketData(ConnectionProtocol.PLAY, position, this.tickAsDuration))
                this.updateChunkCacheCenter(exact.position.x, exact.position.y, exact.position.z, consumer)
            }
        }
    }

    private fun updateChunkCacheCenter(x: Double, y: Double, z: Double, consumer: (ReplayPacketData) -> Unit) {
        val pos = ChunkPos.containing(BlockPos.containing(x, y, z))
        if (pos != this.chunk) {
            this.chunk = pos
            val cache = ClientboundSetChunkCacheCenterPacket(this.chunk.x, this.chunk.z)
            consumer.invoke(ReplayPacketData(ConnectionProtocol.PLAY, cache, this.tickAsDuration))
        }
    }
}
