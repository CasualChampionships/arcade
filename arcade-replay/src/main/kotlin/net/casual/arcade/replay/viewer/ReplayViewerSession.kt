/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer

import kotlinx.atomicfu.atomic
import kotlinx.coroutines.*
import net.casual.arcade.pack.host.GlobalPackHost
import net.casual.arcade.replay.io.reader.ReplayReader
import net.casual.arcade.replay.util.ReplayMarker
import net.casual.arcade.replay.viewer.ReplayViewerUtils.getViewingReplay
import net.casual.arcade.utils.ArcadeUtils
import net.casual.arcade.utils.ClientboundPlayerInfoUpdatePacket
import net.casual.arcade.utils.DateTimeUtils.formatHHMMSS
import net.casual.arcade.utils.component.*
import net.casual.arcade.utils.copy
import net.casual.arcade.utils.player.server
import net.minecraft.client.Minecraft
import net.minecraft.network.ConnectionProtocol
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket
import net.minecraft.network.protocol.game.*
import net.minecraft.network.protocol.game.ClientboundGameEventPacket.CHANGE_GAME_MODE
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerBossEvent
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.BossEvent.BossBarColor
import net.minecraft.world.BossEvent.BossBarOverlay
import net.minecraft.world.entity.Relative
import net.minecraft.world.phys.Vec3
import java.io.InputStream
import java.nio.file.Path
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.nameWithoutExtension
import kotlin.jvm.optionals.getOrElse
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

