// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.TimeUnit;
import net.lizistired.cavedust.shared.DustConfigStore;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

public final class CaveDustRegistryRegression {
    private static void verify(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var level = EmptyBlockGetter.INSTANCE;
        var pos = BlockPos.ZERO;
        var lowerSlab = Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
        var upperSlab = lowerSlab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP);
        verify(CaveDustParticleContext.occupiedAt(level, pos, lowerSlab, .5, .25, .5), "Lower slab solid half");
        verify(!CaveDustParticleContext.occupiedAt(level, pos, lowerSlab, .5, .75, .5), "Lower slab free half");
        verify(!CaveDustParticleContext.occupiedAt(level, pos, upperSlab, .5, .25, .5), "Upper slab free half");
        verify(CaveDustParticleContext.occupiedAt(level, pos, upperSlab, .5, .75, .5), "Upper slab solid half");
        verify(CaveDustParticleContext.occupiedAt(level, pos, Blocks.STONE.defaultBlockState(), .5, .75, .5), "Stone full cube");
        verify(CaveDustParticleContext.occupiedAt(level, pos, Blocks.WATER.defaultBlockState(), .5, .25, .5), "Water volume");
        verify(!CaveDustParticleContext.occupiedAt(level, pos, Blocks.AIR.defaultBlockState(), .5, .25, .5), "Air empty");
        verify(!CaveDustParticleContext.occupiedAt(level, pos, Blocks.TORCH.defaultBlockState(), .5, .25, .5), "Torch collision empty");


        var campfire = Blocks.CAMPFIRE.defaultBlockState();
        var soulCampfire = Blocks.SOUL_CAMPFIRE.defaultBlockState();
        verify(CaveDustParticleContext.heatOfState(campfire.setValue(BlockStateProperties.LIT, false)) == 0,
                "Cold campfire emits heat");
        verify(CaveDustParticleContext.heatOfState(campfire.setValue(BlockStateProperties.LIT, true)) == 0.25D,
                "Lit campfire no longer emits heat");
        verify(CaveDustParticleContext.heatOfState(soulCampfire.setValue(BlockStateProperties.LIT, false)) == 0,
                "Cold soul campfire emits heat");
        verify(CaveDustParticleContext.heatOfState(soulCampfire.setValue(BlockStateProperties.LIT, true)) == 0.2D,
                "Lit soul campfire no longer emits heat");
        verify(CaveDustParticleContext.heatOfState(Blocks.LAVA.defaultBlockState()) == 0.4D, "Lava heat");
        verify(CaveDustParticleContext.heatOfState(Blocks.MAGMA_BLOCK.defaultBlockState()) == 0.2D, "Magma heat");
        verify(CaveDustParticleContext.heatOfState(Blocks.AIR.defaultBlockState()) == 0.0D, "Air heat");

        Path directory = Files.createTempDirectory("cave-dust-registry-regression-");
        try {
            Path path = directory.resolve("cavedust.json");
            String valid = "{\"particleMultiplier\":14,\"newId\":\"minecraft:ash\"}";
            Files.writeString(path, valid);
            FileTime sentinel = FileTime.from(12345L, TimeUnit.SECONDS);
            Files.setLastModifiedTime(path, sentinel);
            CaveDustConfig settings = CaveDustConfig.load(path);
            verify(settings.particle() != null, "Actual registry did not resolve simple particle");
            verify(settings.particleName().equals("minecraft:ash"), "Configured vanilla particle changed");
            verify(settings.respectVanillaParticleSetting(), "Missing quality setting should default true");
            verify(Files.getLastModifiedTime(path).equals(sentinel), "Unchanged valid config rewritten");
            verify(Files.readString(path).equals(valid), "Unchanged valid config content changed");

            String parameterized = "{\"newId\":\"minecraft:block\"}";
            Files.writeString(path, parameterized);
            settings.reload();
            verify(settings.particle() == null && settings.particleName().equals(DustConfigStore.MOTE_PARTICLE_ID),
                    "Actual parameterized particle must fall back locally");
            verify(Files.readString(path).equals(parameterized), "Invalid particle selection overwritten on reload");

            String optOut = "{\"newId\":\"cavedust:cave_dust_plume\",\"respectVanillaParticleSetting\":false}";
            Files.writeString(path, optOut);
            settings.reload();
            verify(settings.particle() == null && settings.particleName().equals(DustConfigStore.PLUME_PARTICLE_ID),
                    "Local plume adapter did not preserve original identifier");
            verify(!settings.respectVanillaParticleSetting(), "Explicit particle quality opt-out lost");
        } finally {
            try (var files = Files.list(directory)) {
                for (Path child : files.toList()) Files.deleteIfExists(child);
            }
            Files.deleteIfExists(directory);
        }
        System.out.println("PASS: actual Minecraft registry, local variants, vanilla setting migration, file preservation, block-state heat");
    }
}
