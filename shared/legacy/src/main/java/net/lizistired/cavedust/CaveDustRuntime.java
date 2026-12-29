// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustMath;
import net.lizistired.cavedust.shared.DustMotion;
import net.lizistired.cavedust.shared.DustNativeRate;
import net.lizistired.cavedust.shared.DustSpawnBudget;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biomes;

import java.util.Random;

/** The 1.20.1/1.21.1 Mojang API surface is identical here. Only loader hooks differ. */
final class CaveDustRuntime {
    private static final Random RANDOM = new Random();
    private static final double SPAWN_CENTER_HEIGHT = 1.4D;
    private static final ResourceLocation MOTE_SPRITE = ResourceLocation.tryParse("minecraft:generic_0");
    private static final ResourceLocation PLUME_SPRITE = ResourceLocation.tryParse("minecraft:big_smoke_0");
    private static final DustSpawnBudget BUDGET = new DustSpawnBudget();
    private static final DustMotion MOTION = new DustMotion();
    private static final BlockPos.MutableBlockPos SPAWN_POSITION = new BlockPos.MutableBlockPos();
    private static ClientLevel lastLevel;
    private static LocalPlayer lastPlayer;

    private CaveDustRuntime() {}

    static void tick(Minecraft client, CaveDustConfig config, KeyMapping toggleKey, KeyMapping reloadKey) {
        ClientLevel level = client.level;
        LocalPlayer player = client.player;
        if (lastLevel != level || lastPlayer != player) {
            if (lastLevel != level) BUDGET.reset();
            else BUDGET.resetRate();
            MOTION.reset();
            CaveDustParticleContext.clear();
            lastLevel = level;
            lastPlayer = player;
        }
        if (level == null || player == null || config == null || client.isPaused()) return;

        BUDGET.tick();
        if (toggleKey.consumeClick()) {
            boolean enabled = config.toggleEnabled();
            config.saveIfDirty();
            player.displayClientMessage(Component.translatable("debug.cavedust.toggle." + enabled), true);
        }
        if (reloadKey.consumeClick()) {
            boolean loaded = config.reload();
            player.displayClientMessage(Component.translatable(loaded ? "debug.cavedust.reload" : "debug.cavedust.reload.failed"), true);
        }
        double width = config.width();
        DustMotion.Frame motion = MOTION.update(player.getX(), player.getY(), player.getZ(), width);
        boolean eligible = shouldSpawnDust(level, player, config);
        CaveDustParticleContext.update(client, motion, config.enabled());
        if (!eligible) {
            BUDGET.resetRate();
            return;
        }
        ParticleOptions particle = config.particle();
        boolean plume = CaveDustConfig.PLUME_PARTICLE_ID.equals(config.particleName());
        double targetRate = DustMath.depthFactor(player.getBlockY(), config.lowerLimit(), config.upperLimit())
                * config.particleMultiplier();
        targetRate = DustNativeRate.adjusted(targetRate, config.particleName(), particle == null,
                particle != null && particle.getType().getOverrideLimiter(), config.respectVanillaParticleSetting(),
                switch (client.options.particles().get()) {
                    case ALL -> 1.0D;
                    case DECREASED -> 0.6D;
                    case MINIMAL -> 0.2D;
                });
        int amount = BUDGET.attempts(targetRate);
        if (particle == null && BUDGET.availableThisTick(plume) <= 0) return;
        if (amount <= 0) return;
        TextureAtlasSprite sprite = particle == null ? localSprite(client, plume) : null;
        var snapshot = CaveDustParticleContext.player(level);
        for (int i = 0; i < amount; i++) {
            if (particle == null && BUDGET.availableThisTick(plume) <= 0) break;
            spawn(client, player, width, particle, plume, sprite, motion, snapshot,
                    (i + RANDOM.nextDouble()) / amount);
        }
    }

    private static boolean shouldSpawnDust(ClientLevel level, LocalPlayer player, CaveDustConfig config) {
        if (!config.enabled() || player.isUnderWater() || level.dimensionType().hasFixedTime()) return false;
        BlockPos position = player.blockPosition();
        if (!CaveDustParticleContext.loaded(level, position.getX(), position.getY(), position.getZ())) return false;
        if (!config.superflatEnabled()
                && level.getLevelData().getHorizonHeight(level) == level.getMinBuildHeight()) return false;
        if (level.canSeeSky(position)) return false;
        if (config.seaLevelCheck() && position.getY() + 2 >= level.getSeaLevel()) return false;
        return !level.getBiome(position).is(Biomes.LUSH_CAVES);
    }

    private static void spawn(Minecraft client, LocalPlayer player, double width, ParticleOptions particle,
                              boolean plume, TextureAtlasSprite sprite, DustMotion.Frame motion,
                              CaveDustParticleContext.PlayerSnapshot snapshot, double pathFraction) {
        ClientLevel level = client.level;
        double radialRoll = RANDOM.nextDouble();
        double verticalShare = DustMath.verticalSpawnShare(width);
        boolean vertical = radialRoll < verticalShare;
        double radius = DustMath.spawnRadius(width, radialRoll, verticalShare);
        double horizontalRadius = radius * DustMath.spawnHorizontalScale(width, vertical);
        double verticalRadius = radius * DustMath.spawnVerticalScale(width, vertical);
        double cosPolar = 2.0D * RANDOM.nextDouble() - 1.0D;
        double sinPolar = Math.sqrt(Math.max(0, 1.0D - cosPolar * cosPolar));
        double azimuth = Math.PI * 2.0D * RANDOM.nextDouble();
        double x = player.getX() + motion.offsetX() - motion.stepX() * pathFraction
                + horizontalRadius * sinPolar * Math.cos(azimuth);
        double y = player.getY() + SPAWN_CENTER_HEIGHT - motion.stepY() * pathFraction
                + verticalRadius * sinPolar * Math.sin(azimuth);
        double z = player.getZ() + motion.offsetZ() - motion.stepZ() * pathFraction + horizontalRadius * cosPolar;
        double eyeDistanceSquared = DustMath.square(x - snapshot.eyeX()) + DustMath.square(y - snapshot.eyeY())
                + DustMath.square(z - snapshot.eyeZ());
        if (eyeDistanceSquared < DustMath.square(DustMath.minSpawnDistance(width))
                || eyeDistanceSquared > DustMath.square(DustMath.maxDistance(width))) return;
        BlockPos position = SPAWN_POSITION.set((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        if (!CaveDustParticleContext.loaded(level, position.getX(), position.getY(), position.getZ())) return;
        var state = level.getBlockState(position);
        if (CaveDustParticleContext.occupiedAt(level, position, state, x, y, z)) return;
        if (particle != null) {
            level.addParticle(particle, x, y, z, 0.0D, 0.0D, 0.0D);
            return;
        }
        DustSpawnBudget.Ticket ticket = BUDGET.spawned(plume);
        if (ticket == null) return;
        try {
            client.particleEngine.add(plume
                    ? new CaveDustPlumeParticle(level, x, y, z, sprite, width, ticket)
                    : new CaveDustMoteParticle(level, x, y, z, sprite, width, ticket));
        } catch (RuntimeException | Error failure) {
            ticket.release();
            throw failure;
        }
    }

    private static TextureAtlasSprite localSprite(Minecraft client, boolean plume) {
        TextureAtlas atlas = (TextureAtlas) client.getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        return atlas.getSprite(plume ? PLUME_SPRITE : MOTE_SPRITE);
    }
}
