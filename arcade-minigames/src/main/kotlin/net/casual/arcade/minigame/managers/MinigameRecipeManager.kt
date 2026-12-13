/*
 * Copyright (c) 2024 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.minigame.managers

import com.google.common.collect.HashMultimap
import it.unimi.dsi.fastutil.objects.ObjectArrayList
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap
import net.casual.arcade.events.server.player.PlayerClientboundPacketEvent
import net.casual.arcade.events.utils.register
import net.casual.arcade.minigame.Minigame
import net.casual.arcade.minigame.ducks.RecipeGroupResolver
import net.casual.arcade.minigame.events.MinigameAddPlayerEvent
import net.casual.arcade.minigame.events.MinigameRemovePlayerEvent
import net.casual.arcade.utils.ArcadeUtils
import net.casual.arcade.utils.collection.concat
import net.casual.arcade.utils.server.player
import net.minecraft.core.UUIDUtil
import net.minecraft.core.registries.Registries
import net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket
import net.minecraft.network.protocol.game.ClientboundRecipeBookRemovePacket
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.crafting.*
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry
import net.minecraft.world.item.crafting.display.RecipeDisplayId
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import org.jetbrains.annotations.ApiStatus.Internal
import java.util.*
import kotlin.jvm.optionals.getOrNull

/**
 * This class manages the recipes of a minigame.
 *
 * All recipes added to this manager are local to the
 * minigame only and do not exist outside the context
 * of the minigame.
 *
 * @see Minigame.recipes
 */
