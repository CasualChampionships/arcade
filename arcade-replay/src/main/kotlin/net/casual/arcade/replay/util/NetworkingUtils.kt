/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.util

import net.fabricmc.fabric.impl.networking.PacketListenerExtensions
import net.minecraft.network.PacketListener

// Fabric trying to leak our memory :<
@Suppress("UnstableApiUsage")
internal fun PacketListener.endNetworkingSession() {
    if (this is PacketListenerExtensions) {
        this.addon.endSession()
    }
}
