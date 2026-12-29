// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

import java.util.ArrayDeque;

/** Tests point occupancy, accepted-spawn pacing and native limiter policy without game classes. */
final class DustGameplayRegression {
    private static void verify(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    static void run() {
        occupancy();
        capPacing();
        nativeRate();
        System.out.println("PASS: point-collision snapshots, steady native admission, exceptional native particle rates");
    }

    private static void occupancy() {
        DustOccupancy.Builder bottom = new DustOccupancy.Builder();
        bottom.add(0, 0, 0, 1, .5, 1);
        DustOccupancy lower = bottom.build();
        verify(!lower.isFull() && !lower.isEmpty(), "slab geometry stays partial");
        verify(lower.containsLocal(.5, .25, .5), "lower half occupied");
        verify(!lower.containsLocal(.5, .75, .5), "upper half free");
        verify(!lower.containsLocal(.5, .5, .5), "top surface is not the upper air volume");
        verify(lower.containsAt(-3.5, -12.75, -7.5), "negative coordinate fractions");
        verify(!lower.containsAt(-3.5, -12.25, -7.5), "negative coordinate upper half free");
        bottom.add(0, .5, 0, 1, 1, 1);
        DustOccupancy both = bottom.build();
        verify(both.containsLocal(.5, .75, .5), "multiple shape boxes");
        verify(!lower.containsLocal(.5, .75, .5), "previously published occupancy is immutable");
        DustOccupancy.Builder full = new DustOccupancy.Builder();
        full.add(0, 0, 0, 1, 1.5, 1);
        verify(full.build() == DustOccupancy.FULL, "full cell singleton even for extending box");
        verify(new DustOccupancy.Builder().build() == DustOccupancy.EMPTY, "empty cell singleton");
        var sample = new DustEnvironmentCache.Sample(true, false, .2, lower);
        verify(sample.obstructedAt(.5, .25, .5) && !sample.obstructedAt(.5, .75, .5),
                "cached sample uses actual point");
        verify(DustEnvironmentCache.BLOCKED.obstructedAt(.5, .75, .5), "unloaded whole cell blocked");
    }

    private record Live(int born, DustSpawnBudget.Ticket ticket, Object referent) {}
    private record Result(int minLive, int maxLive, int minBorn, int maxBorn, double alphaRatio) {}

    /** Simulate the real pending-add/terminal-age lifetime with the actual production limiter. */
    private static Result simulate(boolean plume, double request, int acceptEvery) {
        int age = plume ? DustMath.PLUME_LIFETIME : DustMath.MOTE_LIFETIME;
        int period = age + 2;
        DustSpawnBudget budget = new DustSpawnBudget();
        ArrayDeque<Live> live = new ArrayDeque<>();
        int minLive = Integer.MAX_VALUE, maxLive = 0, minBorn = Integer.MAX_VALUE, maxBorn = 0;
        double minAlpha = Double.POSITIVE_INFINITY, maxAlpha = 0.0;
        for (int tick = 0; tick < period * 5; tick++) {
            while (!live.isEmpty() && tick - live.peekFirst().born() >= period) {
                live.removeFirst().ticket().release();
            }
            budget.tick();
            int attempts = budget.attempts(request);
            int born = 0;
            for (int i = 0; i < attempts && budget.availableThisTick(plume) > 0; i++) {
                if (i % acceptEvery != 0) continue;
                DustSpawnBudget.Ticket ticket = budget.spawned(plume);
                verify(ticket != null, "available admission reserves ticket");
                Object referent = new Object();
                ticket.bind(referent);
                live.addLast(new Live(tick, ticket, referent));
                born++;
            }
            if (tick >= period * 2) {
                minLive = Math.min(minLive, live.size());
                maxLive = Math.max(maxLive, live.size());
                minBorn = Math.min(minBorn, born);
                maxBorn = Math.max(maxBorn, born);
                double alpha = 0;
                for (Live p : live)
                    alpha += DustMath.opacity(plume, 8, 10, tick - p.born() - 1, age, 1);
                minAlpha = Math.min(minAlpha, alpha);
                maxAlpha = Math.max(maxAlpha, alpha);
            }
        }
        return new Result(minLive, maxLive, minBorn, maxBorn, maxAlpha / minAlpha);
    }

    private static void capPacing() {
        for (boolean plume : new boolean[]{false, true}) {
            int cap = plume ? DustSpawnBudget.PLUME_CAP : DustSpawnBudget.MOTE_CAP;
            int period = (plume ? DustMath.PLUME_LIFETIME : DustMath.MOTE_LIFETIME) + 2;
            Result high = simulate(plume, 100, 1);
            verify(high.maxLive() <= cap && high.minLive() >= cap - 1,
                    "high-density steady count stays near hard cap");
            verify(high.minBorn() >= cap / period && high.maxBorn() <= (cap + period - 1) / period,
                    "no high-density burst or long empty period");
            verify(high.alphaRatio() < 1.05, "stable alpha sum at high density, ratio=" + high.alphaRatio());
            Result defaults = simulate(plume, 14, 1);
            verify(defaults.minBorn() == 14 && defaults.maxBorn() == 14 && defaults.minLive() == 14 * period,
                    "default request unaffected");
            Result rejected = simulate(plume, 100, 10);
            verify(rejected.minBorn() == 10 && rejected.maxBorn() == 10,
                    "admission cap only counts accepted points; no loss in low-acceptance geometry");
            System.out.printf(java.util.Locale.ROOT,
                    "%s: high-density live %d..%d, births/tick %d..%d, alpha max/min %.4f; default births %d..%d; 10%% acceptance %d..%d%n",
                    plume ? "Plume" : "Mote", high.minLive(), high.maxLive(), high.minBorn(),
                    high.maxBorn(), high.alphaRatio(), defaults.minBorn(), defaults.maxBorn(),
                    rejected.minBorn(), rejected.maxBorn());
        }
    }

    private static void nativeRate() {
        verify(DustNativeRate.adjusted(100, "minecraft:explosion_emitter", false, true, true, 1) == 1,
                "at most one explosive emitter request per tick");
        verify(DustNativeRate.adjusted(100, "minecraft:explosion_emitter", false, true, false, .2) == 1,
                "opt-out cannot bypass emitter safety cap");
        verify(DustNativeRate.adjusted(100, "minecraft:explosion_emitter", false, true, true, .2) == .2,
                "minimal scaled even for override emitter");
        verify(DustNativeRate.maxRate("minecraft:gust_emitter_large", true) == 1, "large gust cap");
        verify(DustNativeRate.maxRate("minecraft:gust_emitter_small", true) == 2, "small gust cap");
        verify(DustNativeRate.adjusted(100, "minecraft:glow", false, true, true, 1) == 24,
                "generic override-limiter cap");
        verify(DustNativeRate.adjusted(14, "minecraft:glow", false, true, true, 1) == 14,
                "ordinary override type default ALL unchanged");
        verify(DustNativeRate.adjusted(14, "minecraft:ash", false, false, true, .2) == 14,
                "vanilla regular type not scaled twice");
        verify(DustNativeRate.adjusted(14, "cavedust:cave_dust_mote", true, false, true, .2) == 14 * .2,
                "local quality setting honored");
    }
}
