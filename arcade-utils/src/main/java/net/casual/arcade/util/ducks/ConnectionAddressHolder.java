/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.util.ducks;

import net.minecraft.network.ServerConnectionDetails;
import org.jetbrains.annotations.Nullable;

public interface ConnectionAddressHolder {
    @Nullable ServerConnectionDetails arcade_getConnectionDetails();
}
