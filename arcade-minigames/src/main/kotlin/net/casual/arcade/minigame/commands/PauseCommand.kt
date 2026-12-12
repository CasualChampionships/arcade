/*
 * Copyright (c) 2024 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.minigame.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.casual.arcade.commands.CommandTree
import net.casual.arcade.commands.utils.fail
import net.casual.arcade.commands.utils.requiresPermission
import net.casual.arcade.commands.utils.success
import net.casual.arcade.minigame.utils.MinigameUtils.getMinigame
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component
import net.minecraft.server.permissions.PermissionLevel

internal object PauseCommand: CommandTree<CommandSourceStack> {
    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return CommandTree.buildLiteral("pause") {
            requiresPermission(PermissionLevel.ADMINS)
            executes(::pauseSourceMinigame)
        }
    }

    private fun pauseSourceMinigame(context: CommandContext<CommandSourceStack>): Int {
        val minigame = context.source.player?.getMinigame()
            ?: return context.source.fail(Component.translatable("minigame.command.pause.noMinigame"))
        minigame.pause()
        return context.source.success(
            Component.translatable("minigame.command.pause.success", minigame.uuid.toString())
        )
    }
}