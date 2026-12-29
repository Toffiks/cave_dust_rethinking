// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import com.mojang.blaze3d.platform.InputConstants;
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
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.Random;

/** Client-side Cave Dust Rethinking for NeoForge 26.2. */
@Mod(value = CaveDustMod.MOD_ID, dist = Dist.CLIENT)
public final class CaveDustNeoForgeClient {
    public static final String MOD_ID = CaveDustMod.MOD_ID;
    private static final Random RANDOM = new Random();
    private static final double SPAWN_CENTER_HEIGHT = 1.4D;
    private static final KeyMapping.Category CATEGORY = new KeyMapping.Category(id("spook"));
    private static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.cavedust.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_ADD, CATEGORY);
    private static final KeyMapping RELOAD_KEY = new KeyMapping(
            "key.cavedust.reload", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_ENTER, CATEGORY);

    private static CaveDustConfig config;
    private CaveDustParticleContext.Session lastSession;
    private DustSpawnBudget budget = new DustSpawnBudget();
    private final BlockPos.MutableBlockPos spawnPosition = new BlockPos.MutableBlockPos();

    public CaveDustNeoForgeClient(IEventBus modEventBus, ModContainer container) {
        modEventBus.addListener(this::onClientSetup);
        modEventBus.addListener(this::registerKeyMappings);
        // Vanilla tickEntities already moved the player; ParticleEngine.tick is next.
        NeoForge.EVENT_BUS.addListener(this::beforeParticles);
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (ignored, parent) -> new CaveDustConfigScreen(parent, config));
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        // Snapshot the registry only after all mods have registered their particle types.
        event.enqueueWork(() -> {
            Path configFile = FMLPaths.CONFIGDIR.get().resolve("cavedust.json");
            config = CaveDustConfig.load(configFile);
        });
    }

    private void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.registerCategory(CATEGORY);
        event.register(TOGGLE_KEY);
        event.register(RELOAD_KEY);
    }

    private void onClientTick(ClientTickEvent.Post event) {
        if (config != null) createCaveDust(Minecraft.getInstance());
    }

    private void beforeParticles(LevelTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (config == null || !(event.getLevel() instanceof ClientLevel level) || client.level != level
                || client.isPaused() || !level.tickRateManager().runsNormally()) return;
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
            player.sendOverlayMessage(Component.translatable("debug.cavedust.toggle." + enabled));
        }
        if (RELOAD_KEY.consumeClick()) {
            boolean loaded = config.reload();
            player.sendOverlayMessage(Component.translatable(loaded
                    ? "debug.cavedust.reload" : "debug.cavedust.reload.failed"));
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
        TextureAtlasSprite sprite = particle == null ? localSprite(client, plume) : null;
        int width = config.width();
        double verticalShare = DustMath.verticalSpawnShare(width);
        double minimumDistanceSquared = DustMath.square(DustMath.minSpawnDistance(width));
        double maximumDistanceSquared = DustMath.square(DustMath.maxDistance(width));
        var snapshot = session.player();
        DustMotion.Frame frame = snapshot.motion();
        for (int i = 0; i < amount; i++) {
            if (particle == null && budget.availableThisTick(plume) <= 0) break;
            spawnMote(client, snapshot, frame, particle, sprite, plume, session, width, verticalShare,
                    minimumDistanceSquared, maximumDistanceSquared, spawnPosition);
        }
    }

    private boolean shouldSpawnDust(Minecraft client, LocalPlayer player) {
        if (!config.enabled() || client.isPaused() || !client.level.tickRateManager().runsNormally()
                || player.isUnderWater()) return false;
        ClientLevel level = client.level;
        if (level.dimensionType().hasFixedTime()) return false;
        BlockPos position = player.blockPosition();
        if (!CaveDustParticleContext.loaded(level, position.getX(), position.getY(), position.getZ())) return false;
        if (!config.superflatEnabled() && level.getLevelData().getHorizonHeight(level) == level.getMinY()) return false;
        if (level.canSeeSky(position)) return false;
        if (config.seaLevelCheck() && position.getY() + 2 >= level.getSeaLevel()) return false;
        return !level.getBiome(position).is(Biomes.LUSH_CAVES);
    }

    private void spawnMote(Minecraft client, CaveDustParticleContext.PlayerSnapshot player,
                           DustMotion.Frame frame, ParticleOptions particle, TextureAtlasSprite sprite,
                           boolean plume, CaveDustParticleContext.Session session, int width, double verticalShare,
                           double minDistanceSquared, double maxDistanceSquared, BlockPos.MutableBlockPos cursor) {
        // Preserve the familiar side cloud, with a second tall profile for upper/lower coverage.
        double radialRoll = RANDOM.nextDouble();
        boolean vertical = radialRoll < verticalShare;
        double radius = DustMath.spawnRadius(width, radialRoll, verticalShare);
        double horizontalRadius = radius * DustMath.spawnHorizontalScale(width, vertical);
        double verticalRadius = radius * DustMath.spawnVerticalScale(width, vertical);
        double cosPolar = 2.0D * RANDOM.nextDouble() - 1.0D;
        double sinPolar = Math.sqrt(Math.max(0.0D, 1.0D - cosPolar * cosPolar));
        double azimuth = Math.PI * 2.0D * RANDOM.nextDouble();
        double pathFraction = RANDOM.nextDouble();
        double x = player.x() + frame.offsetX() - frame.stepX() * pathFraction + horizontalRadius * sinPolar * Math.cos(azimuth);
        double y = player.y() + SPAWN_CENTER_HEIGHT - frame.stepY() * pathFraction
                + verticalRadius * sinPolar * Math.sin(azimuth);
        double z = player.z() + frame.offsetZ() - frame.stepZ() * pathFraction + horizontalRadius * cosPolar;
        double distanceSquared = DustMath.square(x - player.eyeX()) + DustMath.square(y - player.eyeY())
                + DustMath.square(z - player.eyeZ());
        if (distanceSquared < minDistanceSquared || distanceSquared >= maxDistanceSquared) return;
        int blockX = Mth.floor(x), blockY = Mth.floor(y), blockZ = Mth.floor(z);
        ClientLevel level = client.level;
        if (!CaveDustParticleContext.loaded(level, blockX, blockY, blockZ)) return;
        cursor.set(blockX, blockY, blockZ);
        var state = level.getBlockState(cursor);
        if (CaveDustParticleContext.occupiedAt(level, cursor, state, x, y, z)) return;

        if (particle != null) {
            level.addParticle(particle, x, y, z, 0.0D, 0.0D, 0.0D);
            return;
        }
        DustSpawnBudget.Ticket ticket = budget.spawned(plume);
        if (ticket == null) return;
        try {
            var local = plume ? new CaveDustPlumeParticle(session, x, y, z, sprite, width, ticket)
                    : new CaveDustMoteParticle(session, x, y, z, sprite, width, ticket);
            client.particleEngine.add(local);
        } catch (RuntimeException | Error failure) {
            ticket.release();
            throw failure;
        }
    }

    private static TextureAtlasSprite localSprite(Minecraft client, boolean plume) {
        return client.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES)
                .getSprite(Identifier.fromNamespaceAndPath("minecraft", plume ? "big_smoke_0" : "generic_0"));
    }
    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath(MOD_ID, path); }
    static CaveDustConfig config() { return config; }
}
