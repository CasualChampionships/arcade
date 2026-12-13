/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.util.mixins.network;

import net.casual.arcade.util.ducks.MutableConnectionAddressHolder;
import net.minecraft.network.Connection;
import net.minecraft.network.ServerConnectionDetails;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Connection.class)
public class ConnectionMixin implements MutableConnectionAddressHolder {
    @Unique private ServerConnectionDetails arcade_details = null;

    @Override
    public void arcade_setConnectionDetails(ServerConnectionDetails details) {
        this.arcade_details = details;
    }

    @Nullable
    @Override
    public ServerConnectionDetails arcade_getConnectionDetails() {
        return this.arcade_details;
    }
}
