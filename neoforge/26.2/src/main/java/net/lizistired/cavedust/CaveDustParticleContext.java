// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.lizistired.cavedust.shared.DustEnvironmentCache;
import net.lizistired.cavedust.shared.DustMotion;
import net.lizistired.cavedust.shared.DustOccupancy;
import net.minecraft.client.Camera;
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

/** Main-thread MC adapter; async particle workers only read snapshots and cached values. */
final class CaveDustParticleContext {
    private static final PlayerSnapshot NO_PLAYER =
            new PlayerSnapshot(false, false, 0, 0, 0, 0, 0, 0, DustMotion.Frame.ZERO);
    private static volatile Session active;

    private CaveDustParticleContext() {}

    static Session update(Minecraft client, CaveDustConfig config) {
        ClientLevel level = client.level;
        LocalPlayer player = client.player;
        if (level == null || player == null) {
            clear();
            return null;
        }
        Session session = active;
        if (session == null || session.level != level || session.owner != player) {
            session = new Session(level, player);
            active = session;
        }
        DustMotion.Frame frame = session.motion.update(player.getX(), player.getY(), player.getZ(), config.width());
        Camera camera = client.gameRenderer.mainCamera();
        Vec3 eye = camera.isInitialized() && camera.entity() == client.getCameraEntity()
                ? camera.position() : player.getEyePosition();
        session.snapshot = new PlayerSnapshot(true, config.enabled(), player.getX(), player.getY(),
                player.getZ(), eye.x, eye.y, eye.z, frame);

        session.heat.clear();
        session.environment.tick(session::sampleEnvironment);
        return session;
    }

    static void clear() { active = null; }
    static Session session() { return active; }
    static PlayerSnapshot player() {
        Session session = active;
        return session == null ? NO_PLAYER : session.snapshot;
    }

    record PlayerSnapshot(boolean available, boolean enabled, double x, double y, double z,
                          double eyeX, double eyeY, double eyeZ, DustMotion.Frame motion) {
        double movementX() { return motion.dx(); }
        double movementY() { return motion.dy(); }
        double movementZ() { return motion.dz(); }
    }

    static final class Session {
        final ClientLevel level;
        final LocalPlayer owner;
        final DustMotion motion = new DustMotion();
        final DustEnvironmentCache environment;
        final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        final Long2DoubleOpenHashMap heat = new Long2DoubleOpenHashMap();
        volatile PlayerSnapshot snapshot = NO_PLAYER;

        Session(ClientLevel level, LocalPlayer owner) {
            this.level = level;
            this.owner = owner;
            environment = new DustEnvironmentCache(level.getMinY(), level.getMaxY());
            heat.defaultReturnValue(Double.NaN);
        }

        PlayerSnapshot player() { return active == this ? snapshot : NO_PLAYER; }

        DustEnvironmentCache.Sample environmentAt(double x, double y, double z) {
            return active == this ? environment.get((int) Math.floor(x), (int) Math.floor(y),
                    (int) Math.floor(z)) : DustEnvironmentCache.BLOCKED;
        }

        private DustEnvironmentCache.Sample sampleEnvironment(int x, int y, int z) {
            cursor.set(x, y, z);
            if (!loaded(level, x, y, z)) {
                return DustEnvironmentCache.BLOCKED;
            }
            BlockState center = level.getBlockState(cursor);
            DustOccupancy occupancy = occupancy(level, cursor, center);
            if (occupancy.isFull()) return DustEnvironmentCache.BLOCKED;
            boolean seesSky = level.canSeeSky(cursor);
            double centerHeat = heatOfState(center);
            heat.put(BlockPos.asLong(x, y, z), centerHeat);
            double heatStrength = centerHeat
                    + heatValueAt(x, y + 1, z) * 0.5D
                    + heatValueAt(x, y - 1, z) * 0.5D
                    + heatValueAt(x, y, z - 1) * 0.5D
                    + heatValueAt(x, y, z + 1) * 0.5D
                    + heatValueAt(x + 1, y, z) * 0.5D
                    + heatValueAt(x - 1, y, z) * 0.5D;
            return new DustEnvironmentCache.Sample(true, seesSky, heatStrength, occupancy);
        }

        private double heatValueAt(int x, int y, int z) {
            if (!loaded(level, x, y, z)) return 0.0D;
            long key = BlockPos.asLong(x, y, z);
            double value = heat.get(key);
            if (!Double.isNaN(value)) return value;
            cursor.set(x, y, z);
            value = heatOfState(level.getBlockState(cursor));
            heat.put(key, value);
            return value;
        }
    }

    static boolean loaded(ClientLevel level, int x, int y, int z) {
        return level.isInsideBuildHeight(y) && level.hasChunk(x >> 4, z >> 4);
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
