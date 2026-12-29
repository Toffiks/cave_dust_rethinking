// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic framework-free shared regression suite, run by every selected Gradle target. */
public final class DustSharedRegression {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    private static void near(double actual, double expected, double tolerance, String message) {
        check(Math.abs(actual - expected) <= tolerance, message + " actual=" + actual);
    }

    public static void main(String[] args) throws Exception {
        mathAndMotion();
        spawnDistribution();
        DustGameplayRegression.run();
        budget();
        cache();
        config();
        System.out.println("Cave Dust shared regression: " + assertions + " assertions passed");
    }

    private static void mathAndMotion() {
        near(DustMath.depthFactor(-64, -64, 64), 1, 0, "bottom density");
        near(DustMath.depthFactor(64, -64, 64), 0, 0, "top density");
        near(DustMath.depthFactor(0, -64, 64), 0.5, 0, "mid density");
        near(DustMath.depthFactor(-100, -64, 64), 1, 0, "density clamped");
        for (boolean plume : new boolean[]{false, true}) {
            int life = plume ? DustMath.PLUME_LIFETIME : DustMath.MOTE_LIFETIME;
            near(DustMath.opacity(plume, 8, 10, 0, life, 1), 0, 0, "birth transparent");
            check(DustMath.opacity(plume, 8, 10, 4, life, 1) > 0, "birth visible gradually");
            check(DustMath.opacity(plume, 8, 10, 8, life, 1) > DustMath.opacity(plume, 8, 10, 1, life, 1), "birth fades in");
            check(DustMath.opacity(plume, 8, 10, life - 12, life, 1)
                    > DustMath.opacity(plume, 8, 10, life - 1, life, 1), "death fades out");
            near(DustMath.opacity(plume, 8, 10, life, life, 1), 0, 0, "death transparent");
            near(DustMath.opacity(plume, 0, 10, 15, life, 1), 0, 0, "near fade");
            near(DustMath.opacity(plume, 100, 10, 15, life, 1), 0, 0, "far fade");
            near(DustMath.opacity(plume, 8, 10, 15, life, 0), 0, 0, "retired fade");
        }
        float fade = 1;
        for (int i = 0; i < 8; i++) fade = DustMath.environmentFade(fade, false);
        near(fade, 0, 0, "environment retirement completes in eight ticks");
        near(DustMath.wakeInfluence(0), .1, 1e-10, "wake near");
        near(DustMath.wakeInfluence(9), 0, 0, "wake cutoff");

        DustMotion motion = new DustMotion();
        check(motion.update(100, 60, 100, 10).equals(DustMotion.Frame.ZERO), "first frame no teleport wake");
        DustMotion.Frame frame = null;
        for (int i = 1; i <= 20; i++) frame = motion.update(100 + i * .2, 60, 100, 10);
        near(frame.dx(), .2, .00001, "actual position delta tracked");
        near(frame.stepX(), .2, 1e-9, "actual displacement");
        check(frame.offsetX() > 0 && frame.offsetX() < 2, "speed-proportional lead");
        double full = frame.offsetX();
        frame = motion.update(104, 60, 100, 10);
        check(frame.offsetX() > 0 && frame.offsetX() < full, "short inertia after stop");
        for (int i = 0; i < 20; i++) frame = motion.update(104, 60, 100, 10);
        check(Math.abs(frame.offsetX()) < .0001, "settles at rest");
        check(motion.update(200, 70, 200, 10).equals(DustMotion.Frame.ZERO), "teleport resets motion");
        motion.reset();
        check(motion.update(0, 0, 0, 2).equals(DustMotion.Frame.ZERO), "session reset");
    }

    private record SpawnCounts(int open, int up, int down, int vertical, int side, int room, int tunnel) {}

