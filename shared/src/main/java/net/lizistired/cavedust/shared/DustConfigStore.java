// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust.shared;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Loads, validates and atomically saves the client-side Cave Dust settings. */
public class DustConfigStore<T> {
    private static final Logger LOGGER = LoggerFactory.getLogger("cavedust");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String MOTE_PARTICLE_ID = "cavedust:cave_dust_mote";
    public static final String PLUME_PARTICLE_ID = "cavedust:cave_dust_plume";
    private static final String DEFAULT_PARTICLE_ID = MOTE_PARTICLE_ID;

    private final Path path;
    private int width = 10;
    private boolean caveDustEnabled = true;
    private boolean seaLevelCheck = true;
    private boolean superFlatStatus = false;
    private boolean respectVanillaParticleSetting = true;
    private float upperLimit = 64.0F;
    private float lowerLimit = -64.0F;
    private int particleMultiplier = 14;
    private int listNumber = 0;
    private final List<String> particleIds;
    private final Function<String, T> resolver;
    private String newId = DEFAULT_PARTICLE_ID;
    private transient T selectedParticle;
    private transient boolean dirty;
    private transient boolean invalidOriginal;

    protected DustConfigStore(Path path, List<String> vanillaIds, Function<String, T> resolveParticle) {
        this.path = path;
        this.resolver = resolveParticle;
        List<String> ids = new ArrayList<>(vanillaIds);
        ids.remove(MOTE_PARTICLE_ID);
        ids.remove(PLUME_PARTICLE_ID);
        ids.add(MOTE_PARTICLE_ID);
        ids.add(PLUME_PARTICLE_ID);
        this.particleIds = List.copyOf(ids);
        selectDefaultParticle();
    }

    /**
     * Reload a configuration object. A bad individual option still falls back
     * safely, but a file that cannot be read or parsed must not replace the
     * settings already in use (including any unsaved changes).
     */
    public boolean reload() {
        boolean exists = !Files.notExists(path);
        boolean needsSave = !exists;
        JsonObject values = null;
        if (exists) {
            try (Reader reader = Files.newBufferedReader(path)) {
                values = JsonParser.parseReader(reader).getAsJsonObject();
            } catch (Exception exception) {
                LOGGER.warn("Could not read Cave Dust configuration; keeping previous settings and original file", exception);
                invalidOriginal = true;
                return false;
            }
        }

        // Do not discard the current configuration until a whole JSON object
        // has been parsed (or the file does not exist and defaults are needed).
        invalidOriginal = false;
        applyDefaults();
        if (values != null) {
            width = read(values, "width", width, DustConfigStore::integer);
            caveDustEnabled = read(values, "caveDustEnabled", caveDustEnabled, DustConfigStore::bool);
            seaLevelCheck = read(values, "seaLevelCheck", seaLevelCheck, DustConfigStore::bool);
            superFlatStatus = read(values, "superFlatStatus", superFlatStatus, DustConfigStore::bool);
            respectVanillaParticleSetting = read(values, "respectVanillaParticleSetting", respectVanillaParticleSetting, DustConfigStore::bool);
            upperLimit = read(values, "upperLimit", upperLimit, DustConfigStore::decimal);
            lowerLimit = read(values, "lowerLimit", lowerLimit, DustConfigStore::decimal);
            particleMultiplier = read(values, "particleMultiplier", particleMultiplier, DustConfigStore::integer);
            newId = readParticleId(values);
            needsSave = values.has("height")
                    || values.has("velocityRandomness")
                    || values.has("particleMultiplierMultiplier")
                    || values.has("particle");
        }
        if (sanitize()) {
            // Erroneous values are corrected in memory, not silently on disk.
            invalidOriginal = true;
        }
        dirty = needsSave && !invalidOriginal;
        saveIfDirty();
        return true;
    }

    private String readParticleId(JsonObject values) {
        // Prefer the current field, but do not discard a valid old ID just
        // because a migrated file also contains a broken or empty new field.
        for (String key : List.of("newId", "particle")) {
            if (!values.has(key)) {
                continue;
            }
            String id = read(values, key, null, DustConfigStore::string);
            if (indexOfParticle(id) >= 0 && (isLocalParticle(id) || resolveParticle(id) != null)) {
                return id;
            }
            invalidOriginal = true;
        }
        return DEFAULT_PARTICLE_ID;
    }

