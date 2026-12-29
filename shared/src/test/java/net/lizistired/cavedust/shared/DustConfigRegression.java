// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class DustConfigRegression {
    private static final String MOTE = DustConfigStore.MOTE_PARTICLE_ID;
    private static final String PLUME = DustConfigStore.PLUME_PARTICLE_ID;
    private static final String AMBIENT = "minecraft:ambient_entity_effect";
    private static final String ANGRY = "minecraft:angry_villager";
    private static final String ASH = "minecraft:ash";
    private static final String BLOCK = "minecraft:block";

    private DustConfigRegression() {}

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("Cave Dust configuration regressions passed");
    }

    static void run() throws Exception {
        Path dir = Files.createTempDirectory("cave-dust-config-regression-");
        Path path = dir.resolve("cavedust.json");
        try {
            cycleAndReset(path);
            malformedReload(path);
            migrateParticle(path);
            optionsAndBackup(path);
        } finally {
            try (var files = Files.list(dir)) {
                for (Path child : files.toList()) Files.deleteIfExists(child);
            }
            Files.deleteIfExists(dir);
        }
    }

    private static DustConfigStore<String> store(Path path) {
        return new DustConfigStore<>(path, List.of(AMBIENT, BLOCK, ANGRY, ASH),
                id -> List.of(AMBIENT, ANGRY, ASH).contains(id) ? id : null) {};
    }

    private static void cycleAndReset(Path path) throws Exception {
        DustConfigStore<String> settings = store(path);
        check(settings.reload(), "Missing config loads and saves defaults");
        check(settings.particleName().equals(MOTE), "Default Mote");
        expectCycle(settings);
        settings.iterateParticle();
        settings.iterateParticle();
        settings.reset();
        expectCycle(settings);
        // Reset and reopen via a saved configuration without a forced reload.
        settings.reset();
        settings.reset();
        settings.saveIfDirty();
        expectCycle(settings);
        check(settings.reload(), "Saved default reloads");
        expectCycle(settings);
        settings.iterateParticle();
        settings.saveIfDirty();
        DustConfigStore<String> reopened = store(path);
        check(reopened.reload(), "Saved Plume reloads");
        check(reopened.particleName().equals(PLUME), "Plume persisted");
        next(reopened, AMBIENT);
    }

    private static void expectCycle(DustConfigStore<String> settings) {
        check(settings.particleName().equals(MOTE), "Cycle starts at Mote");
        next(settings, PLUME);
        next(settings, AMBIENT);
        next(settings, ANGRY); // Skip parameterized BLOCK.
        next(settings, ASH);
        next(settings, MOTE);
    }

    private static void malformedReload(Path path) throws Exception {
        Files.writeString(path, "{\"width\":33,\"particleMultiplier\":29,\"caveDustEnabled\":false,"
                + "\"seaLevelCheck\":false,\"superFlatStatus\":true,\"respectVanillaParticleSetting\":false,"
                + "\"upperLimit\":30,\"lowerLimit\":-30,\"newId\":\"minecraft:ash\"}");
        DustConfigStore<String> settings = store(path);
        check(settings.reload(), "Valid config reload");
        check(ASH.equals(settings.particle()), "Cache selected particle before bad reload");
        for (String invalid : List.of("{", "[]", "null", "")) {
            Files.writeString(path, invalid);
            check(!settings.reload(), "Reject whole-document error: " + invalid);
            check(!settings.enabled() && settings.width() == 33 && settings.particleMultiplier() == 29,
                    "Retain valid enabled, width and multiplier");
            check(!settings.seaLevelCheck() && settings.superflatEnabled()
                            && !settings.respectVanillaParticleSetting()
                            && settings.lowerLimit() == -30 && settings.upperLimit() == 30,
                    "Retain hidden options");
            check(ASH.equals(settings.particleName()) && ASH.equals(settings.particle()),
                    "Selected particle retained");
            settings.saveIfDirty();
            check(Files.readString(path).equals(invalid), "Broken original untouched without edits");
        }
        next(settings, MOTE); // Cursor still starts immediately after Ash.
        settings.setWidth(44);
        Files.writeString(path, "{");
        check(!settings.reload(), "Failed reload with unsaved edits");
        check(settings.width() == 44, "Unsaved change remains");
        settings.saveIfDirty();
        check(Files.readString(path).contains("\"width\": 44"), "Dirty flag survives");
        try (var files = Files.list(path.getParent())) {
            boolean found = false;
            for (Path backup : files.filter(p -> p.toString().endsWith(".bak")).toList()) {
                found |= Files.readString(backup).equals("{");
            }
            check(found, "Preserve exact corrupted original upon later edit");
        }
        Files.writeString(path, "{");
        DustConfigStore<String> firstStartup = store(path);
        check(!firstStartup.reload(), "Initial invalid config reports failure");
        check(firstStartup.enabled() && firstStartup.width() == 10, "Initial safe defaults");
        expectCycle(firstStartup);
    }

    private static void migrateParticle(Path path) throws Exception {
        for (String broken : List.of("null", "\"\"", "\"minecraft:unknown\"", "\"minecraft:block\"", "{}")) {
            String original = "{\"newId\":" + broken + ",\"particle\":\"minecraft:ash\",\"width\":21}";
            Files.writeString(path, original);
            DustConfigStore<String> settings = store(path);
            check(settings.reload(), "Salvage valid object during migration");
            check(settings.width() == 21 && ASH.equals(settings.particleName()), "Valid legacy ID wins over broken current ID");
            settings.saveIfDirty();
            check(Files.readString(path).equals(original), "Malformed migrated original not overwritten silently");
            settings.setWidth(22);
            settings.saveIfDirty();
            check(settings.reload() && settings.width() == 22 && ASH.equals(settings.particleName()),
                    "Explicit save normalizes legacy entry to current key");
        }
        Files.writeString(path, "{\"newId\":\"cavedust:cave_dust_plume\",\"particle\":\"minecraft:ash\"}");
        DustConfigStore<String> bothValid = store(path);
        check(bothValid.reload() && PLUME.equals(bothValid.particleName()), "Current valid ID has priority");
        check(!Files.readString(path).contains("\"particle\""), "Clean migration removes obsolete key");
        Files.writeString(path, "{\"particle\":\"minecraft:ash\"}");
        DustConfigStore<String> oldOnly = store(path);
        check(oldOnly.reload() && ASH.equals(oldOnly.particleName()), "Legacy-only config still works");
        check(Files.readString(path).contains("\"newId\""), "Legacy-only ID migrated");
    }

    private static void optionsAndBackup(Path path) throws Exception {
        String original = "{\"width\":99,\"particleMultiplier\":-8,\"caveDustEnabled\":false,"
                + "\"upperLimit\":-32,\"lowerLimit\":32,\"seaLevelCheck\":{},\"superFlatStatus\":true}";
        Files.writeString(path, original);
        DustConfigStore<String> settings = store(path);
        check(settings.reload(), "Salvage good fields");
        check(settings.width() == 50 && settings.particleMultiplier() == 1, "Clamp numeric boundaries");
        check(settings.upperLimit() == 64 && settings.lowerLimit() == -64, "Correct invalid height bounds");
        check(!settings.enabled() && settings.seaLevelCheck() && settings.superflatEnabled(),
                "Preserve valid booleans despite malformed field");
        check(Files.readString(path).equals(original), "Malformed field not silently rewritten");
        settings.reset();
        check(settings.enabled() && settings.seaLevelCheck() && !settings.superflatEnabled()
                        && settings.respectVanillaParticleSetting()
                        && settings.width() == 10 && settings.particleMultiplier() == 14,
                "Reset restores every field");
        expectCycle(settings);
        settings.saveIfDirty();
        check(settings.reload(), "Repaired config reload");
        check(settings.width() == 10, "New settings saved");
        try (var files = Files.list(path.getParent())) {
            boolean found = false;
            for (Path backup : files.filter(p -> p.toString().endsWith(".bak")).toList()) {
                found |= Files.readString(backup).equals(original);
            }
            check(found, "Preserve exact original with bad individual fields");
        }
    }

    private static void next(DustConfigStore<String> settings, String expected) {
        settings.iterateParticle();
        check(expected.equals(settings.particleName()), "Expected " + expected + ", got " + settings.particleName());
    }

    private static void check(boolean condition, String issue) {
        if (!condition) throw new AssertionError(issue);
    }
}
