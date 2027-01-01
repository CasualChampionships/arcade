/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.io.reader.replay_mod

import com.replaymod.replaystudio.PacketData
import com.replaymod.replaystudio.lib.viaversion.api.protocol.packet.State
import net.casual.arcade.replay.io.reader.ReplayCursor
import net.casual.arcade.replay.io.reader.ReplayPacketData
import net.casual.arcade.replay.io.reader.ReplayReader
import net.casual.arcade.replay.viewer.ReplayViewerUtils.toClientboundConfigurationPacket
import net.casual.arcade.replay.viewer.ReplayViewerUtils.toClientboundPlayPacket
import net.casual.arcade.utils.ArcadeUtils
import net.minecraft.network.ConnectionProtocol
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

internal class ReplayModCursor(private val reader: ReplayModReader): ReplayCursor {
    override fun jumpTo(timestamp: Duration): Boolean {
        return false
    }

    override fun readPackets(): Sequence<ReplayPacketData> {
        return sequence {
            reader.openPacketData().use { stream ->
                var data: PacketData? = stream.readPacket()
                while (data != null) {
                    val pair = when (data.packet.registry.state) {
                        State.CONFIGURATION -> ConnectionProtocol.CONFIGURATION to data.packet.toClientboundConfigurationPacket()
                        State.PLAY -> ConnectionProtocol.PLAY to data.packet.toClientboundPlayPacket(reader.protocol)
                        else -> null
                    }
                    if (pair != null) {
                        val reference = data
                        val packet = modifyPacket(pair.second)
                        yield(ReplayPacketData(pair.first, packet, data.time.milliseconds, release = reference::release))
                    } else {
                        data.release()
                    }
                    data = stream.readPacket()
                }
            }
        }
    }

    override fun close() {

    }

    private fun modifyPacket(packet: Packet<*>): Packet<*> {
        if (packet is ClientboundResourcePackPushPacket && packet.url.startsWith("replay://")) {
            val request = packet.url.removePrefix("replay://").toIntOrNull()
                ?: throw IllegalStateException("Malformed replay packet url")
            val hash = this.reader.getResourcePackHash(request)
            if (hash == null) {
                ArcadeUtils.logger.error("Unknown replay resource pack index, $request for replay ${this.reader.path}")
                return packet
            }

            val url = ReplayReader.EMBEDDED_RESOURCE_PACK_URL
            return ClientboundResourcePackPushPacket(packet.id, url, hash, packet.required, packet.prompt)
        }
        return packet
    }
}