    public void saveIfDirty() {
        if (!dirty) {
            return;
        }

        JsonObject values = new JsonObject();
        values.addProperty("width", width);
        values.addProperty("caveDustEnabled", caveDustEnabled);
        values.addProperty("seaLevelCheck", seaLevelCheck);
        values.addProperty("superFlatStatus", superFlatStatus);
        values.addProperty("respectVanillaParticleSetting", respectVanillaParticleSetting);
        values.addProperty("upperLimit", upperLimit);
        values.addProperty("lowerLimit", lowerLimit);
        values.addProperty("particleMultiplier", particleMultiplier);
        values.addProperty("newId", newId);
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (invalidOriginal && Files.exists(path)) {
                Path backup = Files.createTempFile(path.toAbsolutePath().getParent(), path.getFileName() + ".", ".bak");
                try {
                    Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException exception) {
                    Files.deleteIfExists(backup);
                    throw exception;
                }
                invalidOriginal = false;
            }
            try (Writer writer = Files.newBufferedWriter(
                    temporary,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE)) {
                GSON.toJson(values, writer);
            }
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } catch (IOException exception) {
            LOGGER.warn("Could not save Cave Dust configuration to {}", path, exception);
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
                // The next successful save will replace the temporary file.
            }
        }
    }

    public boolean toggleEnabled() {
        caveDustEnabled = !caveDustEnabled;
        dirty = true;
        return caveDustEnabled;
    }

    public boolean enabled() { return caveDustEnabled; }
    public boolean seaLevelCheck() { return seaLevelCheck; }
    public boolean superflatEnabled() { return superFlatStatus; }
    public boolean respectVanillaParticleSetting() { return respectVanillaParticleSetting; }
    public int width() { return width; }
    public float upperLimit() { return upperLimit; }
    public float lowerLimit() { return lowerLimit; }
    public int particleMultiplier() { return particleMultiplier; }

    public void setParticleMultiplier(int value) {
        int safeValue = clamp(value, 1, 100);
        if (particleMultiplier != safeValue) {
            particleMultiplier = safeValue;
            dirty = true;
        }
    }

    public void setWidth(int value) {
        int safeValue = clamp(value, 1, 50);
        if (width != safeValue) {
            width = safeValue;
            dirty = true;
        }
    }

    public T particle() {
        if (isLocalParticle(newId)) {
            return null;
        }
        if (selectedParticle != null) {
            return selectedParticle;
        }

        T options = resolveParticle(newId);
        if (options != null) {
            selectedParticle = options;
            return selectedParticle;
        }

        LOGGER.warn("Unknown or parameterized particle '{}'; falling back to {}", newId, DEFAULT_PARTICLE_ID);
        selectDefaultParticle();
        invalidOriginal = true;
        return null;
    }

    public String particleName() {
        return newId;
    }

    public void iterateParticle() {
        for (int attempts = 0; attempts < particleIds.size(); attempts++) {
            listNumber = (listNumber + 1) % particleIds.size();
            String candidate = particleIds.get(listNumber);
            T options = resolveParticle(candidate);
            if (isLocalParticle(candidate) || options != null) {
                newId = candidate;
                selectedParticle = options;
                dirty = true;
                return;
            }
        }

        selectDefaultParticle();
        dirty = true;
    }

    public void reset() {
        applyDefaults();
        dirty = true;
    }

    private void applyDefaults() {
        width = 10;
        caveDustEnabled = true;
        seaLevelCheck = true;
        superFlatStatus = false;
        respectVanillaParticleSetting = true;
        upperLimit = 64.0F;
        lowerLimit = -64.0F;
        particleMultiplier = 14;
        selectDefaultParticle();
    }

    private boolean sanitize() {
        int previousWidth = width;
        int previousMultiplier = particleMultiplier;
        float previousLowerLimit = lowerLimit;
        float previousUpperLimit = upperLimit;
        String previousId = newId;

        width = clamp(width, 1, 50);
        particleMultiplier = clamp(particleMultiplier, 1, 100);
        if (!Float.isFinite(lowerLimit) || !Float.isFinite(upperLimit) || upperLimit <= lowerLimit) {
            lowerLimit = -64.0F;
            upperLimit = 64.0F;
        }
        if (particleIds.isEmpty()) {
            throw new IllegalStateException("The particle registry is empty");
        }

        int configuredIndex = indexOfParticle(newId);
        if (configuredIndex >= 0 && (isLocalParticle(newId) || resolveParticle(newId) != null)) {
            listNumber = configuredIndex;
        } else {
            selectDefaultParticle();
        }
        return width != previousWidth
                || particleMultiplier != previousMultiplier
                || Float.compare(lowerLimit, previousLowerLimit) != 0
                || Float.compare(upperLimit, previousUpperLimit) != 0
                || !java.util.Objects.equals(newId, previousId);
    }

    private T resolveParticle(String id) {
        try {
            return resolver.apply(id);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static boolean isLocalParticle(String id) {
        return MOTE_PARTICLE_ID.equals(id) || PLUME_PARTICLE_ID.equals(id);
    }

    private int indexOfParticle(String id) {
        if (id != null) {
            for (int index = 0; index < particleIds.size(); index++) {
                if (particleIds.get(index).equals(id)) {
                    return index;
                }
            }
        }
        return -1;
    }

    private void selectDefaultParticle() {
        newId = DEFAULT_PARTICLE_ID;
        selectedParticle = null;
        int defaultIndex = indexOfParticle(DEFAULT_PARTICLE_ID);
        listNumber = Math.max(defaultIndex, 0);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private <T> T read(JsonObject values, String key, T fallback, Function<JsonPrimitive, T> converter) {
        if (!values.has(key)) {
            return fallback;
        }
        try {
            return converter.apply(values.get(key).getAsJsonPrimitive());
        } catch (RuntimeException exception) {
            LOGGER.warn("Invalid Cave Dust option '{}'; keeping other values", key);
            invalidOriginal = true;
            return fallback;
        }
    }

    private static int integer(JsonPrimitive value) {
        return value.getAsBigDecimal().intValueExact();
    }

    private static float decimal(JsonPrimitive value) {
        float parsed = value.getAsFloat();
        if (!Float.isFinite(parsed)) {
            throw new IllegalArgumentException("Expected a finite number");
        }
        return parsed;
    }

    private static boolean bool(JsonPrimitive value) {
        if (value.isBoolean()) {
            return value.getAsBoolean();
        }
        String text = value.getAsString();
        if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) {
            return Boolean.parseBoolean(text);
        }
        throw new IllegalArgumentException("Expected a boolean");
    }

    private static String string(JsonPrimitive value) {
        if (!value.isString()) {
            throw new IllegalArgumentException("Expected a string");
        }
        return value.getAsString();
    }
}
