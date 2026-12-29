// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustMath;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

/** Runs against actual mapped legacy Minecraft block properties, not mocks. */
public final class CaveDustLegacyRegression {
    private static void verify(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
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
                "Extinguished campfire emits heat");
        verify(CaveDustParticleContext.heatOfState(campfire.setValue(BlockStateProperties.LIT, true)) == 0.25D,
                "Lit campfire no longer emits heat");
        verify(CaveDustParticleContext.heatOfState(soulCampfire.setValue(BlockStateProperties.LIT, false)) == 0,
                "Extinguished soul campfire emits heat");
        verify(CaveDustParticleContext.heatOfState(soulCampfire.setValue(BlockStateProperties.LIT, true)) == 0.2D,
                "Lit soul campfire no longer emits heat");
        verify(DustMath.opacity(true, 5, 10, 10, DustMath.PLUME_LIFETIME, 1) > 0,
                "Native plume remains invisible");
        System.out.println("PASS: real legacy block states and shared native fade math");
    }
}
