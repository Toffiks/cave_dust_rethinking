// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

import java.util.Arrays;

/**
 * Immutable cell-local collision/fluid geometry copied on the client thread.
 * Empty/full cells share singleton instances; partial cells use exact AABBs,
 * never a mutable world or Minecraft shape from a particle worker.
 */
public final class DustOccupancy {
    public static final DustOccupancy EMPTY = new DustOccupancy(false, new double[0]);
    public static final DustOccupancy FULL = new DustOccupancy(true, new double[0]);
    private final boolean full;
    private final double[] boxes;

    private DustOccupancy(boolean full, double[] boxes) {
        this.full = full;
        this.boxes = boxes;
    }

    public boolean isEmpty() { return !full && boxes.length == 0; }
    public boolean isFull() { return full; }

    /** Test a world-space point within the cell containing it. */
    public boolean containsAt(double x, double y, double z) {
        if (full || boxes.length == 0) return full;
        return containsLocal(x - Math.floor(x), y - Math.floor(y), z - Math.floor(z));
    }

    /** Half-open boxes: the free half immediately above a slab is not solid. */
    public boolean containsLocal(double x, double y, double z) {
        if (full) return true;
        for (int i = 0; i < boxes.length; i += 6) {
            if (x >= boxes[i] && x < boxes[i + 3] &&
                    y >= boxes[i + 1] && y < boxes[i + 4] &&
                    z >= boxes[i + 2] && z < boxes[i + 5]) return true;
        }
        return false;
    }

    /** Main-thread builder only. Finished arrays are copied and never exposed. */
    public static final class Builder {
        private double[] boxes = new double[12];
        private int size;
        private boolean full;

        public void add(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
            if (full) return;
            minX = Math.max(0, minX); minY = Math.max(0, minY); minZ = Math.max(0, minZ);
            maxX = Math.min(1, maxX); maxY = Math.min(1, maxY); maxZ = Math.min(1, maxZ);
            if (!(maxX > minX && maxY > minY && maxZ > minZ)) return;
            if (minX == 0 && minY == 0 && minZ == 0 && maxX == 1 && maxY == 1 && maxZ == 1) {
                full = true;
                return;
            }
            if (size + 6 > boxes.length) boxes = Arrays.copyOf(boxes, boxes.length * 2);
            boxes[size++] = minX; boxes[size++] = minY; boxes[size++] = minZ;
            boxes[size++] = maxX; boxes[size++] = maxY; boxes[size++] = maxZ;
        }

        public DustOccupancy build() {
            if (full) return FULL;
            if (size == 0) return EMPTY;
            return new DustOccupancy(false, Arrays.copyOf(boxes, size));
        }
    }
}
