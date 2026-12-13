/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.events.utils

import net.casual.arcade.events.EventListener
import net.casual.arcade.events.InjectedListenerProvider
import net.casual.arcade.events.ListenerProvider
import net.casual.arcade.events.common.Event
import net.casual.arcade.events.phase.EventPhases
import java.util.function.Consumer

internal object ListenerUtils {
    fun <E: Event> collect(
        event: E,
        type: Class<E>,
        base: List<EventListener<E>>,
        providers: Collection<ListenerProvider>,
        injected: Collection<InjectedListenerProvider<E>>,
        phases: EventPhases
    ): List<EventListener<E>>? {
        if (providers.isEmpty() && injected.isEmpty()) {
            return this.filterPhases(base, phases)
        }

        val collector = ListenerCollector(type)
        collector.add(base)
        for (provider in providers) {
            collector.accept(provider)
        }
        for (provider in injected) {
            provider.injectListenerProviders(event, collector)
        }
        return collector.collect(phases)
    }

    private fun <E: Event> filterPhases(
        listeners: List<EventListener<E>>,
        phases: EventPhases
    ): List<EventListener<E>>? {
        var result: ArrayList<EventListener<E>>? = null
        for (i in listeners.indices) {
            val listener = listeners[i]
            if (listener.phase in phases) {
                if (result == null) {
                    result = ArrayList(listeners.size - i)
                }
                result.add(listener)
            }
        }
        return result
    }

    private class ListenerCollector<E: Event>(private val type: Class<E>): Consumer<ListenerProvider> {
        private var first: List<EventListener<E>>? = null
        private var rest: ArrayList<List<EventListener<E>>>? = null

        override fun accept(provider: ListenerProvider) {
            this.add(provider.getListenersFor(this.type))
        }

        fun add(found: List<EventListener<*>>) {
            if (found.isEmpty()) {
                return
            }

            @Suppress("UNCHECKED_CAST")
            found as List<EventListener<E>>
            if (this.first == null) {
                this.first = found
                return
            }
            var rest = this.rest
            if (rest == null) {
                rest = ArrayList(2)
                this.rest = rest
            }
            rest.add(found)
        }

        fun collect(phases: EventPhases): List<EventListener<E>>? {
            val first = this.first ?: return null
            val rest = this.rest ?: return filterPhases(first, phases)
            rest.add(0, first)
            return this.mergePhases(rest, phases)
        }

        private fun <E: Event> mergePhases(
            sources: List<List<EventListener<E>>>,
            phases: EventPhases
        ): List<EventListener<E>>? {
            val indices = IntArray(sources.size)
            var result: ArrayList<EventListener<E>>? = null
            while (true) {
                var next = -1
                var listener: EventListener<E>? = null
                for (i in sources.indices) {
                    val source = sources[i]
                    val index = indices[i]
                    if (index < source.size) {
                        val candidate = source[index]
                        if (listener == null || candidate < listener) {
                            next = i
                            listener = candidate
                        }
                    }
                }
                if (listener == null) {
                    return result
                }
                indices[next]++
                if (listener.phase in phases) {
                    if (result == null) {
                        result = ArrayList()
                    }
                    result.add(listener)
                }
            }
        }
    }
}
