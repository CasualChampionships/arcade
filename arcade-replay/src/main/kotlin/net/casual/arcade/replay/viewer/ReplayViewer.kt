/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer

import it.unimi.dsi.fastutil.ints.IntArrayList
import it.unimi.dsi.fastutil.ints.IntOpenHashSet
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet
import kotlinx.atomicfu.atomic
import net.casual.arcade.events.GlobalEventHandler
import net.casual.arcade.events.server.player.PlayerServerboundPacketEvent
import net.casual.arcade.events.utils.register
import net.casual.arcade.pack.PackInfo
import net.casual.arcade.pack.PackState
import net.casual.arcade.pack.utils.ResourcePackUtils
import net.casual.arcade.pack.utils.ResourcePackUtils.toPushPacket
import net.casual.arcade.replay.io.reader.ReplayReader
import net.casual.arcade.replay.mixins.viewer.EntityInvoker
import net.casual.arcade.replay.recorder.rejoin.RejoinedReplayPlayer
import net.casual.arcade.replay.viewer.ReplayViewerUtils.getReplayViewer
import net.casual.arcade.replay.viewer.ReplayViewerUtils.sendReplayPacket
import net.casual.arcade.replay.viewer.ReplayViewerUtils.startViewingReplay
import net.casual.arcade.replay.viewer.ReplayViewerUtils.stopViewingReplay
import net.casual.arcade.utils.ClientboundPlayerInfoUpdatePacket
import net.casual.arcade.utils.copy
import net.casual.arcade.utils.player.server
import net.casual.arcade.utils.scoreboard.DummyScoreboard
import net.minecraft.core.UUIDUtil
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket
import net.minecraft.network.protocol.game.*
import net.minecraft.network.protocol.game.ClientboundGameEventPacket.CHANGE_GAME_MODE
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.util.StringUtil
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import net.minecraft.world.scores.DisplaySlot
import org.jetbrains.annotations.ApiStatus.Internal
import java.util.*

