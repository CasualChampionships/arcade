/*
 * Copyright (c) 2024 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.minigame.mixins.recipe;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.casual.arcade.minigame.Minigame;
import net.casual.arcade.minigame.ducks.RecipeGroupResolver;
import net.casual.arcade.minigame.utils.MinigameUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin implements RecipeGroupResolver {
	@Shadow private List<RecipeManager.ServerDisplayInfo> allDisplays;

	@Unique private final Object2IntMap<String> arcade_recipeGroups = new Object2IntOpenHashMap<>();
	@Unique private int arcade_nextRecipeGroup = 0;

	@Inject(
		method = "finalizeRecipeLoading",
		at = @At("TAIL")
	)
	private void onFinalizeRecipeLoading(FeatureFlagSet enabledFlags, CallbackInfo ci) {
		this.arcade_recipeGroups.clear();
		this.arcade_nextRecipeGroup = 0;
		for (RecipeManager.ServerDisplayInfo info : this.allDisplays) {
			OptionalInt group = info.display().group();
			if (group.isPresent()) {
				this.arcade_recipeGroups.put(info.parent().value().group(), group.getAsInt());
				this.arcade_nextRecipeGroup = Math.max(this.arcade_nextRecipeGroup, group.getAsInt() + 1);
			}
		}
	}

	@SuppressWarnings("OptionalUsedAsFieldOrParameterType")
	@ModifyReturnValue(
		method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;",
		at = @At("RETURN")
	)
	private <I extends RecipeInput, T extends Recipe<I>> Optional<RecipeHolder<T>> modifyRecipe(
		Optional<RecipeHolder<T>> original,
		RecipeType<T> type,
		I input,
		Level level
	) {
		if (original.isPresent() || !(level instanceof ServerLevel serverLevel)) {
			return original;
		}

		for (Minigame minigame : MinigameUtils.getMinigames(serverLevel)) {
			Optional<RecipeHolder<T>> recipe = minigame.getRecipes().find(type, input, serverLevel);
			if (recipe.isPresent()) {
				return recipe;
			}
		}
		return original;
 	}

	@Override
	public OptionalInt arcade_getRecipeGroup(String group) {
		if (group.isEmpty()) {
			return OptionalInt.empty();
		}
		return OptionalInt.of(this.arcade_recipeGroups.computeIfAbsent(group, _ -> this.arcade_nextRecipeGroup++));
	}
}
