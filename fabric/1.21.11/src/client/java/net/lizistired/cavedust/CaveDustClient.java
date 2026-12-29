// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.lizistired.cavedust.shared.DustMath;
import net.lizistired.cavedust.shared.DustMotion;
import net.lizistired.cavedust.shared.DustNativeRate;
import net.lizistired.cavedust.shared.DustSpawnBudget;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import java.nio.file.Path;
import java.util.Random;

/** Client-only native particle spawning. */
public final class CaveDustClient implements ClientModInitializer {
    public static final String MOD_ID = CaveDustMod.MOD_ID;
    private static final Random RANDOM = new Random();
    private static final double SPAWN_CENTER_HEIGHT = 1.4D;
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(id("spook"));
    private static final KeyMapping TOGGLE_KEY = KeyBindingHelper.registerKeyBinding(
            new KeyMapping("key.cavedust.toggle", InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ADD, CATEGORY));
    private static final KeyMapping RELOAD_KEY = KeyBindingHelper.registerKeyBinding(
            new KeyMapping("key.cavedust.reload", InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER, CATEGORY));

    private static CaveDustConfig config;
    private CaveDustParticleContext.Session lastSession;
    private DustSpawnBudget budget = new DustSpawnBudget();
    private final BlockPos.MutableBlockPos spawnPosition = new BlockPos.MutableBlockPos();

    @Override
    public void onInitializeClient() {
        Path configFile = FabricLoader.getInstance().getConfigDir().resolve("cavedust.json");
        config = CaveDustConfig.load(configFile);
        // Vanilla tickEntities already moved the player; ParticleEngine.tick is next.
        ClientTickEvents.END_WORLD_TICK.register(this::beforeParticles);
        ClientTickEvents.END_CLIENT_TICK.register(this::createCaveDust);
    }

    private void beforeParticles(ClientLevel level) {
        Minecraft client = Minecraft.getInstance();
        if (client.level != level || client.isPaused() || !level.tickRateManager().runsNormally()) return;
        CaveDustParticleContext.Session session = CaveDustParticleContext.update(client, config);
        if (session != lastSession) {
            budget.reset();
            budget = new DustSpawnBudget();
            lastSession = session;
        }
        budget.tick();
    }

    private void createCaveDust(Minecraft client) {
        if (client.player == null || client.level == null) {
            budget.reset();
            lastSession = null;
            CaveDustParticleContext.clear();
            return;
        }
        LocalPlayer player = client.player;
        if (TOGGLE_KEY.consumeClick()) {
            boolean enabled = config.toggleEnabled();
            config.saveIfDirty();
            player.displayClientMessage(Component.translatable("debug.cavedust.toggle." + enabled), true);
        }
        if (RELOAD_KEY.consumeClick()) {
            boolean loaded = config.reload();
            player.displayClientMessage(Component.translatable(loaded ? "debug.cavedust.reload" : "debug.cavedust.reload.failed"), true);
        }
        CaveDustParticleContext.Session session = CaveDustParticleContext.session();
        if (session == null || session.level != client.level || session.owner != player) return;
        if (!shouldSpawnDust(client, player)) {
            budget.resetRate();
            return;
        }

        ParticleOptions particle = config.particle();
        boolean plume = CaveDustConfig.PLUME_PARTICLE_ID.equals(config.particleName());
        double targetRate = DustMath.depthFactor(player.getY(), config.lowerLimit(), config.upperLimit())
                * config.particleMultiplier();
        targetRate = DustNativeRate.adjusted(targetRate, config.particleName(), particle == null,
                particle != null && particle.getType().getOverrideLimiter(), config.respectVanillaParticleSetting(),
                switch (client.options.particles().get()) {
                    case ALL -> 1.0D;
                    case DECREASED -> 0.6D;
                    case MINIMAL -> 0.2D;
                });
        int amount = budget.attempts(targetRate);
        if (particle == null && budget.availableThisTick(plume) <= 0) return;
        if (amount <= 0) return;

        // A single real atlas sprite lookup per batch; native particles own the sprite.
        TextureAtlasSprite sprite = particle == null ? localSprite(client, plume) : null;
        CaveDustParticleContext.PlayerSnapshot snapshot = session.player();
        for (int i = 0; i < amount; i++) {
            if (particle == null && budget.availableThisTick(plume) <= 0) break;
            spawnMote(client, session, snapshot, particle, sprite, plume);
        }
    }

