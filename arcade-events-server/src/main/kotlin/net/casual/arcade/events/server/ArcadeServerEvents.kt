/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.events.server

import net.casual.arcade.events.GlobalEventHandler
import net.casual.arcade.events.server.level.LevelLoadEvent
import net.casual.arcade.events.server.level.LevelUnloadEvent
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents

internal object ArcadeServerEvents: ModInitializer {
    override fun onInitialize() {
        ServerLevelEvents.LOAD.register { _, level ->
            GlobalEventHandler.Server.broadcast(LevelLoadEvent(level))
        }
        ServerLevelEvents.UNLOAD.register { _, level ->
            GlobalEventHandler.Server.broadcast(LevelUnloadEvent(level))
        }
    }
}
