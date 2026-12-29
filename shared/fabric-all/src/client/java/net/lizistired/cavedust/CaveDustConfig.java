// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import java.nio.file.Path;
import net.lizistired.cavedust.shared.DustConfigStore;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Only the Minecraft registry adapter belongs in this target. */
final class CaveDustConfig extends DustConfigStore<ParticleOptions> {
    private CaveDustConfig(Path path) {
        super(path, BuiltInRegistries.PARTICLE_TYPE.keySet().stream().map(Identifier::toString).toList(),
                CaveDustConfig::resolve);
    }

    static CaveDustConfig load(Path path) {
        CaveDustConfig config = new CaveDustConfig(path);
        config.reload();
        return config;
    }

    private static ParticleOptions resolve(String id) {
        ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.getValue(Identifier.parse(id));
        return type instanceof ParticleOptions options ? options : null;
    }
}
