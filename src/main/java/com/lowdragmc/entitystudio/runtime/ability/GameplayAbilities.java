package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The abilities a mod wrote in Java — the registry {@link GameplayAbility} implementations live in, and the Java half
 * of "an ability is an asset or a class".
 *
 * <p>The shape {@code Executions} and {@code CustomMagnitudes} use: a name rather than a class, so an ability granted
 * by reference works whether the reference names a file or a registration, and a body granted an ability from a mod
 * that is not installed says so and carries on.
 *
 * <p>Registry first, library second, as {@code Executions}: a file dropped into a pack must not silently take over
 * an ability the engine or another mod registered under that name.
 *
 * <p>The settings are registered with it: an ability's tags, cost and cooldown are Unreal's class defaults, set in a
 * C++ constructor — so a Java ability declares them here, with no companion asset.
 */
public final class GameplayAbilities {

    private record Registered(AbilityDef def, Supplier<GameplayAbility> factory) {}

    private static final Map<String, Registered> REGISTERED = new ConcurrentHashMap<>();

    private GameplayAbilities() {}

    /**
     * Registers one, replacing any earlier registration of the same name. The name is lower-cased
     * ({@link AbilityDef#idOf}). (Ability sets keep the first registration instead, and match the id as written.)
     *
     * @param factory a factory, not an instance, called as the ability's instancing policy says: once per
     *                activation for {@code InstancedPerExecution} (Unreal's default), so an ability may keep
     *                per-cast state in fields — and once more per grant, for the object the grant-time hooks are
     *                asked on (Unreal's class default object), on the server and on the owner's client; once per grant
     *                for {@code InstancedPerActor}, so its fields are kept between activations; and once per preload,
     *                on the game thread, for the object asked what it needs ({@link GameplayAbility#preload}). A
     *                stateless one can return the same object every time.
     * @return the definition, so that a caller granting it directly does not have to look it up
     */
    public static AbilityDef register(String id, AbilitySettings settings, Supplier<GameplayAbility> factory) {
        if (id == null || id.isEmpty() || factory == null) {
            throw new IllegalArgumentException("a Java ability needs a name and a factory");
        }
        // no graph: AbilityActivation asks the registry before it asks for one
        AbilityDef def = AbilityDef.of(id, null, settings == null ? AbilitySettings.NONE : settings);
        REGISTERED.put(def.id(), new Registered(def, factory));
        return def;
    }

    /** The commonest form: no tag gates, no cost, no cooldown. */
    public static AbilityDef register(String id, Supplier<GameplayAbility> factory) {
        return register(id, AbilitySettings.NONE, factory);
    }

    public static boolean has(String id) {
        return id != null && REGISTERED.containsKey(id.toLowerCase(Locale.ROOT));
    }

    /** The definition registered under {@code id}, or null — what a body granting it by name needs. */
    @Nullable
    public static AbilityDef def(String id) {
        Registered registered = id == null ? null : REGISTERED.get(id.toLowerCase(Locale.ROOT));
        return registered == null ? null : registered.def();
    }

    /**
     * A fresh instance — for one activation or one grant, as the policy says — or null when nothing is registered.
     *
     * <p>A registered factory that makes nothing throws, as one that breaks does: the name is the mod's, and null
     * would fall through to an asset of that name — the take-over the registry comes first to rule out.
     */
    @Nullable
    public static GameplayAbility create(String id) {
        Registered registered = id == null ? null : REGISTERED.get(id.toLowerCase(Locale.ROOT));
        if (registered == null) {
            return null;
        }
        GameplayAbility made = registered.factory().get();
        if (made == null) {
            throw new IllegalStateException("the factory registered for the ability '" + id + "' made nothing");
        }
        return made;
    }

    /** Every registered name, for a picker and for the debugger's reading. */
    public static List<String> all() {
        List<String> ids = new ArrayList<>(REGISTERED.keySet());
        ids.sort(String::compareTo);
        return ids;
    }

    /** Forgets everything — unlike {@code Executions.resetForTests} nothing is put back, as no ability ships in Java. */
    public static void resetForTests() {
        REGISTERED.clear();
    }
}