public class MinigameRecipeManager(
    private val minigame: Minigame
) {
    private val holdersWithEntries = ObjectArrayList<RecipeManager.ServerDisplayInfo?>()
    private val recipeToDisplays = Reference2ObjectOpenHashMap<ResourceKey<Recipe<*>>, List<RecipeManager.ServerDisplayInfo>>()

    private val recipesByType = HashMultimap.create<RecipeType<*>, RecipeHolder<*>>()
    private val recipesById = Reference2ObjectOpenHashMap<ResourceKey<Recipe<*>>, RecipeHolder<*>>()
    private val players = HashMultimap.create<UUID, ResourceKey<Recipe<*>>>()

    init {
        this.minigame.events.register<PlayerClientboundPacketEvent>(this::onClientboundPacket)
        this.minigame.events.register<MinigameAddPlayerEvent>(this::onPlayerAdded)
        this.minigame.events.register<MinigameRemovePlayerEvent>(this::onPlayerRemoved)
    }

    /**
     * This adds a recipe to the [minigame].
     *
     * @param recipe The recipe to add.
     */
    public fun add(recipe: RecipeHolder<*>) {
        this.recipesByType.put(recipe.value.type, recipe)
        this.recipesById[recipe.id] = recipe

        this.addEntries(recipe)
    }

    /**
     * This removes a recipe from the [minigame].
     *
     * @param key The recipe key.
     */
    public fun remove(key: ResourceKey<Recipe<*>>): Boolean {
        val holder = this.recipesById[key] ?: return false
        for (uuid in this.players.keySet().toList()) {
            val player = this.minigame.server.player(uuid)
            if (player != null) {
                this.revoke(player, key)
            } else {
                this.players.remove(uuid, key)
            }
        }

        this.recipesById.remove(key)
        this.recipesByType.remove(holder.value.type, holder)
        val displays = this.recipeToDisplays.remove(key) ?: return true
        for (info in displays) {
            this.holdersWithEntries[-(info.display.id.index + 1)] = null
        }
        return true
    }

    /**
     * This adds a collection of recipes to the [minigame].
     *
     * @param recipes The recipes to add.
     */
    public fun addAll(recipes: Collection<RecipeHolder<*>>) {
        for (recipe in recipes) {
            this.recipesByType.put(recipe.value.type, recipe)
            this.recipesById[recipe.id] = recipe

            this.addEntries(recipe)
        }
    }

    /**
     * This gets all the recipes registered for the [minigame].
     *
     * @return All the minigame recipes.
     */
    public fun all(): Collection<RecipeHolder<*>> {
        return this.recipesById.values
    }

    public fun keys(): Set<ResourceKey<Recipe<*>>> {
        return this.recipesById.keys
    }

    /**
     * This gets all the recipes registered for the [minigame]
     * for a specific recipe [type].
     *
     * @param type The specific recipe type to search for.
     * @return All the recipes with that type.
     */
    public fun <I: RecipeInput, R: Recipe<I>> all(type: RecipeType<R>): Set<RecipeHolder<R>> {
        @Suppress("UNCHECKED_CAST")
        return this.recipesByType.get(type) as Set<RecipeHolder<R>>
    }

    /**
     * This grants a player a minigame recipe.
     *
     * @param player The player to grant the recipe for.
     * @param recipe The recipe to grant.
     * @param toast Whether the recipe toast should be shown, `true` by default.
     */
    public fun grant(player: ServerPlayer, recipe: ResourceKey<Recipe<*>>, toast: Boolean = true): Boolean {
        val displays = this.recipeToDisplays[recipe]
        if (!displays.isNullOrEmpty() && this.players.put(player.uuid, recipe)) {
            player.connection.send(ClientboundRecipeBookAddPacket(
                this.mapToEntries(displays, toast), false
            ))
            return true
        }
        return false
    }

    /**
     * This grants a player a minigame recipe.
     *
     * @param uuid The uuid of the player to grant the recipe for.
     * @param recipe The recipe to grant.
     * @param toast Whether the recipe toast should be shown, `true` by default.
     */
    public fun grant(uuid: UUID, recipe: ResourceKey<Recipe<*>>, toast: Boolean = true): Boolean {
        val player = this.minigame.server.player(uuid)
        if (player != null) {
            return this.grant(player, recipe, toast)
        }

        val displays = this.recipeToDisplays[recipe]
        return !displays.isNullOrEmpty() && this.players.put(uuid, recipe)
    }

    /**
     * This grants a player a collection of minigame recipes;
     * by default, all minigame recipes are granted.
     *
     * @param player The player to grant the recipes for.
     * @param recipes The recipes to grant.
     * @param toast Whether the recipe toast should be shown, `true` by default.
     */
    public fun grantAll(
        player: ServerPlayer,
        recipes: Collection<ResourceKey<Recipe<*>>> = this.keys(),
        toast: Boolean = true
    ) {
        val awarded = ArrayList<RecipeManager.ServerDisplayInfo>()
        for (recipe in recipes) {
            val displays = this.recipeToDisplays[recipe] ?: continue
            if (this.players.put(player.uuid, recipe)) {
                awarded.addAll(displays)
            }
        }
        if (awarded.isNotEmpty()) {
            player.connection.send(ClientboundRecipeBookAddPacket(
                this.mapToEntries(awarded, toast), false
            ))
        }
    }

    /**
     * This revokes a minigame recipe from a player.
     *
     * @param player The player to revoke the recipe from.
     * @param recipe The recipe to revoke.
     */
    public fun revoke(player: ServerPlayer, recipe: ResourceKey<Recipe<*>>) {
        if (this.players.remove(player.uuid, recipe)) {
            val displays = this.recipeToDisplays[recipe]
            if (displays.isNullOrEmpty()) {
                return
            }
            player.connection.send(ClientboundRecipeBookRemovePacket(displays.map { it.display.id }))
        }
    }

    /**
     * This revokes a collection of minigame recipes from a player;
     * by default, all minigame recipes are revoked.
     *
     * @param player The player to revoke the recipes from.
     * @param recipes The recipes to revoke.
     */
    public fun revokeAll(player: ServerPlayer, recipes: Collection<ResourceKey<Recipe<*>>> = this.keys()) {
        val revoked = ArrayList<RecipeDisplayId>()
        for (recipe in recipes) {
            if (this.players.remove(player.uuid, recipe)) {
                val displays = this.recipeToDisplays[recipe] ?: continue
                displays.mapTo(revoked) { it.display.id }
            }
        }
        player.connection.send(ClientboundRecipeBookRemovePacket(revoked))
    }

    /**
     * This checks if a player has a minigame recipe.
     *
     * @param player The player to check.
     * @param key The recipe key to check.
     * @return `true` if the player has the recipe, `false` otherwise.
     */
    public fun has(player: ServerPlayer, key: ResourceKey<Recipe<*>>): Boolean {
        return this.players[player.uuid].contains(key)
    }

    /**
     * Gets a recipe holder by its [key].
     *
     * @param key The recipe key.
     * @return The recipe holder, may be `null` if the key is invalid.
     */
    public fun get(key: ResourceKey<Recipe<*>>): RecipeHolder<*>? {
        return this.recipesById[key]
    }

    @Internal
    public fun getHolderWithEntry(id: Int): RecipeManager.ServerDisplayInfo? {
        return this.holdersWithEntries.getOrNull(-(id + 1))
    }

    @Internal
    public fun <I: RecipeInput, R: Recipe<I>> find(
        type: RecipeType<R>,
        input: I,
        level: ServerLevel
    ): Optional<RecipeHolder<R>> {
        return this.all(type).stream()
            .filter { holder -> holder.value.matches(input, level) }
            .findFirst()
    }

    internal fun debug(output: ValueOutput) {
        output.store("all", Identifier.CODEC.listOf(), this.all().map { it.id.identifier() })
    }

    internal fun serialize(list: ValueOutput.ValueOutputList) {
        for ((player, recipes) in this.players.asMap()) {
            val child = list.addChild()
            child.store("uuid", UUIDUtil.STRING_CODEC, player)
            child.store("recipes", ResourceKey.codec(Registries.RECIPE).listOf(), recipes.toList())
        }
    }

    internal fun deserialize(list: ValueInput.ValueInputList) {
        for (child in list) {
            val uuid = child.read("uuid", UUIDUtil.STRING_CODEC).getOrNull() ?: continue
            for (key in child.listOrEmpty("recipes", ResourceKey.codec(Registries.RECIPE))) {
                if (!this.recipesById.containsKey(key)) {
                    ArcadeUtils.logger.warn("Minigame ${this.minigame.id} is missing recipe ${key.identifier()}, dropping for $uuid")
                    continue
                }
                this.players.put(uuid, key)
            }
        }
    }

    private fun onPlayerAdded(event: MinigameAddPlayerEvent) {
        val player = event.player
        val entries = this.mapToEntries(this.getDisplaysForPlayer(player), false)
        player.connection.send(ClientboundRecipeBookAddPacket(entries, false))
    }

    private fun onPlayerRemoved(event: MinigameRemovePlayerEvent) {
        val player = event.player
        val ids = this.getDisplaysForPlayer(player).map { it.display.id }
        player.connection.send(ClientboundRecipeBookRemovePacket(ids))
    }

    private fun onClientboundPacket(event: PlayerClientboundPacketEvent) {
        val packet = event.packet
        if (packet is ClientboundRecipeBookAddPacket) {
            if (!packet.replace) {
                return
            }
            val displays = this.getDisplaysForPlayer(event.player)
            if (displays.isNotEmpty()) {
                val modified = packet.entries.concat(this.mapToEntries(displays, false))
                event.packet = ClientboundRecipeBookAddPacket(modified, false)
            }
        }
    }

    private fun mapToEntries(
        displays: List<RecipeManager.ServerDisplayInfo>,
        toast: Boolean
    ): List<ClientboundRecipeBookAddPacket.Entry> {
        val groups = this.minigame.server.recipeManager as RecipeGroupResolver
        return displays.map { info ->
            val entry = info.display
            val group = groups.arcade_getRecipeGroup(info.parent.value.group())
            val grouped = RecipeDisplayEntry(entry.id, entry.display, group, entry.category, entry.craftingRequirements)
            ClientboundRecipeBookAddPacket.Entry(grouped, toast, false)
        }
    }

    private fun getDisplaysForPlayer(player: ServerPlayer): List<RecipeManager.ServerDisplayInfo> {
        val recipes = this.players[player.uuid]
        if (recipes.isEmpty()) {
            return listOf()
        }

        val unlocked = ArrayList<RecipeManager.ServerDisplayInfo>()
        for (recipe in recipes) {
            val displays = this.recipeToDisplays[recipe] ?: continue
            unlocked.addAll(displays)
        }
        return unlocked
    }

    private fun addEntries(holder: RecipeHolder<*>) {
        val recipe = holder.value
        val displays = ObjectArrayList<RecipeManager.ServerDisplayInfo>(recipe.display().size)

        val ingredients = if (recipe.isSpecial) Optional.empty() else Optional.of(recipe.placementInfo().ingredients())
        for (display in recipe.display()) {
            val id = -(this.holdersWithEntries.size + 1)
            val entry = RecipeDisplayEntry(RecipeDisplayId(id), display, OptionalInt.empty(), recipe.recipeBookCategory(), ingredients)
            val info = RecipeManager.ServerDisplayInfo(entry, holder)
            this.holdersWithEntries.add(info)
            displays.add(info)
        }

        this.recipeToDisplays[holder.id] = displays
    }
}