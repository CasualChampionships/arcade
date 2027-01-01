/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.events.viewer

import net.casual.arcade.events.common.ServerSideEvent
import net.casual.arcade.replay.viewer.ReplayViewerSession

public data class ReplayViewerSessionStartEvent(
    val session: ReplayViewerSession
): ServerSideEvent