public class ReplayViewer internal constructor(
    public val session: ReplayViewerSession,
    public val connection: ServerGamePacketListenerImpl
) {
    private val chunks = LongOpenHashSet()
    private val entities = IntOpenHashSet()
    private val players = ObjectOpenHashSet<UUID>()
    private val objectives = ObjectOpenHashSet<String>()

    private val previousPacks = ArrayList<PackInfo>()
    private val suggestionRequest = atomic<ServerboundCommandSuggestionPacket?>(null)

    private var forceResetCamera = true
    private var progressVisible = this.session.settings.showProgress

    @Volatile
    internal var disconnected: Boolean = false
        private set

    public val server: MinecraftServer
        get() = this.player.server

    public val player: ServerPlayer
        get() = this.connection.player

    public val isOwner: Boolean
        get() = this.session.owner === this

    public val canControl: Boolean
        get() = this.isOwner || this.session.settings.session.canOthersControl

    @Synchronized
    public fun showProgress(): Boolean {
        if (this.progressVisible) {
            return false
        }
        this.progressVisible = true
        this.send(ClientboundBossEventPacket.createAddPacket(this.session.bossbar))
        return true
    }

    @Synchronized
    public fun hideProgress(): Boolean {
        if (!this.progressVisible) {
            return false
        }
        this.progressVisible = false
        this.send(ClientboundBossEventPacket.createRemovePacket(this.session.bossbar.id))
        return true
    }

    public fun resetCameraToLastPlayerPosition() {
        this.send(ClientboundPlayerPositionPacket(
            0, PositionMoveRotation(this.session.position, Vec3.ZERO, 0.0F, 0.0F), setOf()
        ))
    }

    public fun send(packet: Packet<*>) {
        this.connection.sendReplayPacket(packet)
    }

    @Internal
    public fun onDisconnect() {
        this.disconnected = true
        this.session.leave(this)
    }

    internal fun setForReplayView() {
        this.removeFromServer()
        this.connection.startViewingReplay(this)

        this.removeServerState()
        this.session.commands.sendCommands(this)
    }

    internal fun restoreToServer() {
        this.connection.stopViewingReplay()
        this.addBackToServer()
    }

    internal fun resetReplayState() {
        this.removeReplayState()
        this.forceResetCamera = true
        this.sendViewerPlayerInfo()
        synchronized(this) {
            if (this.progressVisible) {
                this.send(ClientboundBossEventPacket.createAddPacket(this.session.bossbar))
            }
        }
    }

    internal fun removeReplayState() {
        this.send(ClientboundPlayerInfoRemovePacket(ArrayList(this.players)))
        this.send(ClientboundRemoveEntitiesPacket(IntArrayList(this.entities)))
        for (chunk in this.chunks.iterator()) {
            this.send(ClientboundForgetLevelChunkPacket(ChunkPos.unpack(chunk)))
        }
        for (objective in this.objectives) {
            val dummy = DummyScoreboard.objective(objective)
            this.send(ClientboundSetObjectivePacket(dummy, ClientboundSetObjectivePacket.METHOD_REMOVE))
        }
        this.players.clear()
        this.entities.clear()
        this.chunks.clear()
        this.objectives.clear()

        this.send(ClientboundResourcePackPopPacket(Optional.empty()))

        synchronized(this) {
            if (this.progressVisible) {
                this.send(ClientboundBossEventPacket.createRemovePacket(this.session.bossbar.id))
            }
        }
    }

    internal fun receive(packet: Packet<*>, teleported: Boolean, seeking: Boolean) {
        if (this.shouldReceive(packet, teleported, seeking)) {
            val modified = this.modifyPacket(packet)
            this.trackPacket(modified)
            this.send(modified)
            this.afterReceive(modified)
        }
    }

    @Synchronized
    internal fun sendProgress(vararg packets: Packet<*>) {
        if (this.progressVisible) {
            for (packet in packets) {
                this.send(packet)
            }
        }
    }

    private fun handleServerboundPacket(packet: Packet<*>): Boolean {
        when (packet) {
            is ServerboundChatCommandPacket -> this.handleCommand(packet.command)
            is ServerboundChatCommandSignedPacket -> this.handleCommand(packet.command)
            is ServerboundChatPacket -> this.handleChat(packet.message)
            is ServerboundCommandSuggestionPacket -> this.handleSuggestions(packet)
            else -> return false
        }
        return true
    }

    private fun handleCommand(command: String) {
        this.server.execute {
            if (this.session.viewers().contains(this)) {
                this.session.commands.performCommand(this, command)
            }
        }
    }

    private fun handleSuggestions(packet: ServerboundCommandSuggestionPacket) {
        if (this.suggestionRequest.getAndSet(packet) == null) {
            this.server.execute {
                val request = this.suggestionRequest.getAndSet(null)
                if (request != null && this.session.viewers().contains(this)) {
                    this.session.commands.suggest(this, request.command).thenAccept { suggestions ->
                        this.send(ClientboundCommandSuggestionsPacket(request.id, suggestions))
                    }
                }
            }
        }
    }

    private fun handleChat(message: String) {
        if (!this.session.settings.session.canChat || !message.all { StringUtil.isAllowedChatCharacter(it.code) }) {
            return
        }
        this.server.execute {
            if (this.session.viewers().contains(this)) {
                this.session.broadcastChatMessage(this, message)
            }
        }
    }

    private fun shouldReceive(packet: Packet<*>, teleported: Boolean, seeking: Boolean): Boolean {
        if (packet is ClientboundPlayerPositionPacket) {
            // We want the client to teleport to the first initial position
            // later positions will teleport the viewer which we don't want
            val reset = this.forceResetCamera
            this.forceResetCamera = false
            return reset || teleported || seeking
        }
        return true
    }

    private fun modifyPacket(packet: Packet<*>): Packet<*> {
        if (packet is ClientboundPlayerInfoUpdatePacket) {
            val index = packet.entries().indexOfFirst { it.profileId == this.player.uuid }
            if (index < 0) {
                return packet
            }
            val entries = ArrayList(packet.entries())
            val previous = entries[index]
            entries[index] = previous.copy(profileId = VIEWER_UUID, chatSession = null)
            return ClientboundPlayerInfoUpdatePacket(packet.actions(), entries)
        }
        if (packet is ClientboundAddEntityPacket && packet.uuid == this.player.uuid) {
            return packet.copy(uuid = VIEWER_UUID)
        }
        if (packet is ClientboundResourcePackPushPacket && packet.url == ReplayReader.EMBEDDED_RESOURCE_PACK_URL) {
            val url = this.session.packs.url(packet.hash, this.connection)
            return ClientboundResourcePackPushPacket(packet.id, url, packet.hash, packet.required, packet.prompt)
        }
        return packet
    }

    private fun trackPacket(packet: Packet<*>) {
        // We keep track of some state to revert later
        when (packet) {
            is ClientboundLevelChunkWithLightPacket -> this.chunks.add(ChunkPos.pack(packet.x, packet.z))
            is ClientboundForgetLevelChunkPacket -> this.chunks.remove(packet.pos.pack())
            is ClientboundAddEntityPacket -> this.entities.add(packet.id)
            is ClientboundRemoveEntitiesPacket -> this.entities.removeAll(packet.entityIds)
            is ClientboundSetObjectivePacket -> {
                if (packet.method == ClientboundSetObjectivePacket.METHOD_REMOVE) {
                    this.objectives.remove(packet.objectiveName)
                } else {
                    this.objectives.add(packet.objectiveName)
                }
            }
            is ClientboundPlayerInfoUpdatePacket -> {
                for (entry in packet.newEntries()) {
                    this.players.add(entry.profileId)
                }
            }
            is ClientboundPlayerInfoRemovePacket -> this.players.removeAll(packet.profileIds.toSet())
            is ClientboundLoginPacket, is ClientboundRespawnPacket -> this.forceResetCamera = true
        }
    }

    private fun afterReceive(packet: Packet<*>) {
        when (packet) {
            is ClientboundLoginPacket -> {
                this.synchronizeClientLevel()
                this.send(ClientboundGameEventPacket(CHANGE_GAME_MODE, GameType.SPECTATOR.id.toFloat()))
            }
            is ClientboundRespawnPacket -> {
                this.send(ClientboundGameEventPacket(CHANGE_GAME_MODE, GameType.SPECTATOR.id.toFloat()))
            }
        }
    }

    private fun addBackToServer() {
        val player = this.player
        val server = player.server
        val playerList = server.playerList
        val level = player.level()

        playerList.broadcastAll(
            ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(listOf(player))
        )
        playerList.players.add(player)

        RejoinedReplayPlayer.place(player, this.connection, afterLogin = {
            this.synchronizeClientLevel()
        })
        playerList.sendPlayerPermissionLevel(player)

        (player as EntityInvoker).arcade_removeRemovalReason()
        level.addNewPlayer(player)

        for (pack in this.previousPacks) {
            this.connection.send(pack.toPushPacket(this.connection))
        }

        player.inventoryMenu.sendAllDataToRemote()
        this.connection.send(ClientboundSetHealthPacket(
            player.health,
            player.foodData.foodLevel,
            player.foodData.saturationLevel
        ))
        this.connection.send(ClientboundSetExperiencePacket(
            player.experienceProgress,
            player.totalExperience,
            player.experienceLevel
        ))
    }

    private fun removeFromServer() {
        val player = this.player
        val playerList = player.server.playerList
        playerList.broadcastAll(ClientboundPlayerInfoRemovePacket(listOf(player.uuid)))
        player.level().removePlayerImmediately(player, Entity.RemovalReason.CHANGED_DIMENSION)
        playerList.players.remove(player)
    }

    private fun removeServerState() {
        val player = this.player
        val server = player.server
        this.send(ClientboundPlayerInfoRemovePacket(server.playerList.players.map { it.uuid }))
        player.chunkTrackingView.forEach {
            this.send(ClientboundForgetLevelChunkPacket(it))
        }
        for (slot in DisplaySlot.entries) {
            this.send(ClientboundSetDisplayObjectivePacket(slot, null))
        }
        for (objective in server.scoreboard.objectives) {
            this.send(ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_REMOVE))
        }
        for (bossbar in server.customBossEvents.events) {
            if (bossbar.players.contains(player)) {
                this.send(ClientboundBossEventPacket.createRemovePacket(bossbar.id))
            }
        }

        this.previousPacks.addAll(ResourcePackUtils.getPlayerAllPackStates(this.player.uuid).map(PackState::info))
        this.send(ClientboundResourcePackPopPacket(Optional.empty()))
    }

    private fun sendViewerPlayerInfo() {
        this.players.add(this.player.uuid)

        val entry = ClientboundPlayerInfoUpdatePacket.Entry(
            this.player.uuid, this.player.gameProfile, false,
            0, GameType.SPECTATOR, null, true, 0, null
        )
        this.send(ClientboundPlayerInfoUpdatePacket(
            EnumSet.of(Action.ADD_PLAYER, Action.UPDATE_GAME_MODE),
            listOf(entry)
        ))
    }

    private fun synchronizeClientLevel() {
        this.send(ClientboundRespawnPacket(
            this.player.createCommonSpawnInfo(this.player.level()),
            ClientboundRespawnPacket.KEEP_ALL_DATA
        ))
    }

    internal companion object {
        const val VIEWER_ID = Int.MAX_VALUE - 10
        private val VIEWER_UUID: UUID = UUIDUtil.createOfflinePlayerUUID("-ViewingProfile-")

        fun registerEvents() {
            GlobalEventHandler.Server.register<PlayerServerboundPacketEvent>(::onPlayerServerboundPacket)
        }

        private fun onPlayerServerboundPacket(event: PlayerServerboundPacketEvent) {
            val (player, packet) = event
            val viewer = player.connection.getReplayViewer() ?: return
            if (viewer.handleServerboundPacket(packet) || !ReplayViewerPackets.serverboundBypass(packet)) {
                event.cancel()
            }
        }
    }
}