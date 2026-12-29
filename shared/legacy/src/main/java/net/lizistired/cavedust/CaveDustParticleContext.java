// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.lizistired.cavedust.shared.DustEnvironmentCache;
import net.lizistired.cavedust.shared.DustMotion;
import net.lizistired.cavedust.shared.DustOccupancy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

/** Worker-visible immutable snapshots; only the client thread reads the world. */
final class CaveDustParticleContext {
    private static final PlayerSnapshot NO_PLAYER = new PlayerSnapshot(false, false,
            0, 0, 0, 0, 0, 0, DustMotion.Frame.ZERO);
    private static volatile Session active;

    private CaveDustParticleContext() {}

    private static final class Session {
        final ClientLevel level;
        final LocalPlayer player;
        final Object token = new Object();
        final DustEnvironmentCache cache;
        final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        final Long2DoubleOpenHashMap heatMemo = new Long2DoubleOpenHashMap();
        volatile PlayerSnapshot snapshot = NO_PLAYER;

        Session(ClientLevel level, LocalPlayer player) {
            this.level = level;
            this.player = player;
            cache = new DustEnvironmentCache(level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
            heatMemo.defaultReturnValue(Double.NaN);
        }
    }

    record PlayerSnapshot(boolean available, boolean enabled, double x, double y, double z,
                          double eyeX, double eyeY, double eyeZ, DustMotion.Frame motion) {}

    static void update(Minecraft client, DustMotion.Frame motion, boolean enabled) {
        ClientLevel level = client.level;
        LocalPlayer player = client.player;
        if (level == null || player == null) {
            clear();
            return;
        }
        Session session = active;
        if (session == null || session.level != level || session.player != player) {
            session = new Session(level, player);
            active = session;
        }
        var camera = client.gameRenderer.getMainCamera();
        Vec3 eye = camera.isInitialized() ? camera.getPosition() : player.getEyePosition();
        session.snapshot = new PlayerSnapshot(true, enabled, player.getX(), player.getY(), player.getZ(),
                eye.x, eye.y, eye.z, motion);
        Session current = session;
        current.heatMemo.clear();
        current.cache.tick((x, y, z) -> sampleEnvironment(current, x, y, z));
    }

    static void clear() { active = null; }

    static Object token(ClientLevel level) {
        Session session = active;
        return session != null && session.level == level ? session.token : null;
    }

    static PlayerSnapshot player(ClientLevel level, Object token) {
        Session session = active;
        return session != null && session.level == level && session.token == token ? session.snapshot : NO_PLAYER;
    }

    static PlayerSnapshot player(ClientLevel level) {
        Session session = active;
        return session != null && session.level == level ? session.snapshot : NO_PLAYER;
    }

    static DustEnvironmentCache.Sample environmentAt(ClientLevel level, Object token, double x, double y, double z) {
        Session session = active;
        if (session == null || session.level != level || session.token != token) return DustEnvironmentCache.BLOCKED;
        return session.cache.get((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    static boolean loaded(ClientLevel level, int x, int y, int z) {
        return y >= level.getMinBuildHeight() && y < level.getMaxBuildHeight()
                && level.getChunkSource().hasChunk(x >> 4, z >> 4);
    }

    private static DustEnvironmentCache.Sample sampleEnvironment(Session session, int x, int y, int z) {
        ClientLevel level = session.level;
        if (!loaded(level, x, y, z)) return DustEnvironmentCache.BLOCKED;
        BlockPos.MutableBlockPos cursor = session.cursor;
        cursor.set(x, y, z);
        BlockState state = level.getBlockState(cursor);
        DustOccupancy occupancy = occupancy(level, cursor, state);
        if (occupancy.isFull()) return DustEnvironmentCache.BLOCKED;
        boolean seesSky = level.canSeeSky(cursor);
        double centerHeat = heatOfState(state);
        session.heatMemo.put(BlockPos.asLong(x, y, z), centerHeat);
        double heat = centerHeat
                + heatAt(session, x, y+1, z) * 0.5D
                + heatAt(session, x, y-1, z) * 0.5D
                + heatAt(session, x, y, z-1) * 0.5D
                + heatAt(session, x, y, z+1) * 0.5D
                + heatAt(session, x+1, y, z) * 0.5D
                + heatAt(session, x-1, y, z) * 0.5D;
        return new DustEnvironmentCache.Sample(true, seesSky, heat, occupancy);
    }

    private static double heatAt(Session session, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        double cached = session.heatMemo.get(key);
        if (!Double.isNaN(cached)) return cached;
        ClientLevel level = session.level;
        if (!loaded(level, x, y, z)) {
            session.heatMemo.put(key, 0);
            return 0;
        }
        session.cursor.set(x, y, z);
        double heat = heatOfState(level.getBlockState(session.cursor));
        session.heatMemo.put(key, heat);
        return heat;
    }

    /**
     * World queries only on the client thread. Air/full cubes need no new
     * geometry; partial collision and fluid volumes are copied as immutable boxes.
     */
    static DustOccupancy occupancy(BlockGetter level, BlockPos position, BlockState state) {
        var fluid = state.getFluidState();
        if (state.isAir() && fluid.isEmpty()) return DustOccupancy.EMPTY;
        var collision = state.getCollisionShape(level, position);
        if (collision == Shapes.block()) return DustOccupancy.FULL;
        var fluidShape = fluid.isEmpty() ? Shapes.empty() : fluid.getShape(level, position);
        if (fluidShape == Shapes.block()) return DustOccupancy.FULL;
        if (collision.isEmpty() && fluidShape.isEmpty()) return DustOccupancy.EMPTY;
        DustOccupancy.Builder builder = new DustOccupancy.Builder();
        if (!collision.isEmpty()) collision.forAllBoxes(builder::add);
        if (!fluidShape.isEmpty()) fluidShape.forAllBoxes(builder::add);
        return builder.build();
    }

    static boolean occupiedAt(BlockGetter level, BlockPos position, BlockState state,
                              double x, double y, double z) {
        return occupancy(level, position, state).containsAt(x, y, z);
    }

    static double heatOfState(BlockState state) {
        if (state.is(Blocks.LAVA)) return 0.4D;
        if (state.is(Blocks.MAGMA_BLOCK)) return 0.2D;
        if (state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)) {
            return state.getValue(BlockStateProperties.LIT)
                    ? (state.is(Blocks.SOUL_CAMPFIRE) ? 0.2D : 0.25D) : 0.0D;
        }
        if (state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH)) return 0.1D;
        return 0.0D;
    }
}
