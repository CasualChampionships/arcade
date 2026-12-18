/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer

import kotlinx.atomicfu.atomic
import kotlinx.coroutines.*
import net.casual.arcade.events.GlobalEventHandler
import net.casual.arcade.pack.host.GlobalPackHost
import net.casual.arcade.replay.events.viewer.ReplayViewerJoinEvent
import net.casual.arcade.replay.events.viewer.ReplayViewerLeaveEvent
import net.casual.arcade.replay.events.viewer.ReplayViewerSessionCloseEvent
import net.casual.arcade.replay.events.viewer.ReplayViewerSessionStartEvent
import net.casual.arcade.replay.io.reader.ReplayReader
import net.casual.arcade.replay.util.ReplayMarker
import net.casual.arcade.replay.viewer.ReplayViewerUtils.getReplayViewer
import net.casual.arcade.replay.viewer.settings.ReplayViewerSettings
import net.casual.arcade.utils.ArcadeUtils
import net.casual.arcade.utils.ClientboundPlayerInfoUpdatePacket
import net.casual.arcade.utils.component.red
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
import kotlin.jvm.optionals.getOrElse
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

public class ReplayViewerSession internal constructor(
    private val reader: ReplayReader,
    public val settings: ReplayViewerSettings,
    owner: ServerPlayer,
) {
    public val id: UUID = UUID.randomUUID()

    @OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
    private val dispatcher: ExecutorCoroutineDispatcher = newSingleThreadContext("replay-viewer")
    private val job = SupervisorJob()
    private val scope = CoroutineScope(this.dispatcher + this.job)
    private val serverDispatcher = owner.server.asCoroutineDispatcher()

    @Volatile
    private var stream: Job? = null

    private val cursor = this.reader.createCursor()
    private val markers by lazy { this.reader.readMarkers() }

    // Modified only on the server-thread
    // This contains all the viewers in this session
    private val viewers = CopyOnWriteArrayList<ReplayViewer>()

    // Accessed only on the session thread
    // This contains all the "active" viewers, i.e. caught up
    // and watching the current stream of packets
    private val attached = ArrayList<ReplayViewer>()

    private var started = false
    private val closed = atomic(false)

    private var tickSpeed = 20.0F
    private var tickFrozen = false

    private var lastSentProgress = Duration.INFINITE
    private var lastTimestamp: Duration? = null
    private var target = Duration.ZERO

    internal val commands = ReplayViewerCommandManager(this, owner.server)
    internal val packs = ReplayViewerPackProvider(this)
    internal val bossbar = ServerBossEvent(UUID.randomUUID(), Component.empty(), BossBarColor.BLUE, BossBarOverlay.PROGRESS)

    @Volatile
    internal var position: Vec3 = Vec3.ZERO
        private set

    public val server: MinecraftServer = owner.server

    @Volatile
    public var owner: ReplayViewer = ReplayViewer(this, owner.connection)
        private set
    @Volatile
    public var progress: Duration = Duration.ZERO
        private set
    @Volatile
    public var speedMultiplier: Float = 1.0F
        private set
    @Volatile
    public var paused: Boolean = false
        private set

    public val path: Path
        get() = this.reader.path

    public val duration: Duration
        get() = this.reader.duration

    public val isClosed: Boolean
        get() = this.closed.value

    init {
        for (command in this.settings.commands) {
            this.commands.register(command)
        }

        this.viewers.add(this.owner)
        this.job.invokeOnCompletion { this.dispatcher.close() }
    }

    public fun viewers(): List<ReplayViewer> {
        return Collections.unmodifiableList(this.viewers)
    }

    public fun start() {
        if (this.started || this.isClosed) {
            return
        }
        if (this.owner.connection.getReplayViewer() != null) {
            ArcadeUtils.logger.error("Player ${this.owner.player.scoreboardName} tried watching 2 replays at once?!")
            this.close()
            return
        }
        this.started = true

        GlobalPackHost.add(this.packs)
        this.owner.setForReplayView()

        this.execute {
            attached.add(owner)
            restart()
        }
        GlobalEventHandler.Server.broadcast(ReplayViewerSessionStartEvent(this))
    }

    public fun join(player: ServerPlayer): ReplayViewer {
        check(this.started && !this.isClosed) { "Cannot join a replay session that isn't running" }
        check(this.settings.session.canOthersJoin) { "Cannot join a replay session that doesn't allow others to join" }
        require(player.connection.getReplayViewer() == null) { "Player is already viewing a replay" }

        val viewer = ReplayViewer(this, player.connection)
        this.viewers.add(viewer)
        viewer.setForReplayView()

        this.execute { attach(viewer) }
        GlobalEventHandler.Server.broadcast(ReplayViewerJoinEvent(viewer))
        return viewer
    }

    public fun leave(player: ServerPlayer): Boolean {
        val viewer = this.viewers.find { it.player.uuid == player.uuid } ?: return false
        return this.leave(viewer)
    }

    public fun transferOwnership(player: ServerPlayer): Boolean {
        val viewer = this.viewers.find { it.player.uuid == player.uuid } ?: return false
        if (this.isClosed || viewer.isOwner) {
            return false
        }
        val previous = this.owner
        this.owner = viewer
        this.commands.sendCommands(previous)
        this.commands.sendCommands(viewer)
        return true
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

    internal fun broadcastChatMessage(sender: ReplayViewer, message: String) {
        val component = Component.translatable("chat.type.text", sender.player.displayName, message)
        val packet = ClientboundSystemChatPacket(component, false)
        for (viewer in this.viewers) {
            viewer.send(packet)
        }
    }

    internal fun leave(viewer: ReplayViewer): Boolean {
        if (this.isClosed || !this.viewers.contains(viewer)) {
            return false
        }
        if (viewer.isOwner) {
            val successor = this.getSuccessor(viewer)
            if (successor == null) {
                this.close()
                return true
            }
            this.owner = successor
            this.commands.sendCommands(successor)
        }
        this.viewers.remove(viewer)

        val session = this
        this.scope.launch {
            session.attached.remove(viewer)
            if (!viewer.disconnected) {
                viewer.removeReplayState()
            }
            withContext(session.serverDispatcher) {
                if (!viewer.disconnected) {
                    viewer.restoreToServer()
                }
                GlobalEventHandler.Server.broadcast(ReplayViewerLeaveEvent(viewer, viewer.disconnected))
            }
        }
        return true
    }

    private fun close(message: Component?) {
        if (!this.closed.compareAndSet(expect = false, update = true)) {
            return
        }

        val session = this
        val viewers = ArrayList(this.viewers)
        this.viewers.clear()
        ReplayViewerSessions.remove(this)

        this.stream?.cancel()
        this.scope.launch {
            session.attached.clear()
            if (session.started) {
                for (viewer in viewers) {
                    if (!viewer.disconnected) {
                        viewer.removeReplayState()
                    }
                }
            }
            session.cursor.close()
            session.reader.close()

            withContext(session.serverDispatcher) {
                GlobalPackHost.remove(session.packs)
                if (session.started) {
                    for (viewer in viewers) {
                        if (!viewer.disconnected) {
                            viewer.restoreToServer()
                            if (message != null) {
                                viewer.player.sendSystemMessage(message)
                            }
                        }
                    }
                    for (viewer in viewers) {
                        GlobalEventHandler.Server.broadcast(ReplayViewerLeaveEvent(viewer, viewer.disconnected))
                    }
                    GlobalEventHandler.Server.broadcast(ReplayViewerSessionCloseEvent(session))
                }
            }
        }
        this.job.complete()
    }

    private fun getSuccessor(owner: ReplayViewer): ReplayViewer? {
        return when (this.settings.session.ownerLeaveBehavior) {
            ReplayViewerSettings.Session.OwnerLeaveBehavior.CloseSession -> null
            ReplayViewerSettings.Session.OwnerLeaveBehavior.TransferOwnership -> this.viewers.find { it !== owner }
        }
    }

    private fun execute(block: suspend CoroutineScope.() -> Unit) {
        this.scope.launch {
            if (!isClosed) {
                block()
            }
        }
    }

    private suspend fun attach(viewer: ReplayViewer) {
        if (!this.viewers.contains(viewer)) {
            return
        }
        try {
            viewer.resetReplayState()
            val timestamp = this.lastTimestamp
            if (timestamp != null) {
                this.catchUp(viewer, timestamp)
            }
            if (!this.viewers.contains(viewer)) {
                return
            }

            viewer.send(this.getTickingStatePacket())
            this.attached.add(viewer)
        } catch (e: Exception) {
            ArcadeUtils.logger.error("Exception while joining replay", e)
            withContext(this.serverDispatcher) {
                leave(viewer)
            }
        }
    }

    private fun catchUp(viewer: ReplayViewer, until: Duration) {
        this.reader.createCursor().use { cursor ->
            cursor.jumpTo(until)
            val iterator = cursor.readPackets().iterator()
            while (iterator.hasNext() && viewer in this.viewers) {
                val reached = iterator.next().use { (protocol, packet, timestamp, teleported) ->
                    if (timestamp > until) {
                        return@use true
                    }
                    val modified = this.modifyPacket(protocol, packet)
                    if (modified != null) {
                        viewer.receive(modified, teleported, true)
                    }
                    false
                }
                if (reached) {
                    break
                }
            }
        }
    }

    private fun restart() {
        if (!this.started || this.isClosed) {
            return
        }
        this.stream?.cancel()
        this.target = Duration.ZERO
        this.lastTimestamp = null

        for (viewer in this.attached) {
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
                withContext(serverDispatcher) {
                    close(Component.literal("Exception while viewing replay, see logs for more info").red())
                }
            }
        }
    }

    private suspend fun streamReplay() {
        val context = currentCoroutineContext()
        val iterator = this.cursor.readPackets().iterator()
        while (context.isActive && iterator.hasNext()) {
            iterator.next().use { (protocol, packet, timestamp, teleported) ->
                val previous = this.lastTimestamp
                if (previous != null && timestamp > previous) {
                    this.awaitTimestamp(previous, timestamp)
                }

                this.playbackPacket(protocol, packet, timestamp, teleported)
                this.lastTimestamp = timestamp

                if (protocol == ConnectionProtocol.PLAY) {
                    this.updateProgress(timestamp)
                }
            }
        }
    }

    private suspend fun awaitTimestamp(previous: Duration, next: Duration) {
        if (next <= this.target) {
            yield()
            return
        }

        delay((next - previous) / this.speedMultiplier.toDouble())
        while (next > this.target && this.shouldPauseStreaming()) {
            delay(50.milliseconds)
        }
    }

    private fun playbackPacket(protocol: ConnectionProtocol, packet: Packet<*>, time: Duration, teleported: Boolean) {
        this.recordPacket(packet)
        val modified = this.modifyPacket(protocol, packet) ?: return
        val seeking = time < this.target
        for (viewer in this.attached) {
            viewer.receive(modified, teleported, seeking)
        }
    }

    private fun recordPacket(packet: Packet<*>) {
        when (packet) {
            is ClientboundPlayerPositionPacket -> {
                if (!packet.relatives.containsAll(setOf(Relative.X, Relative.Y, Relative.Z))) {
                    this.position = packet.change.position
                }
            }
            is ClientboundTickingStatePacket -> {
                this.tickSpeed = packet.tickRate
                this.tickFrozen = packet.isFrozen
            }
        }
    }

    private fun modifyPacket(protocol: ConnectionProtocol, packet: Packet<*>): Packet<*>? {
        // We don't reconfigure the client, so we just ignore config packets,
        // this should probably be reworked at some point...
        if (protocol == ConnectionProtocol.CONFIGURATION && packet !is ClientboundResourcePackPushPacket) {
            return null
        }

        when (packet) {
            // We don't want the viewing player to be able to die
            is ClientboundSetHealthPacket -> return null
            is ClientboundGameEventPacket -> {
                if (packet.event == CHANGE_GAME_MODE) {
                    return null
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
            is ClientboundTickingStatePacket -> return this.getTickingStatePacket()
        }
        return packet
    }

    private fun updateProgress(progress: Duration, force: Boolean = false) {
        this.progress = progress
        if (!force && abs((this.lastSentProgress - progress).inWholeMilliseconds) < 500) {
            return
        }
        this.lastSentProgress = progress

        this.bossbar.name = this.settings.progressTitle.get(this)
        this.bossbar.progress = progress.div(this.reader.duration).toFloat()

        val progressPacket = ClientboundBossEventPacket.createUpdateProgressPacket(this.bossbar)
        val namePacket = ClientboundBossEventPacket.createUpdateNamePacket(this.bossbar)
        for (viewer in this.attached) {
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
        for (viewer in this.attached) {
            viewer.send(packet)
        }
    }
}