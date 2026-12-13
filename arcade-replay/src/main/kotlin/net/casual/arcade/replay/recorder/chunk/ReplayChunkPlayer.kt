/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.recorder.chunk

import com.mojang.authlib.GameProfile
import net.minecraft.server.level.ClientInformation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer

internal class ReplayChunkPlayer(
    level: ServerLevel,
    profile: GameProfile
): ServerPlayer(level.server, level, profile, ClientInformation.createDefault())
