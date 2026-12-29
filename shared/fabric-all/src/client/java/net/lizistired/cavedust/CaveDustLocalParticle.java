// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustEnvironmentCache;
import net.lizistired.cavedust.shared.DustMath;
import net.lizistired.cavedust.shared.DustSpawnBudget;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** Common lifecycle and native visual envelope for the two local particle variants. */
abstract class CaveDustLocalParticle extends SingleQuadParticle {
    private final CaveDustParticleContext.Session session;
    private final DustSpawnBudget.Ticket ticket;
    private final boolean plume;
    private final int radius;
    private final double maxDistanceSquared;
    private int environmentCheckDelay;
    private boolean cachedSeesSky;
    private double cachedHeatStrength;
    private float environmentFade = 1.0F;
    private boolean retiring;

    CaveDustLocalParticle(CaveDustParticleContext.Session session, double x, double y, double z,
                          TextureAtlasSprite sprite, int radius, boolean plume, DustSpawnBudget.Ticket ticket) {
        super(session.level, x, y, z, sprite);
        this.session = session;
        this.ticket = ticket;
        ticket.bind(this);
        this.plume = plume;
        this.radius = radius;
        this.maxDistanceSquared = DustMath.square(DustMath.maxDistance(radius));
        this.lifetime = plume ? DustMath.PLUME_LIFETIME : DustMath.MOTE_LIFETIME;
        this.quadSize = plume ? 10.0F : 0.05F;
        this.xd = this.zd = 0.0D;
        this.yd = -0.007000000216066837D;
        this.hasPhysics = false;
        this.alpha = 0.0F;
        this.environmentCheckDelay = this.random.nextInt(DustMath.ENVIRONMENT_CHECK_INTERVAL);
    }

    @Override
    public void tick() {
        CaveDustParticleContext.PlayerSnapshot player = session.player();
        if (!player.available() || !player.enabled()) retiring = true;

        if (!retiring && environmentCheckDelay-- <= 0) {
            DustEnvironmentCache.Sample sample = session.environmentAt(this.x, this.y, this.z);
            if (sample.available()) {
                retiring = sample.obstructedAt(this.x, this.y, this.z);
                cachedSeesSky = sample.seesSky();
                cachedHeatStrength = sample.heatStrength();
                environmentCheckDelay = DustMath.ENVIRONMENT_CHECK_INTERVAL - 1;
            } else {
                environmentCheckDelay = DustMath.ENVIRONMENT_RETRY_INTERVAL - 1;
            }
        }

        if (!retiring && player.available()) {
            double distSq = DustMath.square(this.x - player.x()) + DustMath.square(this.y - player.y())
                    + DustMath.square(this.z - player.z());
            double influence = DustMath.wakeInfluence(distSq) * (plume ? 0.5D : 1.0D);
            this.xd += player.movementX() * influence;
            this.yd += player.movementY() * influence * 0.2D;
            this.zd += player.movementZ() * influence;
        }

        // Preserve the original mote turbulence/heat lift; the broad plume remains a slow cloud.
        if (!plume) {
            if (cachedSeesSky) {
                this.xd *= 0.98D;
                this.zd *= 0.98D;
                this.yd -= 0.01D;
            } else {
                this.xd *= 0.995D;
                this.yd += (this.random.nextFloat() - 0.5F) * 0.002F;
                this.zd *= 0.995D;
            }
            this.xd += (this.random.nextFloat() - 0.5F) * 0.002F;
            this.zd += (this.random.nextFloat() - 0.5F) * 0.002F;
            if (cachedHeatStrength > 0.0D) {
                double lift = Math.min(cachedHeatStrength * 0.02D, 0.03D);
                this.yd = this.yd * 0.9D + lift * 0.1D;
                this.xd += (this.random.nextFloat() - 0.5F) * lift * 0.3D;
                this.zd += (this.random.nextFloat() - 0.5F) * lift * 0.3D;
            }
            this.yd = Math.min(this.yd, 0.05D);
        }

        // Apply the current displacement response before native motion/interpolation.
        super.tick();
        if (!isAlive()) return;

        if (player.available()) {
            double eyeDistSq = DustMath.square(this.x - player.eyeX()) + DustMath.square(this.y - player.eyeY())
                    + DustMath.square(this.z - player.eyeZ());
            retiring |= eyeDistSq > maxDistanceSquared;
            environmentFade = DustMath.environmentFade(environmentFade, !retiring);
            this.alpha = DustMath.opacity(plume, Math.sqrt(eyeDistSq), radius, this.age, this.lifetime, environmentFade);
        } else {
            // A retired session cannot inherit the next world's camera or movement.
            environmentFade = DustMath.environmentFade(environmentFade, false);
            this.alpha = Math.max(0.0F, this.alpha - 0.125F);
        }

        if (environmentFade <= 0.0F) remove();
    }

    @Override
    public void remove() {
        super.remove();
        if (ticket != null) ticket.release();
    }

    @Override
    protected Layer getLayer() { return Layer.TRANSLUCENT; }
}