    private boolean shouldSpawnDust(Minecraft client, LocalPlayer player) {
        if (!config.enabled() || client.isPaused() || !client.level.tickRateManager().runsNormally() || player.isUnderWater()) {
            return false;
        }
        if (client.level.dimensionType().hasFixedTime()) return false;
        BlockPos position = player.blockPosition();
        if (!client.level.hasChunk(position.getX() >> 4, position.getZ() >> 4)) return false;
        // Preserve the 1.21.11 flat-world check.
        if (!config.superflatEnabled()
                && client.level.getLevelData().getHorizonHeight(client.level) == client.level.getMinY()) return false;
        if (client.level.canSeeSky(position)) return false;
        if (config.seaLevelCheck() && position.getY() + 2 >= client.level.getSeaLevel()) return false;
        return !client.level.getBiome(position).is(net.minecraft.world.level.biome.Biomes.LUSH_CAVES);
    }

    private void spawnMote(Minecraft client, CaveDustParticleContext.Session session,
                           CaveDustParticleContext.PlayerSnapshot player, ParticleOptions particle,
                           TextureAtlasSprite sprite, boolean plume) {
        int width = config.width();
        double radialRoll = RANDOM.nextDouble();
        double verticalShare = DustMath.verticalSpawnShare(width);
        boolean vertical = radialRoll < verticalShare;
        double radius = DustMath.spawnRadius(width, radialRoll, verticalShare);
        double horizontalRadius = radius * DustMath.spawnHorizontalScale(width, vertical);
        double verticalRadius = radius * DustMath.spawnVerticalScale(width, vertical);
        double cosPolar = 2.0D * RANDOM.nextDouble() - 1.0D;
        double sinPolar = Math.sqrt(Math.max(0.0D, 1.0D - cosPolar * cosPolar));
        double azimuth = Math.PI * 2.0D * RANDOM.nextDouble();
        DustMotion.Frame motion = player.motion();
        double pathFraction = RANDOM.nextDouble();
        double x = player.x() + motion.offsetX() - motion.stepX() * pathFraction + horizontalRadius * sinPolar * Math.cos(azimuth);
        double y = player.y() + SPAWN_CENTER_HEIGHT - motion.stepY() * pathFraction
                + verticalRadius * sinPolar * Math.sin(azimuth);
        double z = player.z() + motion.offsetZ() - motion.stepZ() * pathFraction + horizontalRadius * cosPolar;

        double cameraDistanceSquared = DustMath.square(x - player.eyeX()) + DustMath.square(y - player.eyeY())
                + DustMath.square(z - player.eyeZ());
        if (cameraDistanceSquared < DustMath.square(DustMath.minSpawnDistance(width))
                || cameraDistanceSquared > DustMath.square(DustMath.maxDistance(width))) return;

        spawnPosition.set((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        if (client.level.isOutsideBuildHeight(spawnPosition) ||
                !client.level.hasChunk(spawnPosition.getX() >> 4, spawnPosition.getZ() >> 4)) return;
        var state = client.level.getBlockState(spawnPosition);
        if (CaveDustParticleContext.occupiedAt(client.level, spawnPosition, state, x, y, z)) return;

        if (particle != null) {
            client.level.addParticle(particle, x, y, z, 0.0D, 0.0D, 0.0D);
        } else {
            DustSpawnBudget.Ticket ticket = budget.spawned(plume);
            if (ticket == null) return;
            try {
                client.particleEngine.add(plume
                        ? new CaveDustPlumeParticle(session, x, y, z, sprite, width, ticket)
                        : new CaveDustMoteParticle(session, x, y, z, sprite, width, ticket));
            } catch (RuntimeException | Error failure) {
                ticket.release();
                throw failure;
            }
        }
    }

    private static TextureAtlasSprite localSprite(Minecraft client, boolean plume) {
        String spriteName = plume ? "big_smoke_0" : "generic_0";
        return client.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES)
                .getSprite(Identifier.fromNamespaceAndPath("minecraft", spriteName));
    }

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath(MOD_ID, path); }
    static CaveDustConfig config() { return config; }
}
