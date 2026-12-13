/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.events.server.level

import net.minecraft.server.level.ServerLevel

public data class LevelUnloadEvent(
    override val level: ServerLevel
): LevelEvent
