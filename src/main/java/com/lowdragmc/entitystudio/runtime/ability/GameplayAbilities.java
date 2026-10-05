package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * <b>The abilities a mod wrote in Java</b> — the registry {@link GameplayAbility} implementations
 * live in, and the Java half of "an ability is an asset <i>or</i> a class".
 *
 * <p>The same shape {@code Executions} and {@code CustomMagnitudes} use, and deliberately so: a
 * <b>name</b> rather than a class, so an ability granted by reference works whether the reference
 * names a file or a registration, and a body granted an ability from a mod that is not installed
 * says so and carries on.
 *
 * <p>⚠️⚠️ <b>Registry first, library second</b> — the rule {@code Executions} already follows. A
 * file dropped into a pack must not be able to take over an ability the engine or another mod
 * registered under that name; the failure would be silent and would replace behaviour, not data.
 *
 * <p>⚠️ <b>The settings are registered with it.</b> An ability's tags, cost and cooldown are
 * Unreal's class defaults, which in C++ are set in the constructor — so a Java ability declares them
 * here rather than needing a companion asset. An ability that needed a file to say what it costs
 * would not really be written in Java.
 */
public final class GameplayAbilities {

    private record Registered(AbilityDef def, Supplier<GameplayAbility> factory) {
    }

    private static final Map<String, Registered> REGISTERED = new ConcurrentHashMap<>();

    private GameplayAbilities() {
    }

    /**
     * Registers one, replacing any earlier registration of the same name.
     *
     * @param factory ⚠️ a <b>factory</b>, not an instance, called as the ability's instancing policy says: once per
     *                activation for {@code InstancedPerExecution} (Unreal's default), so an ability may keep
     *                per-cast state in fields — and once more per grant, as it is given, for the object it is told it
     *                was given and taken away and asked whether to respond to an event on (Unreal's class default
     *                object), on the server and on the owner's client; once per grant for {@code InstancedPerActor},
     *                so its fields are kept between activations. A stateless one can return the same object every time
     *                and nothing here will mind.
     * @return the definition, so that a caller granting it directly does not have to look it up
     */
    public static AbilityDef define(String id, AbilitySettings settings,
                                    Supplier<GameplayAbility> factory) {
        if (id == null || id.isEmpty() || factory == null) {
            throw new IllegalArgumentException("a Java ability needs a name and a factory");
        }
        // ⚠️ No graph, and that is the whole point: AbilityActivation asks the registry before it
        // asks for one. An AbilityDef with a null graph used to mean "an ability that does nothing".
        AbilityDef def = AbilityDef.of(id, null, settings == null ? AbilitySettings.NONE : settings);
        REGISTERED.put(def.id(), new Registered(def, factory));
        return def;
    }

    /** The commonest form: no tag gates, no cost, no cooldown. */
    public static AbilityDef define(String id, Supplier<GameplayAbility> factory) {
        return define(id, AbilitySettings.NONE, factory);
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
     * <p>⚠️ A factory registered under the name that makes nothing throws, as one that breaks does: the name is the
     * mod's, and null used to fall through to an asset of that name — the take-over the registry comes first to rule
     * out — or to "nothing to run", and an instance its next making did give was then one never told it was given.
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

    /**
     * Forgets everything.
     *
     * <p>⚠️ Unlike {@code Executions.resetForTests} there is nothing to put back: no ability ships
     * in Java, so an empty registry is this one's honest starting state.
     */
    public static void resetForTests() {
        REGISTERED.clear();
    }
}
