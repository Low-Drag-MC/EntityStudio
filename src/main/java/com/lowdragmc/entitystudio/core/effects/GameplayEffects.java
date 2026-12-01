package com.lowdragmc.entitystudio.core.effects;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * Effects registered from Java, by name — so that whatever refers to an effect by name resolves one written in Java:
 * an ability's cost and cooldown ({@code AbilitySettings}), a formula's conditional effects, an effect's additional
 * and overflow effects, what an attack window applies ({@code AttackActions.effects}), what an incoming hit is run
 * through ({@code AbilitySystemComponent.incomingDamageEffect}).
 *
 * <p>Registry first, library second, like every other kind
 * ({@link com.lowdragmc.entitystudio.core.attributes.AttributeSets#register}, {@code GameplayAbilities.register},
 * {@link Executions#register}, {@code VanillaRule.register}): a file dropped into a pack must not silently take over
 * behaviour a mod registered under that name.
 *
 * <p>An effect is data, so this holds definitions rather than factories — unlike {@code GameplayAbilities}, which
 * takes a {@code Supplier} because an ability has per-cast state.
 *
 * <p>When the built-in ones are here: EntityStudio registers them ({@code StandardEffects}), with the standard tags and
 * teams, in work its common setup queues ({@code FMLCommonSetupEvent.enqueueWork}), not as the setup event runs. Every
 * mod's setup runs in parallel before any queued work, so another mod's setup body that asks {@link #def} for
 * {@code es:healing} gets null. Ask from your own queued work, with your mod ordered after {@code es}, or when the
 * effect is first used.
 */
public final class GameplayEffects {

    private static final Map<String, EffectDef> REGISTERED = new ConcurrentHashMap<>();

    private GameplayEffects() {}

    /**
     * Registers one, replacing any earlier registration of the same name. The name is lower-cased ({@link EffectDef#idOf}),
     * so {@code es:Poison} and {@code es:poison} are one. (Ability sets and the asset kinds registered through their own
     * classes keep the first registration instead, and match the id as written.)
     *
     * @return the definition, so a caller can register and use it in one expression
     */
    public static EffectDef register(EffectDef def) {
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
