// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

import java.util.Iterator;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-world bounded cache. Worker threads request immutable samples; only the
 * client tick invokes the supplied world-reading function. Retired world instances
 * become unreachable without clearing shared maps under active particle workers.
 */
public final class DustEnvironmentCache {
    public static final int MAX_CELLS = 16384;
    public static final int MAX_QUEUED_REQUESTS = 4096;
    public static final int MAX_REQUESTS_PER_TICK = 768;
    private static final int TTL = 5;
    private static final int STALE_GRACE = 2;
    private static final int PRUNE_AGE = 24;
    private static final int PRUNE_PER_TICK = 512;
    private static final long SAMPLE_BUDGET_NS = 3_000_000L;

    public record Sample(boolean available, boolean seesSky, double heatStrength, DustOccupancy occupancy) {
        public Sample {
            java.util.Objects.requireNonNull(occupancy);
        }

        /** Existing callers/tests may still describe a whole-cell obstruction. */
        public Sample(boolean available, boolean seesSky, double heatStrength, boolean obstructed) {
            this(available, seesSky, heatStrength, obstructed ? DustOccupancy.FULL : DustOccupancy.EMPTY);
        }

        public boolean obstructed() { return !occupancy.isEmpty(); }
        public boolean obstructedAt(double x, double y, double z) {
            return occupancy.containsAt(x, y, z);
        }
    }
    public static final Sample UNKNOWN = new Sample(false, false, 0.0, false);
    public static final Sample BLOCKED = new Sample(true, false, 0.0, true);

    @FunctionalInterface
    public interface Sampler { Sample sample(int x, int y, int z); }
    private record Entry(Sample sample, long expires) {}
    private static final class Cell {
        final long key;
        final int x, y, z;
        final AtomicBoolean queued = new AtomicBoolean();
        volatile Entry entry;
        volatile long touched;
        Cell(long key, int x, int y, int z, long now) {
            this.key = key; this.x = x; this.y = y; this.z = z; this.touched = now;
        }
    }

    private final int minimumY, maximumY;
    private final ConcurrentHashMap<Long, Cell> cells = new ConcurrentHashMap<>();
    private final AtomicInteger size = new AtomicInteger();
    private final ArrayBlockingQueue<Cell> queue = new ArrayBlockingQueue<>(MAX_QUEUED_REQUESTS);
    private volatile long tick;
    private Iterator<Cell> cleanup;

    public DustEnvironmentCache(int minYInclusive, int maxYInclusive) {
        minimumY = minYInclusive;
        maximumY = maxYInclusive;
    }

    public Sample get(int x, int y, int z) {
        if (y < minimumY || y > maximumY) return BLOCKED;
        long key = ((long) x & 0x3FFFFFFL) << 38 |
                ((long) z & 0x3FFFFFFL) << 12 |
                ((long) y & 0xFFFL);
        long now = tick;
        Cell cell = cells.get(key);
        if (cell == null) {
            if (size.incrementAndGet() > MAX_CELLS) {
                size.decrementAndGet();
                return UNKNOWN;
            }
            Cell candidate = new Cell(key, x, y, z, now);
            Cell existing = cells.putIfAbsent(key, candidate);
            if (existing != null) {
                size.decrementAndGet();
                cell = existing;
            } else {
                cell = candidate;
            }
        }
        cell.touched = now;
        Entry entry = cell.entry;
        if (entry == null || entry.expires <= now) {
            if (cell.queued.compareAndSet(false, true) && !queue.offer(cell)) {
                cell.queued.set(false);
            }
        }
        return entry != null && now < entry.expires + STALE_GRACE ? entry.sample : UNKNOWN;
    }

    /** Main thread only. Work is bounded by both count and elapsed time. */
    public void tick(Sampler sampler) {
        long now = ++tick;
        long start = System.nanoTime();
        for (int processed = 0; processed < MAX_REQUESTS_PER_TICK; processed++) {
            if (processed > 0 && (processed & 15) == 0 &&
                    System.nanoTime() - start >= SAMPLE_BUDGET_NS) break;
            Cell cell = queue.poll();
            if (cell == null) break;
            try {
                cell.entry = new Entry(sampler.sample(cell.x, cell.y, cell.z), now + TTL);
            } finally {
                cell.queued.set(false);
            }
        }
        if (cleanup == null || !cleanup.hasNext()) cleanup = cells.values().iterator();
        for (int i = 0; i < PRUNE_PER_TICK && cleanup.hasNext(); i++) {
            Cell cell = cleanup.next();
            if (!cell.queued.get() && now - cell.touched > PRUNE_AGE && cells.remove(cell.key, cell)) {
                size.decrementAndGet();
            }
        }
    }

    public int cachedCells() { return size.get(); }
    public int queuedRequests() { return queue.size(); }
}
