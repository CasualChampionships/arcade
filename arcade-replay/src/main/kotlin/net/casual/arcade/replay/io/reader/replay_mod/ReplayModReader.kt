/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.io.reader.replay_mod

import com.google.common.collect.HashMultimap
import com.google.common.collect.Multimap
import com.replaymod.replaystudio.io.ReplayInputStream
import com.replaymod.replaystudio.lib.viaversion.api.protocol.packet.State
import com.replaymod.replaystudio.lib.viaversion.api.protocol.version.ProtocolVersion
import com.replaymod.replaystudio.protocol.PacketTypeRegistry
import com.replaymod.replaystudio.replay.ZipReplayFile
import com.replaymod.replaystudio.studio.ReplayStudio
import net.casual.arcade.replay.io.ReplayModIO
import net.casual.arcade.replay.io.reader.ReplayCursor
import net.casual.arcade.replay.io.reader.ReplayReader
import net.casual.arcade.replay.util.ReplayMarker
import net.casual.arcade.utils.ArcadeUtils
import net.minecraft.SharedConstants
import net.minecraft.core.RegistryAccess
import net.minecraft.network.ProtocolInfo
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.GameProtocols
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

public class ReplayModReader(
    override val path: Path,
    registries: RegistryAccess
): ReplayReader {
    private val replay = ZipReplayFile(ReplayStudio(), this.path.toFile())

    internal val protocol: ProtocolInfo<ClientGamePacketListener> = GameProtocols.CLIENTBOUND_TEMPLATE.bind(
        RegistryFriendlyByteBuf.decorator(registries)
    )

    override val duration: Duration
        get() = this.replay.metaData.duration.milliseconds

    override fun createCursor(): ReplayCursor {
        return ReplayModCursor(this)
    }

    override fun readResourcePack(hash: String): InputStream? {
        return this.replay.getResourcePack(hash).orNull()
    }

    override fun readMarkers(): Multimap<String?, ReplayMarker> {
        val markers = this.replay.markers.orNull()
        if (markers.isNullOrEmpty()) {
            return HashMultimap.create()
        }

        val multimap = HashMultimap.create<String?, ReplayMarker>()
        for (marker in markers) {
            val instance = ReplayMarker(
                marker.name,
                Vec3(marker.x, marker.y, marker.z),
                Vec2(marker.pitch, marker.yaw),
                marker.time.milliseconds,
                0xFF0000
            )
            multimap.put(marker.name, instance)
        }
        return multimap
    }

    override fun close() {
        try {
            this.replay.close()
            ReplayModIO.deleteCaches(this.path)
        } catch (e: IOException) {
            ArcadeUtils.logger.error("Failed to close replay file being viewed at ${this.path}")
        }
    }

    internal fun openPacketData(): ReplayInputStream {
        val version = ProtocolVersion.getProtocol(SharedConstants.getProtocolVersion())
        return this.replay.getPacketData(PacketTypeRegistry.get(version, State.CONFIGURATION))
    }

    internal fun getResourcePackHash(index: Int): String? {
        return this.replay.resourcePackIndex?.get(index)
    }
}
