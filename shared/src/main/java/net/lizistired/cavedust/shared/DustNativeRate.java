// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

/** Limits only native particle requests originating from Cave Dust itself. */
public final class DustNativeRate {
    private DustNativeRate() {}

    public static double maxRate(String id, boolean overrideLimiter) {
        return switch (id) {
            // The explosion emitter creates 6 child particles on each of 8 ticks.
            case "minecraft:explosion_emitter", "minecraft:gust_emitter_large",
                    "minecraft:elder_guardian" -> 1.0;
            case "minecraft:gust_emitter_small" -> 2.0;
            // Override-limiter types bypass the normal client particle quality gate.
            default -> overrideLimiter ? 24.0 : 100.0;
        };
    }

    public static double adjusted(double requestedRate, String id, boolean local,
                                  boolean overrideLimiter, boolean respectVanillaSetting,
                                  double qualityFactor) {
        double rate = Math.max(0.0, Math.min(requestedRate,
                local ? 100.0 : maxRate(id, overrideLimiter)));
        // Ordinary vanilla types are already filtered by ClientLevel.addParticle.
        // Our direct native objects and override-limiter types are not.
        if (respectVanillaSetting && (local || overrideLimiter)) {
            rate *= DustMath.clamp01(qualityFactor);
        }
        return rate;
    }
}
