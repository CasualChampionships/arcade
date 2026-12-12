/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.gametest.utils

import com.mojang.authlib.GameProfile
import io.netty.channel.embedded.EmbeddedChannel
import net.casual.arcade.npc.FakePlayer
import net.casual.arcade.npc.network.FakeConnection
import net.casual.arcade.npc.network.FakeGamePacketListenerImpl
import net.casual.arcade.utils.getDebugName
import net.minecraft.network.Connection
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ClientInformation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.network.CommonListenerCookie
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * A [net.casual.arcade.npc.FakePlayer] that records the clientbound packets sent to it.
 *
 * This is useful for testing packet based features, especially when packets
 * are modified via events/mixins. The packets are recorded via the [net.minecraft.network.Connection]'s
 * channel, so any mixins into [net.minecraft.server.network.ServerCommonPacketListenerImpl.send]
 * are accounted for.
 */
public open class TestFakePlayer(
    server: MinecraftServer,
    level: ServerLevel,
    profile: GameProfile,
    info: ClientInformation
): FakePlayer(server, level, profile, info) {
    private val recorded = ArrayList<Packet<*>>()

    private lateinit var channel: EmbeddedChannel

    override fun createRespawned(
        server: MinecraftServer,
        level: ServerLevel,
        profile: GameProfile,
        info: ClientInformation
    ): FakePlayer {
        return TestFakePlayer(server, level, profile, info)
    }

    override fun createConnection(
        server: MinecraftServer,
        connection: Connection,
        cookie: CommonListenerCookie
    ): FakeGamePacketListenerImpl {
        this.channel = (connection as FakeConnection).embedded
        return object: FakeGamePacketListenerImpl(server, connection, this, cookie) {
            override fun receivesPackets(): Boolean {
                return true
            }
        }
    }

    override fun load(input: ValueInput) {

    }

    override fun saveWithoutId(output: ValueOutput) {

    }

    public fun packets(): List<Packet<*>> {
        this.drain()
        return this.recorded
    }

    public fun flattenedPackets(): List<Packet<*>> {
        return this.packets().flatMap { packet ->
            if (packet is ClientboundBundlePacket) packet.subPackets() else listOf(packet)
        }
    }

    /**
     * Discards recorded packets.
     */
    public fun clearPackets() {
        this.drain()
        this.recorded.clear()
    }

    public fun packetsAsString(): String {
        return this.flattenedPackets().joinToString { packet -> packet.getDebugName() }
    }

    public inline fun <reified T: Packet<*>> sent(
        flattened: Boolean = true,
        predicate: (T) -> Boolean = { true }
    ): List<T> {
        val packets = if (flattened) this.flattenedPackets() else this.packets()
        return packets.filterIsInstance<T>().filter(predicate)
    }

    private fun drain() {
        this.channel.flush()
        while (true) {
            val message = this.channel.readOutbound<Any>() ?: break
            if (message is Packet<*>) {
                this.recorded.add(message)
            }
        }
    }
}