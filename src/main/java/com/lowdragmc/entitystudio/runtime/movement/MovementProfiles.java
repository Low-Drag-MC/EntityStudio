package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Kinds of mover, by name — <b>and the reason the server can move things without reading an
 * asset</b>.
 *
 * <p>Design doc 16 §4.1 says the server never touches assets, and a movement component whose
 * numbers lived only in a {@code .esprefab} would break that on the first tick: the entity would
 * either not move on a dedicated server, or the server would start parsing prefabs. So a mover
 * carries a profile <i>id</i>, which is a string, and the numbers behind it are registered in code
 * on both sides.
 *
 * <p>The prefab is still where they are authored — the component's {@link MoveSettings} are ordinary
 * annotated fields with an inspector — but what crosses to the server is the id.
 *
 * <p>Registered from common setup, so both sides agree; keyed by string, never by registration
 * order, because mod load order is not guaranteed to match and an index that differed between sides
 * would silently simulate an entity as something else.
 */
public final class MovementProfiles {

    /** Vanilla-ish biped: walks at 4.317, jumps 0.42/tick, one jump. */
    public static final String HUMANOID = "es:humanoid";

    private static final Map<String, Supplier<MoveSettings>> PROFILES = new LinkedHashMap<>();
    private static boolean registered;

    private MovementProfiles() {
    }

    public static void register(String id, Supplier<MoveSettings> settings) {
        PROFILES.put(id, settings);
    }

    /**
     * @return the profile's settings, or vanilla-ish defaults with a warning when nothing registered
     *         that id — a mover referring to a profile this installation lacks should walk oddly,
     *         not fail to exist
     */
    public static MoveSettings create(String id) {
        Supplier<MoveSettings> supplier = PROFILES.get(id);
        if (supplier == null) {
            EntityStudio.LOGGER.warn("unknown movement profile '{}' — using defaults", id);
            return MoveSettings.defaults();
        }
        return supplier.get();
    }

    public static boolean has(String id) {
        return PROFILES.containsKey(id);
    }

    public static Iterable<String> ids() {
        return PROFILES.keySet();
    }

    public static void registerDefaults() {
        if (registered) {
            return;
        }
        registered = true;
        register(HUMANOID, MoveSettings::defaults);
    }
}