public class ReplayViewerSession internal constructor(
    private val reader: ReplayReader,
    owner: ServerPlayer
) {
    public val id: UUID = UUID.randomUUID()

    @OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
    private val dispatcher: ExecutorCoroutineDispatcher = newSingleThreadContext("replay-viewer")
    private val scope = CoroutineScope(this.dispatcher + SupervisorJob())

    @Volatile
    private var stream: Job? = null

    private val cursor = this.reader.createCursor()
    private val markers by lazy { this.reader.readMarkers() }

    private val viewers = CopyOnWriteArrayList<ReplayViewer>()

    private var started = false
    private val closed = atomic(false)

    private var tickSpeed = 20.0F
    private var tickFrozen = false

    private var lastSentProgress = Duration.INFINITE
    private var target = Duration.ZERO

    internal val packs = ReplayViewerPackProvider(this)
    internal val bossbar = ServerBossEvent(UUID.randomUUID(), Component.empty(), BossBarColor.BLUE, BossBarOverlay.PROGRESS)

    @Volatile
    internal var position: Vec3 = Vec3.ZERO
        private set

    public val owner: ReplayViewer = ReplayViewer(this, owner.connection)
    public val server: MinecraftServer = owner.server

    public val path: Path
        get() = this.reader.path

    public val duration: Duration
        get() = this.reader.duration

    public val isClosed: Boolean
        get() = this.closed.value

    @Volatile
    public var progress: Duration = Duration.ZERO
        private set
    @Volatile
    public var speedMultiplier: Float = 1.0F
        private set
    @Volatile
    public var paused: Boolean = false
        private set

    init {
        this.viewers.add(this.owner)
    }

    public fun viewers(): List<ReplayViewer> {
        return Collections.unmodifiableList(this.viewers)
    }

    public fun start() {
        if (this.started || this.isClosed) {
            return
        }
        if (this.owner.connection.getViewingReplay() != null) {
            ArcadeUtils.logger.error("Player ${this.owner.player.scoreboardName} tried watching 2 replays at once?!")
            return
        }
        this.started = true

        GlobalPackHost.add(this.packs)
        this.owner.setForReplayView()

        this.execute { restart() }
    }

    public fun close() {
        this.close(null)
    }

    public fun jumpTo(timestamp: Duration): Boolean {
        if (timestamp.isNegative() || timestamp > this.duration) {
            return false
        }

        this.execute {
            if (cursor.jumpTo(timestamp) || progress > timestamp) {
                restart()
            }
            target = timestamp
        }
        return true
    }

    public fun jumpToMarker(name: String?, offset: Duration): Boolean {
        val markers = this.markers[name].sortedBy { it.timestamp }
        if (markers.isEmpty()) {
            return false
        }
        val marker = markers.firstOrNull { it.timestamp > this.progress } ?: markers.first()
        return this.jumpTo(marker.timestamp + offset)
    }

    public fun getMarkers(): List<ReplayMarker> {
        return this.markers.values().sortedBy { it.timestamp }
    }

    public fun setSpeed(speed: Float) {
        if (speed <= 0) {
            throw IllegalArgumentException("Cannot set non-positive speed multiplier!")
        }
        this.speedMultiplier = speed
        this.execute { broadcast(getTickingStatePacket()) }
    }

    public fun setPaused(paused: Boolean): Boolean {
        if (this.paused == paused) {
            return false
        }
        this.paused = paused
        this.execute {
            broadcast(getTickingStatePacket())
            updateProgress(progress, force = true)
        }
        return true
    }

    internal fun readResourcePack(hash: String): InputStream? {
        return this.reader.readResourcePack(hash)
    }

    private fun close(message: Component?) {
        if (!this.closed.compareAndSet(expect = false, update = true)) {
            return
        }

        val session = this
        this.stream?.cancel()
        this.scope.launch {
            try {
                if (session.started) {
                    for (viewer in session.viewers) {
                        if (!viewer.disconnected) {
                            viewer.removeReplayState()
                        }
                    }
                }
                session.cursor.close()
                session.reader.close()

                withContext(session.server.asCoroutineDispatcher()) {
                    GlobalPackHost.remove(session.packs)
                    if (session.started) {
                        for (viewer in session.viewers) {
                            if (!viewer.disconnected) {
                                viewer.restoreToServer()
                                if (message != null) {
                                    viewer.player.sendSystemMessage(message)
                                }
                            }
                        }
                    }
                    ReplayViewerSessions.remove(session)
                }
            } finally {
                session.dispatcher.close()
            }
        }
    }

    private fun execute(block: suspend CoroutineScope.() -> Unit) {
        if (!this.isClosed) {
            this.scope.launch(block = block)
        }
    }

    private fun restart() {
        if (!this.started || this.isClosed) {
            return
        }
        this.stream?.cancel()
        this.target = Duration.ZERO

        for (viewer in this.viewers) {
            viewer.resetReplayState()
        }

        this.stream = this.scope.launch {
            // Un-lazy the markers
            markers

            try {
                streamReplay()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ArcadeUtils.logger.error("Exception while viewing replay", e)
                close(Component.literal("Exception while viewing replay, see logs for more info").red())
            }
        }
    }

    private suspend fun streamReplay() {
        val context = currentCoroutineContext()
        var lastTime = Duration.ZERO
        val iterator = this.cursor.readPackets().iterator()
        while (context.isActive && iterator.hasNext()) {
            val element = iterator.next()

            element.use { (protocol, packet, timestamp, teleported) ->
                if (protocol == ConnectionProtocol.PLAY && timestamp > this.target) {
                    delay((timestamp - lastTime) / this.speedMultiplier.toDouble())
                }

                while (this.shouldPauseStreaming()) {
                    delay(50.milliseconds)
                }

                this.playbackPacket(protocol, packet, timestamp, teleported)

                if (protocol == ConnectionProtocol.PLAY) {
                    this.updateProgress(timestamp)
                    lastTime = timestamp
                }
            }
        }
    }

    private fun playbackPacket(protocol: ConnectionProtocol, packet: Packet<*>, time: Duration, teleported: Boolean) {
        // We don't reconfigure the client, so we just ignore config packets,
        // this should probably be reworked at some point...
        if (protocol == ConnectionProtocol.CONFIGURATION && packet !is ClientboundResourcePackPushPacket) {
            return
        }

        val modified = this.modifyPacket(packet) ?: return
        val seeking = time < this.target
        for (viewer in this.viewers) {
            viewer.receive(modified, teleported, seeking)
        }
    }

    private fun modifyPacket(packet: Packet<*>): Packet<*>? {
        when (packet) {
            // We don't want the viewing player to be able to die
            is ClientboundSetHealthPacket -> return null
            is ClientboundGameEventPacket -> {
                if (packet.event == CHANGE_GAME_MODE) {
                    return null
                }
            }
            is ClientboundPlayerPositionPacket -> {
                if (!packet.relatives.containsAll(setOf(Relative.X, Relative.Y, Relative.Z))) {
                    this.position = packet.change.position
                }
            }
            is ClientboundLoginPacket -> {
                // Give the viewer a different ID to not conflict
                // with any entities in the replay
                return packet.copy(playerId = ReplayViewer.VIEWER_ID)
            }
            is ClientboundPlayerInfoUpdatePacket -> {
                if (packet.actions().contains(Action.INITIALIZE_CHAT)) {
                    val entries = packet.entries().map { entry -> entry.copy(chatSession = null) }
                    return ClientboundPlayerInfoUpdatePacket(packet.actions(), entries)
                }
            }
            is ClientboundPlayerChatPacket -> {
                // We don't want to deal with chat validation...
                val message = packet.unsignedContent.getOrElse { Component.literal(packet.body.content) }
                val decorated = packet.chatType.decorate(message)
                return ClientboundSystemChatPacket(decorated, false)
            }
            is ClientboundTickingStatePacket -> {
                this.tickSpeed = packet.tickRate
                this.tickFrozen = packet.isFrozen
                return this.getTickingStatePacket()
            }
        }
        return packet
    }

    private fun updateProgress(progress: Duration, force: Boolean = false) {
        this.progress = progress
        if (!force && abs((this.lastSentProgress - progress).inWholeMilliseconds) < 500) {
            return
        }
        this.lastSentProgress = progress

        val title = Component.empty()
            .append(Component.literal(this.reader.path.nameWithoutExtension).lime())
            .append(" ")
            .append(Component.literal(progress.formatHHMMSS()).yellow().bold())
        if (this.paused) {
            title.append(Component.literal(" (PAUSED)").teal())
        }
        this.bossbar.name = title
        this.bossbar.progress = progress.div(this.reader.duration).toFloat()

        val progressPacket = ClientboundBossEventPacket.createUpdateProgressPacket(this.bossbar)
        val namePacket = ClientboundBossEventPacket.createUpdateNamePacket(this.bossbar)
        for (viewer in this.viewers) {
            viewer.sendProgress(progressPacket, namePacket)
        }
    }

    private fun shouldPauseStreaming(): Boolean {
        return this.paused || (this.server.isSingleplayer && Minecraft.getInstance().isPaused)
    }

    private fun getTickingStatePacket(): ClientboundTickingStatePacket {
        return ClientboundTickingStatePacket(this.tickSpeed * this.speedMultiplier, this.paused || this.tickFrozen)
    }

    private fun broadcast(packet: Packet<*>) {
        for (viewer in this.viewers) {
            viewer.send(packet)
        }
    }
}