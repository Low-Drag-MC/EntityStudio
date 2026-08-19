package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Kinds of mover, by name — for movers that are <b>not</b> on a prefab tree.
 *
 * <p><b>Its original reason is gone.</b> This was written when design doc 16 §4.1 said the server
 * never touches an asset, so a mover's numbers could not come from a {@code .esprefab} without the
 * entity either standing still on a dedicated server or the server starting to parse prefabs. The
 * server holds a tree and reads component NBT since the side-split, so a mover on a tree gets its
 * numbers the ordinary way and never comes through here.
 *
 * <p>What is left is the case that has no tree: {@code StudioEntity} holds a
 * {@link com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent} directly and
 * persists an id rather than the component, so it still needs somewhere for that id to mean
 * something. Only {@link #HUMANOID} is registered and it is the defaults, which makes this thin
 * enough to be worth revisiting: the honest end state is the entity serialising its component like
 * everything else, and this class disappearing.
 *
 * <p>Note it configures the <b>shared</b> settings only. Per-mode numbers now live on the modes, so
 * a profile that wanted to change a sprint multiplier could not — another reason it is on the way
 * out rather than on the way in.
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
