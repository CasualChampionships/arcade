/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.minigame.mixins.recipe;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.casual.arcade.minigame.Minigame;
import net.casual.arcade.minigame.utils.MinigameUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.RecipeCraftingHolder;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RecipeCraftingHolder.class)
public interface RecipeCraftingHolderMixin {
	@ModifyExpressionValue(
		method = "setRecipeUsed(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/crafting/RecipeHolder;)Z",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/stats/ServerRecipeBook;contains(Lnet/minecraft/resources/ResourceKey;)Z"
		)
	)
	private boolean doesPlayerHaveRecipe(boolean original, ServerPlayer player, RecipeHolder<?> recipe) {
		if (original) {
			return true;
		}
		Minigame minigame = MinigameUtils.getMinigame(player);
		return minigame != null && minigame.getRecipes().has(player, recipe.id());
	}
}
