/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.observer.tracker

import net.casual.arcade.observer.Observer
import net.minecraft.network.protocol.Packet

public class SimpleObserverTracker: ObserverTracker {
    private val tracking = LinkedHashSet<Observer>()
    private var cached: Array<Observer>? = null

    override fun startObserving(observer: Observer): Boolean {
        if (this.tracking.add(observer)) {
            this.cached = null
            return true
        }
        return false
    }

    override fun stopObserving(observer: Observer) {
        if (this.tracking.remove(observer)) {
            this.cached = null
        }
    }

    override fun isObserving(observer: Observer): Boolean {
        return this.tracking.contains(observer)
    }

    override fun observers(): Collection<Observer> {
        return this.tracking
    }

    override fun broadcast(packet: Packet<*>) {
        for (observer in this.cached()) {
            observer.send(packet)
        }
    }

    override fun broadcast(sender: (Observer) -> Unit) {
        for (observer in this.cached()) {
            sender.invoke(observer)
        }
    }

    private fun cached(): Array<Observer> {
        var cached = this.cached
        if (cached == null) {
            cached = this.tracking.toTypedArray()
            this.cached = cached
        }
        return cached
    }
}