// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustEnvironmentCache;
import net.lizistired.cavedust.shared.DustMath;
import net.lizistired.cavedust.shared.DustSpawnBudget;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import static net.lizistired.cavedust.shared.DustMath.square;

/** Native particles only. World physics queries use the bounded client-thread cache. */
abstract class CaveDustParticle extends TextureSheetParticle {
    private final DustSpawnBudget.Ticket ticket;
    private final Object sessionToken;
    private final boolean plume;
    private final double radius;
    private final double farDistanceSquared;
    private int environmentCheckDelay;
    private boolean cachedSeesSky;
    private double cachedHeatStrength;
    private boolean retiring;
    private float environmentFade = 1.0F;

    CaveDustParticle(ClientLevel level, double x, double y, double z,
                     TextureAtlasSprite sprite, double radius, DustSpawnBudget.Ticket ticket, boolean plume) {
        super(level, x, y, z);
        this.radius = radius;
        this.ticket = ticket;
        if (ticket != null) ticket.bind(this);
        this.sessionToken = CaveDustParticleContext.token(level);
        this.plume = plume;
        this.farDistanceSquared = square(DustMath.maxDistance(radius));
        this.lifetime = plume ? DustMath.PLUME_LIFETIME : DustMath.MOTE_LIFETIME;
        this.quadSize = plume ? 10.0F : 0.05F;
        this.xd = 0.0D;
        this.yd = -0.007000000216066837D;
        this.zd = 0.0D;
        this.hasPhysics = false;
        this.alpha = 0.0F;
        this.setSprite(sprite);
        this.environmentCheckDelay = this.random.nextInt(DustMath.ENVIRONMENT_CHECK_INTERVAL);
    }

    @Override public void tick() {
        CaveDustParticleContext.PlayerSnapshot player = CaveDustParticleContext.player(this.level, sessionToken);
        if (!player.available() || !player.enabled()) retiring = true;
        if (!retiring && environmentCheckDelay-- <= 0) {
            DustEnvironmentCache.Sample environment = CaveDustParticleContext.environmentAt(this.level, sessionToken, this.x, this.y, this.z);
            if (environment.available()) {
                cachedSeesSky = environment.seesSky();
                cachedHeatStrength = environment.heatStrength();
                if (environment.obstructedAt(this.x, this.y, this.z)) retiring = true;
                environmentCheckDelay = DustMath.ENVIRONMENT_CHECK_INTERVAL - 1;
            } else {
                // A worker cache miss is not proof of obstruction. Retry shortly.
                environmentCheckDelay = DustMath.ENVIRONMENT_RETRY_INTERVAL - 1;
            }
        }
        if (!retiring && player.available()) {
            double influence = DustMath.wakeInfluence(square(this.x - player.x())
                    + square(this.y - player.y()) + square(this.z - player.z()))
                    * (plume ? 0.5D : 1.0D);
            var motion = player.motion();
            this.xd += motion.dx() * influence;
            this.yd += motion.dy() * influence * 0.2D;
            this.zd += motion.dz() * influence;
        }
        // Preserve the original mote turbulence/heat lift; a broad plume remains a slow cloud.
        if (!retiring && !plume) {
            this.xd *= cachedSeesSky ? 0.98D : 0.995D;
            this.zd *= cachedSeesSky ? 0.98D : 0.995D;
            this.yd += cachedSeesSky ? -0.01D : (random.nextFloat() - 0.5F) * 0.002F;
            this.xd += (random.nextFloat() - 0.5F) * 0.002F;
            this.zd += (random.nextFloat() - 0.5F) * 0.002F;
            if (cachedHeatStrength > 0) {
                double lift = Math.min(cachedHeatStrength * 0.02D, 0.03D);
                this.yd = this.yd * 0.9D + lift * 0.1D;
                this.xd += (random.nextFloat() - 0.5F) * lift * 0.3D;
                this.zd += (random.nextFloat() - 0.5F) * lift * 0.3D;
            }
            this.yd = Math.min(this.yd, 0.05D);
        }
        if (retiring) this.xd = this.yd = this.zd = 0;
        super.tick();
        if (!isAlive()) return;

        if (player.available()) {
            double eyeDistanceSquared = square(this.x - player.eyeX())
                    + square(this.y - player.eyeY()) + square(this.z - player.eyeZ());
            if (eyeDistanceSquared >= farDistanceSquared) retiring = true;
            environmentFade = DustMath.environmentFade(environmentFade, !retiring);
            this.alpha = DustMath.opacity(plume, Math.sqrt(eyeDistanceSquared), radius,
                    this.age, this.lifetime, environmentFade);
        } else {
            environmentFade = DustMath.environmentFade(environmentFade, false);
            this.alpha = Math.max(0.0F, this.alpha - 0.125F);
        }
        if (environmentFade <= 0.0F) remove();
    }

    @Override public void remove() {
        super.remove();
        if (ticket != null) ticket.release();
    }

    @Override public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }
}
