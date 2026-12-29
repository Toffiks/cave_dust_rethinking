// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;

final class CaveDustPlumeParticle extends SingleQuadParticle {
    private final int spawnRadius;
    CaveDustPlumeParticle(ClientLevel level, double x, double y, double z,
                          double velocityX, double velocityY, double velocityZ,
                          SpriteSet sprites, int spawnRadius) {
        super(level, x, y, z, sprites.first());
        this.spawnRadius = spawnRadius;
        this.lifetime = 60;
        this.quadSize = 10.0F;
        this.xd = velocityX;
        this.yd = -0.007000000216066837D;
        this.zd = velocityZ;
        this.x = x;
        this.y = y;
        this.z = z;
        this.hasPhysics = false;
        this.alpha = 0.0F;
        updateAlpha();
    }

    @Override
    public void tick() {
        super.tick();
        updateAlpha();
    }

    private void updateAlpha() {
        CaveDustParticleContext.PlayerSnapshot player = CaveDustParticleContext.player();
        if (!player.available()) {
            return;
        }
        double distance = Math.sqrt(square(this.x - player.eyeX())
                + square(this.y - player.eyeY())
                + square(this.z - player.eyeZ()));
        this.alpha = opacity(distance, spawnRadius, this.age, this.lifetime);
    }

    static float opacity(double distance, int radius, int age, int lifetime) {
        double fadeStart = Math.min(1.75D, radius * 0.5D);
        double fadeEnd = Math.max(fadeStart + 0.25D, Math.min(10.0D, radius));
        double distanceFade = Math.max(0.0D, Math.min(1.0D, (distance - fadeStart) / (fadeEnd - fadeStart)));
        double ageFade = Math.max(0.0D, Math.min(1.0D, 1.0D - (double) age / lifetime));
        return (float) (0.5D * distanceFade * ageFade);
    }

    private static double square(double value) {
        return value * value;
    }

    @Override
    protected Layer getLayer() {
        return Layer.TRANSLUCENT;
    }

}
