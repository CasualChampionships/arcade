/*
 * Copyright (c) 2024 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.minigame.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.casual.arcade.commands.*
import net.casual.arcade.commands.utils.argument
import net.casual.arcade.commands.utils.fail
import net.casual.arcade.commands.utils.literal
import net.casual.arcade.commands.utils.success
import net.casual.arcade.utils.component.joinToComponent
import net.casual.arcade.utils.scoreboard.RandomizedTeams
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.arguments.BooleanArgument
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.commands.arguments.IntegerArgument
import net.minecraft.network.chat.Component
import net.minecraft.world.scores.Team.CollisionRule.ALWAYS

internal object TeamCommandModifier: CommandTree<CommandSourceStack> {
    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return CommandTree.buildLiteral("team"){
            literal("randomize") {
                literal("with") {
                    argument("players", EntityArgument.entities()) {
                        argument("size", IntegerArgument.integer(1)) {
                            argument("friendly-fire", BooleanArgument.bool()) {
                                executes(::createRandomTeams)
                            }
                            executes { createRandomTeams(it, false) }
                        }
                    }
                }
                literal("delete") {
                    executes(::deleteRandomTeams)
                }
            }
        }
    }

    private fun createRandomTeams(
        context: CommandContext<CommandSourceStack>,
        friendlyFire: Boolean = BooleanArgument.getBool(context, "friendly-fire"),
    ): Int {
        val players = EntityArgument.getPlayers(context, "players")
        val size = IntegerArgument.getInteger(context, "size")
        val teams = RandomizedTeams.createRandomTeams(context.source.server.scoreboard, players, size, friendlyFire, ALWAYS)
            ?: return context.source.fail(Component.translatable("minigame.command.team.randomizer.fail"))

        val generated = teams.joinToComponent { it.formattedDisplayName }
        return context.source.success(
            Component.translatable("minigame.command.team.randomizer.success", generated), true
        )
    }

    private fun deleteRandomTeams(context: CommandContext<CommandSourceStack>): Int {
        RandomizedTeams.deleteAllRandomTeams(context.source.server.scoreboard)
        return context.source.success(Component.translatable("minigame.command.team.randomizer.deleted"))
    }
}