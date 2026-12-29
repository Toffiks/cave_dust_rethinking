// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

/** Client-tick position tracker; a Frame is an immutable particle-worker snapshot. */
public final class DustMotion {
    private static final double MAX_STEP_SQUARED = 16.0;
    public record Frame(double dx, double dy, double dz, double offsetX, double offsetZ,
                        double stepX, double stepY, double stepZ) {
        public static final Frame ZERO = new Frame(0, 0, 0, 0, 0, 0, 0, 0);
    }

    private boolean initialized;
    private double lastX, lastY, lastZ;
    private double dx, dy, dz, offsetX, offsetZ;

    public Frame update(double x, double y, double z, double width) {
        double sx = x - lastX, sy = y - lastY, sz = z - lastZ;
        lastX = x; lastY = y; lastZ = z;
        if (!initialized || !Double.isFinite(sx + sy + sz) ||
                sx * sx + sy * sy + sz * sz > MAX_STEP_SQUARED) {
            initialized = true;
            dx = dy = dz = offsetX = offsetZ = 0.0;
            return Frame.ZERO;
        }

        // Direction changes retain a short inertia; at a standstill the wake fades quickly.
        dx += (sx - dx) * 0.55;
        dy += (sy - dy) * 0.55;
        dz += (sz - dz) * 0.55;
        double speed = Math.hypot(dx, dz);
        double maxLead = Math.min(2.0, Math.max(0.0, width) * 0.2);
        double scale = speed > 1.0e-5 ? Math.min(7.0, maxLead / speed) : 0.0;
        offsetX += (dx * scale - offsetX) * 0.55;
        offsetZ += (dz * scale - offsetZ) * 0.55;
        return new Frame(dx, dy, dz, offsetX, offsetZ, sx, sy, sz);
    }

    public void reset() {
        initialized = false;
        dx = dy = dz = offsetX = offsetZ = 0.0;
    }
}
