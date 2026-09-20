package com.lowdragmc.entitystudio.core.effects;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Effects registered from Java</b>, by name — the route an effect was missing.
 *
 * <h2>⚠️⚠️⚠️ Why this exists: it was the one asset kind with only one way in</h2>
 *
 * <p>Everything else in this layer has two routes and resolves <b>registry first, library second</b>:
 * an attribute set ({@link com.lowdragmc.entitystudio.core.attributes.AttributeSets#define}), an
 * ability ({@code GameplayAbilities.define}), a damage formula ({@link Executions#define}), a
 * vanilla rule ({@code VanillaRule.define}). An <b>effect</b> had only the asset, and that one gap
 * was enough to make "write the whole gameplay layer in Java" impossible — because almost everything
 * in this layer refers to an effect <b>by name</b>:
 *
 * <ul>
 *   <li>an ability's cost and cooldown ({@code AbilitySettings})</li>
 *   <li>a formula's conditional effects ({@code ConditionalEffect})</li>
 *   <li>an effect's own additional and overflow effects ({@code EffectComponents})</li>
 *   <li>what an attack window applies ({@code AttackNotify.effect})</li>
 *   <li>what an incoming hit is run through ({@code AbilitySystemComponent.incomingDamageEffect})</li>
 * </ul>
 *
 * <p>You could always <i>build</i> an {@link EffectDef} in Java and apply it directly. What you
 * could not do was give it a name that any of the above would resolve — so a project written in Java
 * still had to ship an {@code es_effect} file for every cost and every cooldown. That is not "Java
 * is a first-class route", it is "Java may do the parts nothing refers to".
 *
 * <p>⚠️ <b>Registry first</b>, like every other kind and for the same reason: a file dropped into a
 * pack must not silently take over behaviour a mod registered under that name.
 *
 * <p>⚠️⚠️ An effect is <b>data</b>, not behaviour, so this holds definitions rather than factories —
 * the opposite of {@code GameplayAbilities}, which takes a {@code Supplier} because an ability has
 * per-cast state. An {@link EffectDef} is immutable and shared; the per-application state is the
 * {@code ActiveEffect} the container makes from it.
 */
public final class GameplayEffects {

    private static final Map<String, EffectDef> REGISTERED = new ConcurrentHashMap<>();

    private GameplayEffects() {
    }

    /**
     * Registers one, replacing any earlier registration of the same name.
     *
     * @return the definition, so a caller can register and use it in one expression
     */
    public static EffectDef define(EffectDef def) {
        if (def == null || def.id().isEmpty()) {
            throw new IllegalArgumentException("an effect needs a name to be registered under");
        }
        REGISTERED.put(def.id(), def);
        return def;
    }

    public static boolean has(String id) {
        return id != null && REGISTERED.containsKey(EffectDef.idOf(id));
    }

    /** The effect registered under {@code ref}, or null — {@code ref} is case-folded, as always. */
    @Nullable
    public static EffectDef def(String ref) {
        return ref == null ? null : REGISTERED.get(EffectDef.idOf(ref));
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
     * <p>⚠️ Unlike {@link Executions#resetForTests} there is nothing to put back: this registry
     * ships empty, because the framework itself names no effect. Every built-in <i>formula</i> is an
     * execution; an effect is always somebody's content.
     */
    public static void resetForTests() {
        REGISTERED.clear();
    }
}
