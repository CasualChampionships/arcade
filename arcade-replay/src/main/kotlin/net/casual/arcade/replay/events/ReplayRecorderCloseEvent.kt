/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.events

import net.casual.arcade.events.common.MissingExecutorEvent
import net.casual.arcade.events.common.ServerSideEvent
import net.casual.arcade.replay.recorder.ReplayRecorder

public data class ReplayRecorderCloseEvent(
    public val recorder: ReplayRecorder
): ServerSideEvent, MissingExecutorEvent