/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.io.reader.flashback

import com.google.common.cache.CacheBuilder
import com.google.common.collect.HashMultimap
import com.google.common.collect.Multimap
import io.netty.buffer.Unpooled
import net.casual.arcade.replay.io.FlashbackIO
import net.casual.arcade.replay.io.reader.ReplayCursor
import net.casual.arcade.replay.io.reader.ReplayReader
import net.casual.arcade.replay.util.ReplayMarker
import net.casual.arcade.replay.util.flashback.FlashbackMeta
import net.casual.arcade.utils.ArcadeUtils
import net.casual.arcade.utils.JsonUtils
import net.minecraft.core.RegistryAccess
import net.minecraft.network.ProtocolInfo
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
import net.minecraft.network.protocol.game.GameProtocols
import net.minecraft.world.phys.Vec2
import java.io.InputStream
import java.nio.file.FileSystems
import java.nio.file.Path
import kotlin.io.path.inputStream
import kotlin.io.path.notExists
import kotlin.io.path.reader
import kotlin.jvm.optionals.getOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

public class FlashbackReader(
    override val path: Path,
    private val registries: RegistryAccess
): ReplayReader {
    private val system = FileSystems.newFileSystem(this.path)
    private val meta = this.readMeta()

    private val cache = CacheBuilder.newBuilder()
        .expireAfterAccess(10.minutes.toJavaDuration())
        .build<Int, ClientboundLevelChunkWithLightPacket>()

    internal val protocol: ProtocolInfo<ClientGamePacketListener> = GameProtocols.CLIENTBOUND_TEMPLATE.bind(
        RegistryFriendlyByteBuf.decorator(this.registries)
    )

    override val duration: Duration = (this.meta.totalTicks * 50).milliseconds

    override fun createCursor(): ReplayCursor {
        return FlashbackCursor(this, FlashbackChunkedReader(this.system, this.registries, this.meta))
    }

    override fun readResourcePack(hash: String): InputStream? {
        // Flashback doesn't have resource pack support yet
        return null
    }

    override fun readMarkers(): Multimap<String?, ReplayMarker> {
        if (this.meta.markers.isEmpty()) {
            return HashMultimap.create()
        }

        val map = HashMultimap.create<String?, ReplayMarker>()
        for ([tick, marker] in this.meta.markers) {
            val time = 50.milliseconds * (tick.toIntOrNull() ?: continue)
            val instance = ReplayMarker(
                marker.description.getOrNull(),
                marker.location.getOrNull()?.position,
                Vec2.ZERO,
                time,
                marker.color
            )
            map.put(marker.description.getOrNull(), instance)
        }
        return map
    }

    override fun close() {
        this.system.close()
        this.cache.invalidateAll()
    }

    internal fun getCachedChunk(index: Int): ClientboundLevelChunkWithLightPacket? {
        val packet = this.cache.getIfPresent(index)
        if (packet != null) {
            return packet
        }
        this.loadChunkCache(index)
        return this.cache.getIfPresent(index)
    }

    private fun loadChunkCache(index: Int) {
        val fileIndex = FlashbackIO.getChunkCacheFileIndex(index)
        val chunks = this.system.getPath(FlashbackIO.CHUNK_CACHES).resolve("$fileIndex")
        if (chunks.notExists()) {
            ArcadeUtils.logger.error("Failed to load chunk caches for file $fileIndex")
            return
        }
        try {
            chunks.inputStream().use { stream ->
                var i = fileIndex * FlashbackIO.LEVEL_CHUNK_CACHE_SIZE
                while (true) {
                    val bytes = stream.readNBytes(4)
                    if (bytes.size < 4) {
                        break
                    }
                    val size = this.bytesToInt(bytes)
                    val data = stream.readNBytes(size)
                    if (data.size < size) {
                        throw IllegalStateException("Failed to read chunk data, ran out of data!")
                    }

                    val packet = this.protocol.codec().decode(Unpooled.wrappedBuffer(data))
                    if (packet !is ClientboundLevelChunkWithLightPacket) {
                        throw IllegalStateException("Chunk cache contains wrong packet type")
                    }
                    this.cache.put(i++, packet)
                }
            }
        } catch (e: Exception) {
            ArcadeUtils.logger.error("Failed to completely load chunk caches for file $fileIndex", e)
        }
    }

    private fun bytesToInt(bytes: ByteArray): Int {
        return ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
    }

    private fun readMeta(): FlashbackMeta {
        var metadata = this.system.getPath(FlashbackIO.METADATA)
        if (metadata.notExists()) {
            metadata = this.system.getPath(FlashbackIO.METADATA_OLD)
            if (metadata.notExists()) {
                throw IllegalStateException("Flashback file has no metadata!")
            }
        }

        return metadata.reader().use {
            JsonUtils.decodeWith(FlashbackMeta.CODEC, it)
        }.orThrow
    }
}
