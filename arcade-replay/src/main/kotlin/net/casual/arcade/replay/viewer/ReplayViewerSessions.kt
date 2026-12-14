/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer

import net.casual.arcade.replay.io.ReplayFormat
import net.casual.arcade.replay.viewer.ReplayViewerUtils.getViewingReplay
import net.casual.arcade.utils.player.server
import net.minecraft.server.level.ServerPlayer
import java.nio.file.Path
import java.util.*
import kotlin.io.path.extension

public object ReplayViewerSessions {
    private val sessions = LinkedHashSet<ReplayViewerSession>()

    @JvmStatic
    public fun create(path: Path, owner: ServerPlayer): ReplayViewerSession {
        if (this.get(owner.uuid) != null || owner.connection.getViewingReplay() != null) {
            throw IllegalArgumentException("Player is already viewing a replay")
        }

        val format = ReplayFormat.formatOf(path)
            ?: throw IllegalStateException("Tried to read unknown replay file type: ${path.extension}")

        val session = ReplayViewerSession(format.reader(path, owner.server.registryAccess()), owner)
        this.sessions.add(session)
        return session
    }

    @JvmStatic
    public fun get(uuid: UUID): ReplayViewer? {
        for (session in this.sessions) {
            return session.viewers().find { it.player.uuid == uuid } ?: continue
        }
        return null
    }

    @JvmStatic
    public fun sessions(): Collection<ReplayViewerSession> {
        return Collections.unmodifiableCollection(this.sessions)
    }

    internal fun remove(session: ReplayViewerSession) {
        this.sessions.remove(session)
    }
}