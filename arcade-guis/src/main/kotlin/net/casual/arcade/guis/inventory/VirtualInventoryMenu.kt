/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.guis.inventory

import net.casual.arcade.guis.utils.SlotClickAction
import net.casual.arcade.guis.utils.invalidateRemoteCarried
import net.casual.arcade.guis.utils.invalidateRemoteSlots
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack

public open class VirtualInventoryMenu(
    private val inventory: VirtualInventory,
    owner: ServerPlayer
): CustomInventoryMenu(inventory, false, owner) {
    public open fun inventory(): VirtualInventory {
        return this.inventory
    }

    override fun click(slot: Int, action: SlotClickAction): Boolean {
        val target = this.slots.getOrNull(slot)
        if (target != null && target.container === this.inventory()) {
            this.inventory().click(target.containerSlot, action)
        }
        if (this.owner().containerMenu !== this) {
            this.resumeRemoteUpdates()
            this.invalidateRemoteSlots()
            this.invalidateRemoteCarried()
        }
        return true
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        return ItemStack.EMPTY
    }
}