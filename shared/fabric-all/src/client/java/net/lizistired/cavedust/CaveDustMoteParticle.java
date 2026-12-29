// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustSpawnBudget;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** The small long-lived native particle. */
final class CaveDustMoteParticle extends CaveDustLocalParticle {
    CaveDustMoteParticle(CaveDustParticleContext.Session session, double x, double y, double z,
                         TextureAtlasSprite sprite, int radius, DustSpawnBudget.Ticket ticket) {
        super(session, x, y, z, sprite, radius, false, ticket);
    }
}
