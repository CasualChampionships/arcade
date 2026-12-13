/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.nametags.extensions

import net.casual.arcade.events.GlobalEventHandler
import net.casual.arcade.events.server.player.PlayerPoseEvent
import net.casual.arcade.events.utils.register
import net.casual.arcade.extensions.EntityExtension
import net.casual.arcade.extensions.Extension
import net.casual.arcade.extensions.event.EntityExtensionEvent
import net.casual.arcade.extensions.utils.getExtension
import net.casual.arcade.nametags.Nametag
import net.casual.arcade.nametags.virtual.NametagVirtualEntity
import net.casual.arcade.nametags.virtual.NametagVirtualEntityAttachment
import net.casual.arcade.observer.events.ObserverClientboundPacketEvent
import net.casual.arcade.observer.events.ObserverClientboundPacketEvent.Companion.replacePacketRecursively
import net.casual.arcade.observer.Observer
import net.casual.arcade.utils.compat.PolymerCompatLayer
import net.casual.arcade.utils.entity.EntityTransferReason
import net.casual.arcade.utils.impl.DelayedActions
import net.casual.arcade.virtual.entity.VirtualEntity
import net.casual.arcade.virtual.entity.utils.createVirtualEntityAttachment
import net.casual.arcade.virtual.entity.utils.removeVirtualEntityAttachment
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Pose
import org.jetbrains.annotations.ApiStatus.Experimental
import org.jetbrains.annotations.ApiStatus.Internal
import net.casual.arcade.utils.ClientboundSetPassengersPacket as createSetPassengersPacket

public class EntityNametagExtension(entity: Entity): EntityExtension(entity) {
    private var attachment: NametagVirtualEntityAttachment? = null

    private var mount: VirtualEntity? = null

    public fun add(nametag: Nametag) {
        this.getAttachment().attach(nametag)
    }

    public fun remove(nametag: Nametag) {
        this.attachment?.detach(nametag)
    }

    public fun removeAll() {
        this.attachment?.detachAll()
    }

    public fun all(): Collection<Nametag> {
        return this.attachment?.getNametags() ?: listOf()
    }

    @Experimental
    public fun setMount(mount: VirtualEntity) {
        this.mount = mount
        this.broadcastUpdatedMount()
    }

    @Experimental
    public fun removeMount() {
        this.mount = null
        this.broadcastUpdatedMount()
    }

    override fun transfer(
        entity: Entity,
        reason: EntityTransferReason,
        delayed: DelayedActions
    ): Extension {
        val old = this.attachment ?: return EntityNametagExtension(entity)
        val entities = old.getNametagEntities()
        val extension = EntityNametagExtension(entity)
        val attachment = extension.getAttachment()
        for (element in entities) {
            attachment.attach(element.nametag)
        }
        this.entity.removeVirtualEntityAttachment(old)
        return extension
    }

    @Internal
    public fun getAttachment(): NametagVirtualEntityAttachment {
        var attachment = this.attachment
        if (attachment == null) {
            attachment =  this.entity.createVirtualEntityAttachment(::NametagVirtualEntityAttachment)
            this.attachment = attachment
        }
        return attachment
    }

    internal fun sneak() {
        this.attachment?.sneak()
    }

    internal fun unsneak() {
        this.attachment?.unsneak()
    }

    internal fun createUpdatePassengersPacket(observer: Observer): ClientboundSetPassengersPacket {
        val mount = this.mount
        return when {
            mount == null || !mount.observers.isObserving(observer) -> ClientboundSetPassengersPacket(this.entity)
            else -> createSetPassengersPacket(mount.id, this.getRootPassengers(observer))
        }
    }

    internal fun updatePassengersPacket(
        observer: Observer,
        packet: ClientboundSetPassengersPacket
    ): ClientboundSetPassengersPacket {
        if (this.attachment == null || this.mount != null) {
            return packet
        }

        val updated = createSetPassengersPacket(packet.vehicle, packet.passengers + this.getRootPassengers(observer))
        return PolymerCompatLayer.updatePacket(packet, updated)
    }

    private fun getRootPassengers(observer: Observer): IntArray {
        val empty = this.getAttachment().isObservingEmpty(observer)
        return if (empty) intArrayOf() else intArrayOf(this.getAttachment().getRootId())
    }

    private fun broadcastUpdatedMount() {
        this.attachment?.observers?.broadcast { observer ->
            observer.send(this.createUpdatePassengersPacket(observer))
        }
    }

    public companion object {
        @JvmStatic
        public val Entity.nametagExtension: EntityNametagExtension
            get() = this.getExtension()

        internal fun registerEvents() {
            GlobalEventHandler.Server.register<EntityExtensionEvent> { event ->
                event.addExtension(::EntityNametagExtension)
            }
            GlobalEventHandler.Server.register<ObserverClientboundPacketEvent> { event ->
                event.replacePacketRecursively { observer, packet -> this.updatePacket(observer, packet) }
            }
            GlobalEventHandler.Server.register<PlayerPoseEvent> { (player, previous, updated) ->
                if (previous != updated) {
                    if (previous == Pose.CROUCHING) {
                        player.nametagExtension.unsneak()
                    } else if (updated == Pose.CROUCHING) {
                        player.nametagExtension.sneak()
                    }
                }
            }
        }

        private fun updatePacket(observer: Observer, packet: Packet<*>): Packet<*> {
            if (packet is ClientboundSetPassengersPacket) {
                val vehicle = observer.location.level.getEntity(packet.vehicle) ?: return packet
                return vehicle.nametagExtension.updatePassengersPacket(observer, packet)
            }
            return packet
        }
    }
}