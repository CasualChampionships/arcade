package net.casual.arcade.tests.manual.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.casual.arcade.commands.CommandTree
import net.casual.arcade.commands.utils.executes
import net.casual.arcade.commands.utils.literal
import net.casual.arcade.minigame.extensions.PlayerMovementRestrictionExtension.Companion.restrictMovement
import net.casual.arcade.minigame.extensions.PlayerMovementRestrictionExtension.Companion.unrestrictMovement
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack

@Suppress("unused")
object RestrictMovementCommand: CommandTree<CommandSourceStack> {
    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return CommandTree.buildLiteral("restrict-movement") {
            literal("restrict") {
                executes(::restrictMovement)
            }
            literal("unrestrict") {
                executes(::unrestrictMovement)
            }
        }
    }

    private fun restrictMovement(context: CommandContext<CommandSourceStack>) {
        val player = context.source.playerOrException
        player.restrictMovement()
    }

    private fun unrestrictMovement(context: CommandContext<CommandSourceStack>) {
        val player = context.source.playerOrException
        player.unrestrictMovement()
    }
}