// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import net.lizistired.cavedust.shared.DustConfigStore;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;

import java.nio.file.Path;

/** The registry API is loader-specific; all storage and validation are shared. */
final class CaveDustConfig extends DustConfigStore<ParticleOptions> {
    private CaveDustConfig(Path path) {
        super(path, BuiltInRegistries.PARTICLE_TYPE.keySet().stream().map(ResourceLocation::toString).toList(), CaveDustConfig::resolve);
    }

    static CaveDustConfig load(Path path) {
        CaveDustConfig config = new CaveDustConfig(path);
        config.reload();
        return config;
    }

    private static ParticleOptions resolve(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        ParticleType<?> type = location == null ? null : BuiltInRegistries.PARTICLE_TYPE.get(location);
        return type instanceof ParticleOptions options ? options : null;
    }
}
