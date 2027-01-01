/*
 * Copyright (c) 2024 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.utils

import com.mojang.authlib.GameProfile
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.casual.arcade.util.mixins.ClientboundPlayerInfoUpdatePacketAccessor
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.RemoteChatSession
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.network.protocol.game.*
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.*

public fun ClientboundAddEntityPacket(entity: Entity): ClientboundAddEntityPacket {
    return ClientboundAddEntityPacket(
        entity.id,
        entity.uuid,
        entity.x,
        entity.y,
        entity.z,
        entity.xRot,
        entity.yRot,
        entity.type,
        0,
        entity.deltaMovement,
        entity.yHeadRot.toDouble()
    )
}

public fun ClientboundAddEntityPacket.copy(
    id: Int = this.id,
    uuid: UUID = this.uuid,
    x: Double = this.x,
    y: Double = this.y,
    z: Double = this.z,
    xRot: Float = this.xRot,
    yRot: Float = this.yRot,
    type: EntityType<*> = this.type,
    data: Int = this.data,
    movement: Vec3 = this.movement,
    yHeadRot: Double = this.yHeadRot.toDouble()
): ClientboundAddEntityPacket {
    return ClientboundAddEntityPacket(id, uuid, x, y, z, xRot, yRot, type, data, movement, yHeadRot)
}

public fun ClientboundPlayerInfoUpdatePacket(
    actions: EnumSet<ClientboundPlayerInfoUpdatePacket.Action>,
    entries: List<ClientboundPlayerInfoUpdatePacket.Entry>
): ClientboundPlayerInfoUpdatePacket {
    val packet = ClientboundPlayerInfoUpdatePacket(actions, listOf())
    @Suppress("KotlinConstantConditions")
    (packet as ClientboundPlayerInfoUpdatePacketAccessor).arcade_setEntries(entries)
    return packet
}

public fun ClientboundLevelParticlesPacket(
    options: ParticleOptions,
    position: Vec3,
    xDist: Float = 0.0F,
    yDist: Float = 0.0F,
    zDist: Float = 0.0F,
    speed: Float = 0.0F,
    count: Int = 0,
    alwaysRender: Boolean = false,
    overrideLimiter: Boolean = false
): ClientboundLevelParticlesPacket {
    return ClientboundLevelParticlesPacket(
        options, overrideLimiter, alwaysRender, position.x, position.y, position.z, xDist, yDist, zDist, speed, count
    )
}

public fun ClientboundSetCameraPacket(camera: Int): ClientboundSetCameraPacket {
    val buf = FriendlyByteBuf(Unpooled.buffer())
    buf.writeVarInt(camera)
    return ClientboundSetCameraPacket.STREAM_CODEC.decode(buf)
}

public fun ClientboundSetPassengersPacket(vehicle: Int, passengers: IntArray): ClientboundSetPassengersPacket {
    val buf = FriendlyByteBuf(Unpooled.buffer())
    buf.writeVarInt(vehicle)
    buf.writeVarIntArray(passengers)
    return ClientboundSetPassengersPacket.STREAM_CODEC.decode(buf)
}

public fun ClientboundRotateHeadPacket(entity: Int, rot: Byte): ClientboundRotateHeadPacket {
    val buf = FriendlyByteBuf(Unpooled.buffer())
    buf.writeVarInt(entity)
    buf.writeByte(rot.toInt())
    return ClientboundRotateHeadPacket.STREAM_CODEC.decode(buf)
}

public fun ClientboundLoginPacket.copy(
    playerId: Int = this.playerId,
    hardcore: Boolean = this.hardcore,
    levels: Set<ResourceKey<Level>> = this.levels,
    maxPlayers: Int = this.maxPlayers,
    chunkRadius: Int = this.chunkRadius,
    simulationDistance: Int = this.simulationDistance,
    reducedDebugInfo: Boolean = this.reducedDebugInfo,
    showDeathScreen: Boolean = this.showDeathScreen,
    doLimitedCrafting: Boolean = this.doLimitedCrafting,
    commonPlayerSpawnInfo: CommonPlayerSpawnInfo = this.commonPlayerSpawnInfo,
    onlineMode: Boolean = this.onlineMode,
    enforcesSecureChat: Boolean = this.enforcesSecureChat
): ClientboundLoginPacket {
    return ClientboundLoginPacket(
        playerId, hardcore, levels, maxPlayers, chunkRadius, simulationDistance, reducedDebugInfo,
        showDeathScreen, doLimitedCrafting, commonPlayerSpawnInfo, onlineMode, enforcesSecureChat
    )
}

public fun ClientboundPlayerInfoUpdatePacket.Entry.copy(
    profileId: UUID = this.profileId,
    profile: GameProfile? = this.profile,
    listed: Boolean = this.listed,
    latency: Int = this.latency,
    gameMode: GameType = this.gameMode,
    displayName: Component? = this.displayName,
    showHat: Boolean = this.showHat,
    listOrder: Int = this.listOrder,
    chatSession: RemoteChatSession.Data? = this.chatSession
): ClientboundPlayerInfoUpdatePacket.Entry {
    return ClientboundPlayerInfoUpdatePacket.Entry(
        profileId, profile, listed, latency, gameMode, displayName, showHat, listOrder, chatSession
    )
}

public fun Packet<*>.asClientGamePacket(): Packet<ClientGamePacketListener> {
    @Suppress("UNCHECKED_CAST")
    return this as Packet<ClientGamePacketListener>
}

public inline fun <T> ClientboundBundlePacket.modify(
    context: T,
    modifier: (T, Packet<*>) -> Packet<*>?
): ClientboundBundlePacket {
    val updated = ArrayList<Packet<*>>()
    for (sub in this.subPackets()) {
        val new = modifier.invoke(context, sub) ?: continue
        if (new is ClientboundBundlePacket) {
            updated.addAll(new.subPackets())
        } else {
            updated.add(new)
        }
    }
    @Suppress("UNCHECKED_CAST")
    return ClientboundBundlePacket(updated as List<Packet<in ClientGamePacketListener>>)
}

public fun Packet<*>.getDebugName(): String {
    return if (this is ClientboundCustomPayloadPacket) {
        "CustomPayload(${this.payload.type().id})"
    } else {
        this.type().id.toString()
    }
}

public fun ByteBuf.toByteArray(): ByteArray {
    val bytes = ByteArray(this.readableBytes())
    this.readBytes(bytes)
    return bytes
}