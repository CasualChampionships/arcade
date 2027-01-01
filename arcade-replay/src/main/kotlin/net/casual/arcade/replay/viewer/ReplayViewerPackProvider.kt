/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer

import net.casual.arcade.pack.host.GlobalPackHost
import net.casual.arcade.pack.host.ReadablePack
import net.casual.arcade.pack.host.provider.PackProvider
import net.minecraft.server.network.ServerGamePacketListenerImpl

internal class ReplayViewerPackProvider(
    private val session: ReplayViewerSession
): PackProvider {
    private val prefix = "replay/${this.session.id}/"

    override fun get(name: String): ReadablePack? {
        if (!name.startsWith(this.prefix)) {
            return null
        }
        val hash = name.substring(this.prefix.length)
        if (!HASH.matches(hash)) {
            return null
        }
        val stream = this.session.readResourcePack(hash) ?: return null
        return ReadablePack.of(hash, stream)
    }

    fun url(hash: String, connection: ServerGamePacketListenerImpl): String {
        return GlobalPackHost.createUrl("${this.prefix}$hash").resolve(connection)
    }

    private companion object {
        val HASH = Regex("^[0-9a-f]{5,40}$")
    }
}