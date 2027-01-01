/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer.settings

import net.casual.arcade.commands.CommandTree
import net.casual.arcade.replay.viewer.ReplayViewerSession
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component

public interface ReplayViewerSettings {
    public val commands: List<CommandTree<CommandSourceStack>>

    public val showProgress: Boolean

    public val progressTitle: ProgressTitle

    public val session: Session

    public fun interface ProgressTitle {
        public fun get(session: ReplayViewerSession): Component
    }

    public data class Session(
        public val canChat: Boolean = true,
        public val canOthersJoin: Boolean = true,
        public val canOthersControl: Boolean = false,
        public val shouldOthersSpectateOwner: Boolean = false,
        public val ownerLeaveBehavior: OwnerLeaveBehavior = OwnerLeaveBehavior.CloseSession
    ) {
        public enum class OwnerLeaveBehavior {
            CloseSession,
            TransferOwnership
        }

        public companion object {
            public val DEFAULT: Session = Session()
        }
    }
}
