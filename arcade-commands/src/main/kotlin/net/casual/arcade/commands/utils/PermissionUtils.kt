/*
 * Copyright (c) 2026 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.commands.utils

import net.fabricmc.fabric.api.permission.v1.PermissionContext
import net.fabricmc.fabric.impl.permission.FabricPermissionCommandCheck
import net.minecraft.server.level.ServerPlayer
import java.util.function.Predicate

public val PermissionContext.player: ServerPlayer?
    get() = this.get(PermissionContext.ENTITY) as? ServerPlayer

@Suppress("UNCHECKED_CAST")
public fun <S: Any> Predicate<S>.orRequires(other: Predicate<S>): Predicate<S> {
    val first = this as Predicate<Any>
    val second = other as Predicate<Any>
    return createCommandCheck { context -> first.test(context) || second.test(context) }
}

@Suppress("UNCHECKED_CAST")
public fun <S: Any> Predicate<S>.andRequires(other: Predicate<S>): Predicate<S> {
    val first = this as Predicate<Any>
    val second = other as Predicate<Any>
    return createCommandCheck { context -> first.test(context) && second.test(context) }
}

@Suppress("UnstableApiUsage")
private fun <S: Any> createCommandCheck(predicate: (Any) -> Boolean): Predicate<S> {
    return FabricPermissionCommandCheck<S>({ owner -> predicate.invoke(owner) }, { context -> predicate.invoke(context) })
}
