/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.io.reader

import kotlin.time.Duration

public interface ReplayCursor: AutoCloseable {
    public fun jumpTo(timestamp: Duration): Boolean

    public fun readPackets(): Sequence<ReplayPacketData>
}
