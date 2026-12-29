// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustConfigStore;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;

import java.nio.file.Path;

/** The registry API is loader-specific; all storage and validation are shared. */
final class CaveDustConfig extends DustConfigStore<ParticleOptions> {
    private CaveDustConfig(Path path) {
        super(path, ForgeRegistries.PARTICLE_TYPES.getKeys().stream().map(ResourceLocation::toString).toList(), CaveDustConfig::resolve);
    }

    static CaveDustConfig load(Path path) {
        CaveDustConfig config = new CaveDustConfig(path);
        config.reload();
        return config;
    }

    private static ParticleOptions resolve(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        ParticleType<?> type = location == null ? null : ForgeRegistries.PARTICLE_TYPES.getValue(location);
        return type instanceof ParticleOptions options ? options : null;
    }
}
