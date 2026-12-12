/*
 * Copyright (c) 2024 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.minigame.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.casual.arcade.commands.CommandTree
import net.casual.arcade.commands.utils.argument
import net.casual.arcade.commands.arguments.EnumArgument
import net.casual.arcade.commands.utils.requiresPermission
import net.casual.arcade.commands.utils.success
import net.casual.arcade.minigame.gamemode.ExtendedGameMode
import net.casual.arcade.minigame.gamemode.ExtendedGameMode.Companion.extendedGameMode
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.permissions.PermissionLevel

internal object ExtendedGameModeCommand: CommandTree<CommandSourceStack> {
    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return CommandTree.buildLiteral("extended-gamemode") {
            requiresPermission(PermissionLevel.GAMEMASTERS)
            argument("gamemode", EnumArgument.enumeration<ExtendedGameMode>()) {
                executes { setGameMode(it, listOf(it.source.playerOrException)) }
                argument("targets", EntityArgument.players()) {
                    executes(::setGameMode)
                }
            }
        }
    }

    private fun setGameMode(
        context: CommandContext<CommandSourceStack>,
        targets: Collection<ServerPlayer> = EntityArgument.getPlayers(context, "targets")
    ): Int {
        val mode = EnumArgument.getEnumeration<ExtendedGameMode>(context, "gamemode")
        for (target in targets) {
            target.extendedGameMode = mode
        }
        return context.source.success(
            Component.translatable("minigame.command.gamemode.success", mode.name)
        )
    }
}