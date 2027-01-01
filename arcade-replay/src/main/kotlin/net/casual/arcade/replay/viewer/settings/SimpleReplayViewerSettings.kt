/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer.settings

import net.casual.arcade.commands.CommandTree
import net.casual.arcade.replay.viewer.ReplayViewerCommands
import net.casual.arcade.replay.viewer.ReplayViewerSession
import net.casual.arcade.utils.DateTimeUtils.formatHHMMSS
import net.casual.arcade.utils.component.bold
import net.casual.arcade.utils.component.lime
import net.casual.arcade.utils.component.teal
import net.casual.arcade.utils.component.yellow
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component
import kotlin.io.path.nameWithoutExtension

public data class SimpleReplayViewerSettings(
    override val commands: List<CommandTree<CommandSourceStack>> = listOf(ReplayViewerCommands.DEFAULT),
    override val showProgress: Boolean = true,
    override val progressTitle: ReplayViewerSettings.ProgressTitle = SimpleProgressTitle,
    override val session: ReplayViewerSettings.Session = ReplayViewerSettings.Session.DEFAULT,
): ReplayViewerSettings {
    public object SimpleProgressTitle: ReplayViewerSettings.ProgressTitle {
        override fun get(session: ReplayViewerSession): Component {
            val title = Component.empty()
                .append(Component.literal(session.path.nameWithoutExtension).lime())
                .append(" ")
                .append(Component.literal(session.progress.formatHHMMSS()).yellow().bold())
            if (session.paused) {
                title.append(Component.literal(" (PAUSED)").teal())
            }
            return title
        }
    }

    public companion object {
        public val DEFAULT: SimpleReplayViewerSettings = SimpleReplayViewerSettings()
    }
}
