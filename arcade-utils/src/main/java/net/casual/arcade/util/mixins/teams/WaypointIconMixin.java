/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.util.mixins.teams;

import net.casual.arcade.utils.scoreboard.TeamUtilsKt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.waypoints.Waypoint;
import org.jetbrains.annotations.NotNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Optional;
import java.util.function.Supplier;

@Mixin(Waypoint.Icon.class)
public class WaypointIconMixin {
    @Redirect(
        method = "cloneAndAssignStyle",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/Optional;or(Ljava/util/function/Supplier;)Ljava/util/Optional;"
        )
    )
    @SuppressWarnings("OptionalUsedAsFieldOrParameterType")
    private Optional<Integer> replaceTeamColorWithCustom(
        Optional<Integer> instance,
        @NotNull Supplier<? extends Optional<? extends Integer>> supplier,
        LivingEntity livingEntity
    ) {
        return instance.or(() -> {
            return Optional.ofNullable(livingEntity.getTeam())
                .flatMap(team -> Optional.ofNullable(TeamUtilsKt.getHexColor(team)));
        });
    }
}
