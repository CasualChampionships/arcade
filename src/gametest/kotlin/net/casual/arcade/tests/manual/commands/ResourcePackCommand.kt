package net.casual.arcade.tests.manual.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.casual.arcade.commands.*
import net.casual.arcade.commands.utils.argument
import net.casual.arcade.commands.utils.fail
import net.casual.arcade.commands.utils.literal
import net.casual.arcade.commands.utils.success
import net.casual.arcade.commands.utils.suggests
import net.casual.arcade.events.GlobalEventHandler
import net.casual.arcade.events.server.player.PlayerJoinEvent
import net.casual.arcade.events.utils.register
import net.casual.arcade.pack.generation.PackDefinition
import net.casual.arcade.pack.generation.utils.add
import net.casual.arcade.pack.host.GlobalPackHost
import net.casual.arcade.pack.host.HostedPackRef
import net.casual.arcade.pack.utils.ResourcePackUtils.sendResourcePack
import net.casual.arcade.pack.utils.ResourcePackUtils.toPackInfo
import net.casual.arcade.tests.manual.resource_pack.TestResourcePacks
import net.casual.arcade.utils.coroutine.launch
import net.casual.arcade.utils.server.players
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.arguments.StringArgument

@Suppress("Unused")
object ResourcePackCommand: CommandTree<CommandSourceStack> {
    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return CommandTree.buildLiteral("resource-pack") {
            literal("host") {
                argument("name", StringArgument.greedyString()) {
                    suggests { TestResourcePacks.names() }
                    executes(::hostPack)
                }
            }
        }
    }

    private fun hostPack(context: CommandContext<CommandSourceStack>): Int {
        val name = StringArgument.getString(context, "name")
        val hosted = TestResourcePacks.pop(name).map(this::host)
        if (hosted.isEmpty()) {
            return context.source.fail("Failed to host pack $name, there were no resource packs under that name")
        }
        val server = context.source.server
        GlobalEventHandler.Server.register<PlayerJoinEvent> { (player) ->
            for (pack in hosted) {
                server.launch {
                    player.sendResourcePack(pack.await().toPackInfo(), buffer = true)
                }
            }
        }

        server.launch {
            val packs = hosted.map { pack -> pack.await().toPackInfo() }
            for (player in server.players) {
                for (pack in packs) {
                    player.sendResourcePack(pack, buffer = true)
                }
            }
        }
        return context.source.success("Successfully hosting pack $name")
    }

    private fun host(pack: PackDefinition): HostedPackRef {
        return GlobalPackHost.add(pack)
    }
}