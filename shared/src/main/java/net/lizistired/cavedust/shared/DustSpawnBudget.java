// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Limits only our own native particles; no ParticleEngine collections are scanned or
 * modified. Tickets release at native removal, with conservative lifetime expiry if
 * a third-party engine drops a particle without calling remove(). Live bound
 * objects never expire merely because an optimizer has slowed their tick rate.
 */
public final class DustSpawnBudget {
    public static final int MOTE_CAP = 6000;
    public static final int PLUME_CAP = 1024;
    private static final int RING_LENGTH = DustMath.MOTE_LIFETIME + 4;
    private final AtomicInteger motes = new AtomicInteger();
    private final AtomicInteger plumes = new AtomicInteger();
    private final List<List<Ticket>> expiration = new ArrayList<>(RING_LENGTH);
    private int clock;
    private long tickNumber;
    private int admittedMotes, admittedPlumes;
    private double rate, accumulator;

    public DustSpawnBudget() {
        for (int i = 0; i < RING_LENGTH; i++) expiration.add(new ArrayList<>());
    }

    /** Main thread only, exactly once per real simulation tick. */
    public void tick() {
        clock = (clock + 1) % RING_LENGTH;
        tickNumber++;
        admittedMotes = admittedPlumes = 0;
        List<Ticket> due = expiration.get(clock);
        for (Ticket ticket : due) {
            if (ticket.released.get()) continue;
            WeakReference<Object> particle = ticket.particle;
            if (particle != null && particle.get() != null) {
                expiration.get((clock + 20) % RING_LENGTH).add(ticket);
            } else {
                ticket.release();
            }
        }
        due.clear();
    }

    public int available(boolean plume) {
        return Math.max(0, (plume ? PLUME_CAP : MOTE_CAP) - (plume ? plumes : motes).get());
    }

    /**
     * Spread successful admissions over the entire native lifetime (including
     * the pending-add and terminal age tick), rather than fill the live cap
     * in a burst and wait for a whole cohort to expire. Remainders are spread
     * evenly: mote 29/30, plume 16/17 per tick. The default 14 is unaffected.
     */
    public int availableThisTick(boolean plume) {
        int capacity = plume ? PLUME_CAP : MOTE_CAP;
        int period = (plume ? DustMath.PLUME_LIFETIME : DustMath.MOTE_LIFETIME) + 2;
        int phase = (int) (tickNumber % period);
        int quota = (phase + 1) * capacity / period - phase * capacity / period;
        int admitted = plume ? admittedPlumes : admittedMotes;
        return Math.max(0, Math.min(available(plume), quota - admitted));
    }

    /** Call on the spawning thread before handing a new local particle to Minecraft. */
    public Ticket spawned(boolean plume) {
        if (availableThisTick(plume) <= 0) return null;
        AtomicInteger counter = plume ? plumes : motes;
        int maximum = plume ? PLUME_CAP : MOTE_CAP;
        int count;
        do {
            count = counter.get();
            if (count >= maximum) return null;
        } while (!counter.compareAndSet(count, count + 1));

        if (plume) admittedPlumes++; else admittedMotes++;
        Ticket ticket = new Ticket(counter);
        int ttl = (plume ? DustMath.PLUME_LIFETIME : DustMath.MOTE_LIFETIME) + 2;
        expiration.get((clock + ttl) % RING_LENGTH).add(ticket);
        return ticket;
    }

    public int attempts(double targetRate) {
        targetRate = Math.max(0.0, Math.min(100.0, targetRate));
        if (targetRate <= 0.0) {
            resetRate();
            return 0;
        }
        rate = Math.min(targetRate, rate + 5.0);
        accumulator += rate;
        int attempts = Math.min(100, (int) (accumulator + 1.0e-9));
        accumulator = Math.max(0.0, accumulator - attempts);
        return attempts;
    }

    public void resetRate() { rate = accumulator = 0.0; }

    /** Lifecycle reset; delayed worker releases remain idempotent and safe. */
    public void reset() {
        for (List<Ticket> slot : expiration) {
            for (Ticket ticket : slot) ticket.release();
            slot.clear();
        }
        clock = 0;
        tickNumber = 0;
        admittedMotes = admittedPlumes = 0;
        resetRate();
    }

    public static final class Ticket {
        private final AtomicInteger counter;
        private final AtomicBoolean released = new AtomicBoolean();
        private volatile WeakReference<Object> particle;
        private Ticket(AtomicInteger counter) { this.counter = counter; }
        /** Never keeps a particle alive; a delayed optimizer tick cannot free its slot early. */
        public void bind(Object particle) {
            this.particle = new WeakReference<>(java.util.Objects.requireNonNull(particle));
        }
        public void release() {
            if (released.compareAndSet(false, true)) {
                particle = null;
                counter.decrementAndGet();
            }
        }
    }
}
