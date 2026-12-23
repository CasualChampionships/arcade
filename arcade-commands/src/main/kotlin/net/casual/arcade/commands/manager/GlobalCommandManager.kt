/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.commands.manager

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.casual.arcade.commands.CommandTree
import net.casual.arcade.events.GlobalEventHandler
import net.casual.arcade.events.ListenerRegistry
import net.casual.arcade.events.SimpleListenerRegistry
import net.casual.arcade.events.common.ServerSideEvent
import net.casual.arcade.events.server.ServerStartEvent
import net.casual.arcade.events.server.ServerStopEvent
import net.casual.arcade.events.utils.register
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack

public object GlobalCommandManager: CommandRegistry<CommandSourceStack> {
    private val delayed = ArrayList<CommandTree<CommandSourceStack>>()
    private val managers = HashMap<ServerCommandManager, ListenerRegistry<ServerSideEvent>>()

    private var global: ServerCommandManager? = null

    override fun register(literal: LiteralArgumentBuilder<CommandSourceStack>) {
        this.register(object: CommandTree<CommandSourceStack> {
            override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
                return literal
            }
        })
    }

    override fun register(tree: CommandTree<CommandSourceStack>) {
        val global = this.global
        if (global != null) {
            global.register(tree)
        } else {
            this.delayed.add(tree)
        }
    }

    public fun addManager(manager: ServerCommandManager) {
        if (!this.managers.containsKey(manager)) {
            val registry = SimpleListenerRegistry<ServerSideEvent>()
            GlobalEventHandler.Server.addProvider(registry)
            this.managers[manager] = registry
            manager.initialize(registry)
        }
    }

    public fun removeManager(manager: ServerCommandManager) {
        val registry = this.managers.remove(manager)
        if (registry != null) {
            GlobalEventHandler.Server.removeProvider(registry)
            manager.close()
        }
    }

    internal fun registerEvents() {
        GlobalEventHandler.Server.register<ServerStartEvent> {
            val manager = ServerCommandManager(it.server)
            this.global = manager
            this.addManager(manager)
            for (tree in this.delayed) {
                manager.register(tree)
            }
            this.delayed.clear()
        }
        GlobalEventHandler.Server.register<ServerStopEvent> {
            val manager = this.global
            if (manager != null) {
                this.global = null
                this.removeManager(manager)
            }
        }
    }
}