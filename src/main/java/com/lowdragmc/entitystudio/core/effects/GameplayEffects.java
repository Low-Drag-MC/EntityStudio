package com.lowdragmc.entitystudio.core.effects;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Effects registered from Java, by name — so that whatever refers to an effect by name resolves one written in Java:
 * an ability's cost and cooldown ({@code AbilitySettings}), a formula's conditional effects, an effect's additional
 * and overflow effects, what an attack window applies ({@code AttackNotify.effect}), what an incoming hit is run
 * through ({@code AbilitySystemComponent.incomingDamageEffect}).
 *
 * <p>⚠️ Registry first, library second, like every other kind
 * ({@link com.lowdragmc.entitystudio.core.attributes.AttributeSets#define}, {@code GameplayAbilities.define},
 * {@link Executions#define}, {@code VanillaRule.define}): a file dropped into a pack must not silently take over
 * behaviour a mod registered under that name.
 *
 * <p>An effect is data, so this holds definitions rather than factories — unlike {@code GameplayAbilities}, which
 * takes a {@code Supplier} because an ability has per-cast state.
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
}
