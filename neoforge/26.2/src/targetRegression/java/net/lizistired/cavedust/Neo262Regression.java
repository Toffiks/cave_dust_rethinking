// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustConfigStore;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.nio.file.Files;
import java.nio.file.Path;

/** Standalone regression test using the real vanilla 26.2 registries and block states. */
public final class Neo262Regression {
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
        verify(CaveDustParticleContext.heatOfState(campfire.setValue(BlockStateProperties.LIT, false)) == 0.0, "Extinguished campfire emits heat");
        verify(CaveDustParticleContext.heatOfState(campfire.setValue(BlockStateProperties.LIT, true)) == 0.25, "Lit campfire heat lost");
        verify(CaveDustParticleContext.heatOfState(soulCampfire.setValue(BlockStateProperties.LIT, false)) == 0.0, "Extinguished soul campfire emits heat");
        verify(CaveDustParticleContext.heatOfState(soulCampfire.setValue(BlockStateProperties.LIT, true)) == 0.2, "Lit soul campfire heat lost");

        Path config = Files.createTempDirectory("cavedust-neoforge-26.2-regression").resolve("cavedust.json");
        var settings = CaveDustConfig.load(config);
        verify(settings.particleMultiplier() == 14 && settings.width() == 10, "Preserve default density and radius");
        verify(settings.respectVanillaParticleSetting(), "Honor Minecraft particle setting by default");
        String invalid = "{\"newId\":\"minecraft:block\",\"particleMultiplier\":37,\"respectVanillaParticleSetting\":false}";
        Files.writeString(config, invalid);
        settings.reload();
        verify(!settings.respectVanillaParticleSetting() && settings.particleMultiplier() == 37, "Preserve explicit false and valid values");
        verify(settings.particle() == null && settings.particleName().equals(DustConfigStore.MOTE_PARTICLE_ID), "Reject parameterized registry entry");
        verify(Files.readString(config).equals(invalid), "Keep original invalid configuration untouched");
        settings.setWidth(12);
        settings.saveIfDirty();
        settings.reload();
        verify(settings.width() == 12 && !settings.respectVanillaParticleSetting(), "Repair preserves explicit false");
        try (var files = Files.list(config.getParent())) {
            var backups = files.filter(p -> p.getFileName().toString().endsWith(".bak")).toList();
            verify(backups.size() == 1 && Files.readString(backups.getFirst()).equals(invalid), "Retain exact invalid configuration backup");
        }
        System.out.println("PASS: real Minecraft 26.2 collision and fluid checks, heat, registry-aware config/default/preservation");
    }
}
