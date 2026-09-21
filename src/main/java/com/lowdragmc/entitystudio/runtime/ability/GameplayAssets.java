package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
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

    /**
     * How the resource browser spells a built-in's path: {@code built-in(es:damage)}, from
     * {@code IResourcePath.getPathWithType}'s {@code "%s(%s)"}.
     *
     * <p>⚠️ Spelled out rather than imported, because {@code BuiltinResourceProvider} is an
     * <b>editor</b> class and this one runs on a dedicated server.
     */
    private static final String BUILTIN_PREFIX = "built-in(";

    private GameplayAssets() {
    }

    /**
     * <b>The registry's spelling of a reference</b> — which is the bare id, however the field that
     * holds it was filled in.
     *
     * <h2>⚠️⚠️⚠️ Why this exists</h2>
     *
     * <p>Because the registry's entries are <i>also</i> offered by the resource browser, so that an
     * author can pick a Java-registered effect from the same field as an authored one. A picker
     * stores what the browser calls it — {@code built-in(es:damage)} — and the registry is keyed by
     * {@code es:damage}.
     *
     * <p>Unwrapped <b>here</b> rather than in the picker, and that is the whole point: a picker that
     * stored the bare name would be storing something the <i>library</i> lookup cannot find, which
     * is exactly how materials resolve ({@code AssetLookup.findByRef}, no registry behind it). Doing
     * it on this side leaves every other kind alone and makes both spellings work — including on a
     * dedicated server, which has no browser and would otherwise have resolved a picked built-in to
     * nothing at all while the editor showed it correctly.
     */
    private static String registryId(String ref) {
        if (ref.startsWith(BUILTIN_PREFIX) && ref.endsWith(")")) {
            return ref.substring(BUILTIN_PREFIX.length(), ref.length() - 1);
        }
        return ref;
    }

    /** The effect a reference names, or null when neither route has it. */
    @Nullable
    public static EffectDef effect(@Nullable PrefabInstance tree, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        EffectDef written = GameplayEffects.def(registryId(ref));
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
        AbilityDef written = GameplayAbilities.def(registryId(ref));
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

    /**
     * The attribute set a reference names, or null when neither route has it.
     *
     * <p>⚠️⚠️ <b>The registry is first here for a reason of its own</b> (doc 33 §8 Q2): the sets the
     * framework itself reasons about live there, and a project must not be able to shadow
     * {@code es:vitals} with a file of that name.
     */
    @Nullable
    public static AttributeSetDef attributeSet(@Nullable PrefabInstance tree, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        AttributeSetDef written = AttributeSets.get(registryId(ref));
        if (written != null) {
            return written;
        }
        return tree == null ? null : tree.assets().attributeSet(ref);
    }

    /** The same, asking {@code system}'s own tree. */
    @Nullable
    public static AttributeSetDef attributeSet(@Nullable AbilitySystemComponent system,
                                               @Nullable String ref) {
        return attributeSet(treeOf(system), ref);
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
