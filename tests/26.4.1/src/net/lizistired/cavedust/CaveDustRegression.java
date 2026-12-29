// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.TimeUnit;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class CaveDustRegression {
    private static void verify(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        Path directory = Files.createTempDirectory("cave-dust-regression-");
        Path config = directory.resolve("cavedust.json");
        var settings = CaveDustConfig.load(config);
        verify(settings.particleMultiplier() == 14, "Default mote density changed");
        String initial = Files.readString(config);
        FileTime sentinel = FileTime.from(12345L, TimeUnit.SECONDS);
        Files.setLastModifiedTime(config, sentinel);
        settings.reload();
        verify(Files.getLastModifiedTime(config).equals(sentinel), "Unchanged valid config rewritten");
        verify(Files.readString(config).equals(initial), "Unchanged valid config content changed");

        String malformed = "{\"width\":\"bad\",\"caveDustEnabled\":false,\"particleMultiplier\":73}";
        Files.writeString(config, malformed);
        settings.reload();
        verify(settings.width() == 10, "Invalid width not replaced in memory");
        verify(!settings.enabled() && settings.particleMultiplier() == 73, "Valid fields discarded after invalid width");
        verify(Files.readString(config).equals(malformed), "Invalid original overwritten during reload");
        settings.setWidth(12);
        settings.saveIfDirty();
        try (var files = Files.list(directory)) {
            var backups = files.filter(p -> p.getFileName().toString().endsWith(".bak")).toList();
            verify(backups.size() == 1, "Repair must retain one original backup");
            verify(Files.readString(backups.getFirst()).equals(malformed), "Repair backup differs from original");
        }
        settings.reload();
        verify(settings.width() == 12 && !settings.enabled() && settings.particleMultiplier() == 73,
                "Repaired settings did not persist");

        Files.writeString(config, "{");
        settings.reload();
        verify(Files.readString(config).equals("{"), "Unparseable original overwritten");

        verify(CaveDustPlumeParticle.opacity(5, 10, 1, 60) > 0, "Default-range plume invisible");
        verify(CaveDustPlumeParticle.opacity(0.75, 1, 1, 60) > 0, "Small-radius plume invisible");
        verify(CaveDustPlumeParticle.opacity(0, 10, 1, 60) == 0, "Plume should fade close to eyes");
        verify(CaveDustPlumeParticle.opacity(5, 10, 60, 60) == 0, "Plume should fade by end of lifetime");
        verify(CaveDustPlumeParticle.opacity(5, 10, 1, 60)
                > CaveDustPlumeParticle.opacity(5, 10, 40, 60), "Plume did not fade over lifetime");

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

        System.out.println("PASS: config preservation/defaults/backup, plume opacity, actual block-state heat");
    }
}
