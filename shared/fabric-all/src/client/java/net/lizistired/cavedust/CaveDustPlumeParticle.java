// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustSpawnBudget;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** The broad short-lived native particle. */
final class CaveDustPlumeParticle extends CaveDustLocalParticle {
    CaveDustPlumeParticle(CaveDustParticleContext.Session session, double x, double y, double z,
                          TextureAtlasSprite sprite, int radius, DustSpawnBudget.Ticket ticket) {
        super(session, x, y, z, sprite, radius, true, ticket);
    }
}
