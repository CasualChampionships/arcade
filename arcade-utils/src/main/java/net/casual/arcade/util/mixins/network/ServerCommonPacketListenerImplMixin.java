/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.util.mixins.network;

import net.casual.arcade.util.ducks.ConnectionAddressHolder;
import net.minecraft.network.Connection;
import net.minecraft.network.ServerConnectionDetails;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ServerCommonPacketListenerImpl.class)
public class ServerCommonPacketListenerImplMixin implements ConnectionAddressHolder {
    @Shadow @Final protected Connection connection;

    @Nullable
    @Override
    public ServerConnectionDetails arcade_getConnectionDetails() {
        return ((ConnectionAddressHolder) this.connection).arcade_getConnectionDetails();
    }
}
