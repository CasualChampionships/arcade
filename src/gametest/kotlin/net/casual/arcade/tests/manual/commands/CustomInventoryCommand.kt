package net.casual.arcade.tests.manual.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.casual.arcade.commands.CommandTree
import net.casual.arcade.commands.utils.executes
import net.casual.arcade.commands.utils.literal
import net.casual.arcade.guis.utils.SlotInteractAction
import net.casual.arcade.guis.inventory.VirtualInventory
import net.casual.arcade.guis.utils.setCustomInventory
import net.casual.arcade.tests.manual.guis.TestContainerGui
import net.casual.arcade.utils.ItemUtils.named
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

@Suppress("unused")
object CustomInventoryCommand: CommandTree<CommandSourceStack> {
    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return CommandTree.buildLiteral("custom-inventory") {
            literal("hotbar") {
                executes(::setCustomHotbarInventory)
            }
        }
    }

    private fun setCustomHotbarInventory(context: CommandContext<CommandSourceStack>) {
        val player = context.source.playerOrException
        val inventory = VirtualInventory(player)
        inventory.setSlot(2, ItemStack(Items.GOLD_ORE))
        inventory.setSlot(3, ItemStack(Items.DIAMOND_ORE)) { action ->
            if (action == SlotInteractAction.Swing) {
                println("Swung diamond ore")
            }
            true
        }
        inventory.setSlot(4, Items.WOOL.blue.named("Open Gui"), click = { TestContainerGui(player).open() })
        inventory.setSlot(5, Items.WOOL.red.named("Open Inventory Overriding Gui"), click = { TestContainerGui(player, true).open() })
        inventory.setDefaultInteractHandler { _ ->
            false
        }
        player.setCustomInventory(inventory)
    }
}