    /** Geometry-only comparison: same seed, number of attempts and existing camera cutoffs. */
    private static SpawnCounts sampleSpawnProfile(int width, boolean hotfix, int attempts) {
        Random random = new Random(0x350L);
        int open = 0, up = 0, down = 0, verticalCount = 0, side = 0, room = 0, tunnel = 0;
        double share = hotfix ? DustMath.verticalSpawnShare(width) : 0.0;
        for (int i = 0; i < attempts; i++) {
            double radial = random.nextDouble();
            boolean tall = radial < share;
            double radius = hotfix ? DustMath.spawnRadius(width, radial, share) : width * Math.sqrt(radial);
            double horizontalRadius = radius * (hotfix ? DustMath.spawnHorizontalScale(width, tall) : 1.0);
            double verticalRadius = radius * (hotfix ? DustMath.spawnVerticalScale(width, tall) : Math.min(width, 3.0) / width);
            double cosPolar = 2.0 * random.nextDouble() - 1.0;
            double sinPolar = Math.sqrt(Math.max(0.0, 1.0 - cosPolar * cosPolar));
            double azimuth = Math.PI * 2.0 * random.nextDouble();
            // The stationary centre remains 1.4 blocks up; first-person eyes are 1.62.
            double x = horizontalRadius * sinPolar * Math.cos(azimuth);
            double y = verticalRadius * sinPolar * Math.sin(azimuth);
            double z = horizontalRadius * cosPolar;
            double eyeY = y - 0.22;
            double horizontalSquared = x*x + z*z;
            double distanceSquared = horizontalSquared + eyeY*eyeY;
            if (distanceSquared < DustMath.square(DustMath.minSpawnDistance(width))
                    || distanceSquared > DustMath.square(DustMath.maxDistance(width))) continue;
            open++;
            if (eyeY*eyeY > 3.0 * horizontalSquared) {
                verticalCount++;
                if (eyeY > 0) up++; else down++;
            }
            if (eyeY*eyeY <= horizontalSquared / 3.0) side++;
            if (Math.abs(x) < 6.5 && Math.abs(z) < 6.5 && y >= -1.4 && y < 3.6) room++;
            if (Math.abs(x) < 1.5 && Math.abs(z) < 10 && y >= -1.4 && y < 1.6) tunnel++;
        }
        return new SpawnCounts(open, up, down, verticalCount, side, room, tunnel);
    }

    private static void spawnDistribution() {
        int attempts = 200_000;
        for (int width = 1; width <= 3; width++) {
            near(DustMath.verticalSpawnShare(width), 0.0, 0.0, "small cloud already spherical");
            check(sampleSpawnProfile(width, false, attempts).equals(sampleSpawnProfile(width, true, attempts)),
                    "small width preserves exact spawn profile");
        }
        near(DustMath.verticalSpawnShare(5), 0.125, 0.0, "profile ramps without abrupt cutoff");
        near(DustMath.verticalSpawnShare(10), 0.25, 0.0, "quarter of large cloud attempts tall");
        near(DustMath.spawnRadius(10, 0.125, 0.25), 10 * Math.sqrt(0.5), 1e-10,
                "tall branch retains sqrt(U) radius");
        near(DustMath.spawnRadius(10, 0.625, 0.25), 10 * Math.sqrt(0.5), 1e-10,
                "side branch retains sqrt(U) radius");
        for (int width : new int[]{10, 20, 50}) {
            SpawnCounts old = sampleSpawnProfile(width, false, attempts);
            SpawnCounts updated = sampleSpawnProfile(width, true, attempts);
            check(updated.open() >= old.open() * 0.97 && updated.open() <= old.open() * 1.03,
                    "open acceptance remains close at width " + width);
            check(updated.up() > old.up() * 4 && updated.down() > old.down() * 4,
                    "upper and lower cones independently gain coverage at width " + width);
            check(updated.side() >= old.side() * 0.80, "preserve most side coverage at width " + width);
            check(updated.room() >= old.room() * 0.80, "ordinary room acceptance maintained at width " + width);
            check(updated.tunnel() >= old.tunnel() * 0.75, "narrow tunnel acceptance maintained at width " + width);
            System.out.printf(java.util.Locale.ROOT,
                    "Spawn profile width=%d, %d attempts each: open %d→%d; upper %d→%d; lower %d→%d; side %d→%d; room %d→%d; tunnel %d→%d%n",
                    width, attempts, old.open(), updated.open(), old.up(), updated.up(), old.down(), updated.down(),
                    old.side(), updated.side(), old.room(), updated.room(), old.tunnel(), updated.tunnel());
        }
    }

