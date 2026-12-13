/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.util.ducks;

import net.minecraft.network.ServerConnectionDetails;

public interface MutableConnectionAddressHolder extends ConnectionAddressHolder {
    void arcade_setConnectionDetails(ServerConnectionDetails details);
}
