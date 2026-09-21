package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where an effect or an ability comes from: the registry first, then that body's own library.</b>
 *
 * <p>One place, because there are three askers — {@code AbilitySystemComponent} for the effects and
 * abilities a body is granted, {@code EsEffectNodes} for the ones a graph names, and whatever asks
 * next. They have to agree about what {@code es:damage} is, and a reference that resolved for one
 * and not another would be an effect that exists in Java, exists on the graph, and is missing in the
 * third place with nothing said about it.
 *
 * <p>It is the shape {@code InputAssets} already had for the input kinds; effects and abilities were
 * the two that had it copied out by hand instead, once per caller, with the reasoning restated each
 * time.
 *
 * <h2>⚠️⚠️ Registry first, and the library is per <i>tree</i></h2>
 *
 * <p>The registry is global and lives in code. The library is <b>the asking body's own</b>, which is
 * why this takes a tree rather than being a lookup of its own: the same reference can be a different
 * asset on two bodies, and which body is asking is a decision the caller makes, not this class.
 *
 * <p>⚠️⚠️⚠️ <b>It must be the SOURCE's tree, never the receiver's.</b> An effect resolved through
 * whoever is being hit means "who you attack decides whether your attack exists" — a mod's own
 * damage effect works against its own bodies and vanishes against a vanilla zombie, silently. That
 * bug shipped twice (M2 for the node, M3a for the effects an effect brings with it), which is why it
 * is written here rather than at any of the call sites.
 */
public final class GameplayAssets {

    private GameplayAssets() {
    }

    /** The effect a reference names, or null when neither route has it. */
    @Nullable
    public static EffectDef effect(@Nullable PrefabInstance tree, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        EffectDef written = GameplayEffects.def(ref);
        if (written != null) {
            return written;
        }
        return tree == null ? null : tree.assets().effect(ref);
    }

    /** The same, asking {@code system}'s own tree. */
    @Nullable
    public static EffectDef effect(@Nullable AbilitySystemComponent system, @Nullable String ref) {
        return effect(treeOf(system), ref);
    }

    /** The ability a reference names, or null when neither route has it. */
    @Nullable
    public static AbilityDef ability(@Nullable PrefabInstance tree, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        AbilityDef written = GameplayAbilities.def(ref);
        if (written != null) {
            return written;
        }
        return tree == null ? null : tree.assets().ability(ref);
    }

    /** The same, asking {@code system}'s own tree. */
    @Nullable
    public static AbilityDef ability(@Nullable AbilitySystemComponent system, @Nullable String ref) {
        return ability(treeOf(system), ref);
    }

    /** ⚠️ Null all the way down: a component not yet on a tree is the ordinary state during loading. */
    @Nullable
    private static PrefabInstance treeOf(@Nullable AbilitySystemComponent system) {
        if (system == null || system.owner() == null) {
            return null;
        }
        return system.owner().tree();
    }
}