    private static void budget() throws Exception {
        DustSpawnBudget budget = new DustSpawnBudget();
        check(budget.attempts(14) == 5, "old rate ramp");
        check(budget.attempts(14) == 10, "old rate ramp tick two");
        check(budget.attempts(14) == 14, "old rate ramp tick three");
        budget.resetRate();
        int fractional = 0;
        for (int i = 0; i < 20; i++) fractional += budget.attempts(.15);
        check(fractional == 3, "fractional spawn count conserved");
        budget.resetRate();
        for (int i = 0; i < 25; i++) check(budget.attempts(1000) <= 100, "attempt limit");

        Object retainedNativeParticle = new Object();
        DustSpawnBudget.Ticket bound = budget.spawned(true);
        bound.bind(retainedNativeParticle);
        check(budget.available(true) == DustSpawnBudget.PLUME_CAP - 1, "plume ticket reserved");
        check(budget.available(false) == DustSpawnBudget.MOTE_CAP, "independent variant budgets");
        for (int i = 0; i < 80; i++) budget.tick();
        check(budget.available(true) == DustSpawnBudget.PLUME_CAP - 1, "optimizer-delayed live particle still counted");
        java.lang.ref.Reference.reachabilityFence(retainedNativeParticle);
        bound.release();
        bound.release();
        check(budget.available(true) == DustSpawnBudget.PLUME_CAP, "native release is idempotent");
        // Simulates reserve then dropped/rejected before the engine receives the particle.
        budget.spawned(true);
        for (int i = 0; i < 62; i++) budget.tick();
        check(budget.available(true) == DustSpawnBudget.PLUME_CAP, "unbound reservation expires");
        DustSpawnBudget.Ticket last = null;
        for (int i = 0; i < DustSpawnBudget.MOTE_CAP; i++) {
            if (budget.availableThisTick(false) <= 0) budget.tick();
            last = budget.spawned(false);
            check(last != null, "cap admits expected slots");
        }
        check(budget.spawned(false) == null, "spawn budget hard limit");
        check(budget.available(false) == 0, "full budget");
        DustSpawnBudget.Ticket old = last;
        ExecutorService workers = Executors.newFixedThreadPool(2);
        workers.submit(old::release);
        workers.submit(old::release);
        workers.shutdown();
        check(workers.awaitTermination(5, TimeUnit.SECONDS), "ticket release workers finished");
        check(budget.available(false) == 1, "concurrent ticket release safe");
        budget.reset();
        old.release();
        check(budget.available(false) == DustSpawnBudget.MOTE_CAP, "old session ticket cannot decrement new count");
    }

