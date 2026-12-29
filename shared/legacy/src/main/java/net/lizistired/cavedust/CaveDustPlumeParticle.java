// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustSpawnBudget;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

final class CaveDustPlumeParticle extends CaveDustParticle {
    CaveDustPlumeParticle(ClientLevel level, double x, double y, double z,
                          TextureAtlasSprite sprite, double radius, DustSpawnBudget.Ticket ticket) {
        super(level, x, y, z, sprite, radius, ticket, true);
    }
}
