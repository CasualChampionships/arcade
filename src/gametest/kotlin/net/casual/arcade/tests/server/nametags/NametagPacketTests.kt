/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.tests.server.nametags

import net.casual.arcade.gametest.TestContext
import net.casual.arcade.gametest.utils.TestFakePlayer
import net.casual.arcade.nametags.ArcadeNametags
import net.casual.arcade.nametags.Nametag
import net.casual.arcade.nametags.extensions.EntityNametagExtension.Companion.nametagExtension
import net.casual.arcade.observer.utils.asObserver
import net.casual.arcade.observer.utils.getObservers
import net.casual.arcade.tests.server.ArcadeTestSuite
import net.casual.arcade.utils.TimeUtils.Ticks
import net.casual.arcade.utils.coroutine.delay
import net.casual.arcade.utils.player.username
import net.fabricmc.fabric.api.gametest.v1.GameTest
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket
import net.minecraft.world.entity.EntityTypes

@Suppress("FunctionName", "Unused")
object NametagPacketTests: ArcadeTestSuite() {
    override val namespace: String = ArcadeNametags.MOD_ID

    @GameTest(maxTicks = 400)
    fun `observer is sent nametag mounted on player`(context: TestContext) = context.test {
        val [observee, observer] = spawnObservedPlayer()

        observee.nametagExtension.add(Nametag.simple(Component.literal("Nametag")))
        val mount = awaitNametagMount(observee, observer)

        val spawned = observer.sent<ClientboundAddEntityPacket> { it.id == mount }.lastOrNull()
        assertNotNull(spawned, "Expected the nametag mount to be spawned").type shouldEqual EntityTypes.ARMOR_STAND
    }

    @GameTest(maxTicks = 400)
    fun `removing last nametag despawns its mount`(context: TestContext) = context.test {
        val [observee, observer] = spawnObservedPlayer()

        val nametag = Nametag.simple(Component.literal("Nametag"))
        observee.nametagExtension.add(nametag)
        val mount = awaitNametagMount(observee, observer)
        observer.clearPackets()

        observee.nametagExtension.remove(nametag)
        delay(1.Ticks)

        assertDespawned(observer, mount)
    }

    @GameTest(maxTicks = 400)
    fun `removing nametags individually despawns their mount`(context: TestContext) = context.test {
        val [observee, observer] = spawnObservedPlayer()

        val first = Nametag.simple(Component.literal("First"))
        val second = Nametag.simple(Component.literal("Second"))
        observee.nametagExtension.add(first)
        observee.nametagExtension.add(second)
        val mount = awaitNametagMount(observee, observer)
        observer.clearPackets()

        observee.nametagExtension.remove(second)
        delay(1.Ticks)

        observer.assertSent<ClientboundSetPassengersPacket> { it.vehicle == mount }
        observer.assertNotSent<ClientboundRemoveEntitiesPacket> { mount in it.entityIds }
        observer.clearPackets()

        observee.nametagExtension.remove(first)
        delay(1.Ticks)

        assertDespawned(observer, mount)
    }

    @GameTest(maxTicks = 400)
    fun `removing all nametags despawns their mount`(context: TestContext) = context.test {
        val [observee, observer] = spawnObservedPlayer()

        observee.nametagExtension.add(Nametag.simple(Component.literal("First")))
        observee.nametagExtension.add(Nametag.simple(Component.literal("Second")))
        val mount = awaitNametagMount(observee, observer)
        observer.clearPackets()

        observee.nametagExtension.removeAll()
        delay(1.Ticks)

        assertDespawned(observer, mount)
    }

    private suspend fun TestContext.spawnObservedPlayer(): Pair<TestFakePlayer, TestFakePlayer> {
        val observee = player(1, 0, 1).spawn()
        val observer = player(3, 0, 1).spawn()
        assertEventually(message = "Expected ${observer.username} to start observing ${observee.username}") {
            observee.getObservers().isObserving(observer.asObserver())
        }
        return observee to observer
    }

    private suspend fun TestContext.awaitNametagMount(observee: TestFakePlayer, observer: TestFakePlayer): Int {
        assertEventually(message = "Expected a nametag mount on ${observee.username}") {
            findNametagMount(observee, observer) != null
        }
        val passengers = findNametagMount(observee, observer)!!.passengers
        passengers.size shouldEqual 1
        return passengers[0]
    }

    private fun TestContext.assertDespawned(observer: TestFakePlayer, id: Int) {
        val removed = observer.sent<ClientboundRemoveEntitiesPacket> { id in it.entityIds }
        assertTrue(removed.isNotEmpty(), "Expected the nametag mount to be despawned, saw: ${observer.packetsAsString()}")
    }

    private fun findNametagMount(observee: TestFakePlayer, observer: TestFakePlayer): ClientboundSetPassengersPacket? {
        return observer.sent<ClientboundSetPassengersPacket> { packet ->
            packet.vehicle == observee.id && packet.passengers.isNotEmpty()
        }.lastOrNull()
    }
}