    private static void cache() throws Exception {
        DustEnvironmentCache cache = new DustEnvironmentCache(-64, 319);
        check(cache.get(0, -65, 0) == DustEnvironmentCache.BLOCKED, "below height blocked");
        check(cache.get(0, 320, 0) == DustEnvironmentCache.BLOCKED, "above height blocked");
        check(!cache.get(0, 319, 0).available(), "inclusive upper build height");
        AtomicInteger calls = new AtomicInteger();
        DustEnvironmentCache.Sample sample = new DustEnvironmentCache.Sample(true, false, .25, false);
        DustEnvironmentCache.Sampler sampler = (x, y, z) -> {
            calls.incrementAndGet();
            return sample;
        };
        ExecutorService workers = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 8; i++) workers.submit(() -> {
            try { start.await(); } catch (InterruptedException exception) { Thread.currentThread().interrupt(); return; }
            for (int n = 0; n < 1000; n++) cache.get(1, 20, 1);
        });
        start.countDown();
        workers.shutdown();
        check(workers.awaitTermination(5, TimeUnit.SECONDS), "cache worker concurrency");
        check(cache.queuedRequests() == 2, "one request per shared block, not per particle");
        check(calls.get() == 0, "workers did not touch world sampler");
        cache.tick(sampler);
        check(calls.get() == 2, "main tick processes both samples");
        check(cache.get(1, 20, 1) == sample, "fresh cache sample");
        for (int i = 0; i < 5; i++) cache.tick(sampler);
        check(cache.get(1, 20, 1) == sample, "brief stale grace avoids lookup gap");
        check(cache.queuedRequests() == 1, "stale refresh queued once");
        cache.tick((x, y, z) -> DustEnvironmentCache.BLOCKED);
        check(cache.get(1, 20, 1).obstructed(), "refresh sees newly blocked cell");
        for (int i = 0; i < 40000; i++) cache.get(i, 20, 0);
        check(cache.cachedCells() <= DustEnvironmentCache.MAX_CELLS, "cache capacity bounded");
        check(cache.queuedRequests() <= DustEnvironmentCache.MAX_QUEUED_REQUESTS, "queue capacity bounded");
        int before = calls.get();
        cache.tick(sampler);
        check(calls.get() - before <= DustEnvironmentCache.MAX_REQUESTS_PER_TICK, "main tick sampling budget");
        for (int i = 0; i < 140; i++) cache.tick(sampler);
        check(cache.cachedCells() < 1000, "incremental stale cleanup");
        DustEnvironmentCache newWorld = new DustEnvironmentCache(-64, 319);
        check(!newWorld.get(1, 20, 1).available(), "new world never inherits samples");
    }

    private static DustConfigStore<String> load(Path path) {
        DustConfigStore<String> config = new DustConfigStore<>(path, List.of("minecraft:ash", "minecraft:parameterized"),
                id -> "minecraft:ash".equals(id) ? id : null);
        config.reload();
        return config;
    }

    private static void config() throws Exception {
        Path dir = Files.createTempDirectory("cave-dust-shared-regression-");
        try {
            Path path = dir.resolve("cavedust.json");
            DustConfigStore<String> config = load(path);
            check(Files.isRegularFile(path), "new config created");
            check(config.respectVanillaParticleSetting(), "native particle quality respected by default");
            check(config.width() == 10 && config.particleMultiplier() == 14, "legacy defaults preserved");

            String good = "{\"width\":7,\"particleMultiplier\":19,\"newId\":\"minecraft:ash\",\"respectVanillaParticleSetting\":false}";
            Files.writeString(path, good);
            config = load(path);
            check(config.width() == 7 && config.particleMultiplier() == 19, "valid fields loaded");
            check(!config.respectVanillaParticleSetting(), "explicit opt-out preserved");
            check("minecraft:ash".equals(config.particle()), "valid simple vanilla particle resolved");
            check(Files.readString(path).equals(good), "valid config not rewritten");
            config.saveIfDirty();
            check(Files.readString(path).equals(good), "clean config save no rewrite");

            String malformed = "{\"width\":{},\"particleMultiplier\":28,\"caveDustEnabled\":false,\"newId\":\"cavedust:cave_dust_plume\"}";
            Files.writeString(path, malformed);
            config = load(path);
            check(config.width() == 10 && config.particleMultiplier() == 28 && !config.enabled(),
                    "bad field retains other valid fields");
            check(config.particleName().equals(DustConfigStore.PLUME_PARTICLE_ID), "local variant retained");
            check(Files.readString(path).equals(malformed), "malformed original preserved on load");
            config.setWidth(9);
            config.saveIfDirty();
            try (var files = Files.list(dir)) {
                Path backup = files.filter(p -> p.toString().endsWith(".bak")).findFirst().orElseThrow();
                check(Files.readString(backup).equals(malformed), "explicit save backs up exact malformed original");
            }
            check(load(path).width() == 9, "explicit save persisted");

            String invalidId = "{\"newId\":\"minecraft:parameterized\"}";
            Files.writeString(path, invalidId);
            config = load(path);
            check(config.particleName().equals(DustConfigStore.MOTE_PARTICLE_ID) && config.particle() == null,
                    "parameterized particle gracefully falls back");
            check(Files.readString(path).equals(invalidId), "bad particle config not silently rewritten");
            Files.writeString(path, "{\"upperLimit\":-10,\"lowerLimit\":10,\"width\":99,\"particleMultiplier\":-2}");
            config = load(path);
            check(config.width() == 50 && config.particleMultiplier() == 1, "numeric bounds sanitized");
            check(config.lowerLimit() == -64 && config.upperLimit() == 64, "invalid height ordering corrected");
            DustConfigRegression.run();
        } finally {
            try (var files = Files.list(dir)) {
                for (Path child : files.toList()) Files.deleteIfExists(child);
            }
            Files.deleteIfExists(dir);
        }
    }
}
