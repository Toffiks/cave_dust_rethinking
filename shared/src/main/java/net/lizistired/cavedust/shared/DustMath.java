// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

/** Shared pure simulation/opacity rules. Distances are in blocks, ages in ticks. */
public final class DustMath {
    public static final int MOTE_LIFETIME = 200;
    public static final int PLUME_LIFETIME = 60;
    public static final int ENVIRONMENT_CHECK_INTERVAL = 5;
    public static final int ENVIRONMENT_RETRY_INTERVAL = 2;

    private DustMath() {}

    public static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    public static double smoothstep(double value) {
        double x = clamp01(value);
        return x * x * (3.0 - 2.0 * x);
    }

    public static double depthFactor(double y, double lower, double upper) {
        return upper > lower ? clamp01((upper - y) / (upper - lower)) : 0.0;
    }

    /** The old fixed 1–2 block lead now grows with actual speed. */
    public static double maxDistance(double radius) {
        return Math.min(64.0, Math.max(16.0, radius + 8.0));
    }

    /**
     * Preserve most of the familiar shallow cloud, while giving a quarter of
     * the attempts a tall profile in larger caverns. Small clouds were already
     * spherical; smoothly introduce the tall region over widths 3..7.
     */
    public static double verticalSpawnShare(double width) {
        return 0.25 * clamp01((width - 3.0) / 4.0);
    }

    /**
     * A single existing uniform radial roll selects the profile and, after
     * remapping its conditional interval, still samples the old sqrt(U) radius.
     * This preserves the attempt count and RNG draws; no extra point is created.
     */
    public static double spawnRadius(double width, double radialRoll, double verticalShare) {
        double unit = radialRoll < verticalShare
                ? radialRoll / verticalShare
                : (radialRoll - verticalShare) / (1.0 - verticalShare);
        return width * Math.sqrt(unit);
    }

    /** The tall profile is narrower horizontally, so more of its dust lies above/below. */
    public static double spawnHorizontalScale(double width, boolean vertical) {
        return vertical ? 1.0 - 0.4 * clamp01((width - 3.0) / 4.0) : 1.0;
    }

    /** Old profile keeps its three-block Y radius; tall profile uses the configured width. */
    public static double spawnVerticalScale(double width, boolean vertical) {
        return vertical ? 1.0 : Math.min(width, 3.0) / width;
    }

    public static double minSpawnDistance(double radius) {
        return Math.min(1.75, radius * 0.5);
    }

    /** Keep movement response local; no new renderer or frame-dependent simulation. */
    public static double wakeInfluence(double distanceSquared) {
        if (distanceSquared >= 9.0) return 0.0;
        return 0.1 * (1.0 - smoothstep(Math.sqrt(Math.max(0.0, distanceSquared)) / 3.0));
    }

    public static float environmentFade(float previous, boolean allowed) {
        return (float) clamp01(previous + (allowed ? 0.125 : -0.125));
    }

    /** Smooth common age envelope, preserving the original gradual lifetime decay. */
    public static float opacity(boolean plume, double eyeDistance, double radius,
                                int age, int lifetime, float environmentFade) {
        if (age <= 0 || age >= lifetime || environmentFade <= 0.0f) return 0.0f;
        double birth = smoothstep(age / 8.0);
        double death = smoothstep((lifetime - age) / 12.0);
        double decay = 1.0 - (double) age / lifetime;
        double nearStart = plume ? minSpawnDistance(radius) : Math.min(0.5, radius * 0.15);
        double nearEnd = plume ? Math.max(nearStart + 0.25, Math.min(10.0, radius))
                : Math.max(nearStart + 0.25, minSpawnDistance(radius));
        double near = smoothstep((eyeDistance - nearStart) / (nearEnd - nearStart));
        double farEnd = maxDistance(radius);
        double far = smoothstep((farEnd - eyeDistance) / 4.0);
        return (float) clamp01((plume ? 0.5 : 1.0) * birth * decay * death * near * far * environmentFade);
    }

    public static double square(double value) { return value * value; }
}
