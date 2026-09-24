package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where an effect, an ability or an attribute set comes from: the registry first, then the asking
 * body's own library.</b>
 *
 * <p>The registries are a source every library asks before its own ({@link #REGISTRIES}, see
 * {@link ESAssets}), so every asker agrees what {@code es:damage} is, and a project cannot shadow
 * {@code es:vitals} with a file of that name (doc 33 §8 Q2).
 *
 * <h2>⚠️⚠️⚠️ The SOURCE's library, never the receiver's</h2>
 *
 * <p>An effect resolved through whoever is being hit means "who you attack decides whether your
 * attack exists" — a mod's own damage effect works against its own bodies and vanishes against a
 * vanilla zombie, silently. That bug shipped twice (M2 for the node, M3a for the effects an effect
 * brings with it), which is why {@link #get} takes the system doing the applying.
 */
public final class GameplayAssets {

    /**
     * How the resource browser spells a built-in's path: {@code built-in(es:damage)}, from
     * {@code IResourcePath.getPathWithType}'s {@code "%s(%s)"}. Spelled out because
     * {@code BuiltinResourceProvider} is an editor class and this runs on a dedicated server.
     */
    private static final String BUILTIN_PREFIX = "built-in(";

    /** The registries, as the source every library asks first. */
    public static final AssetSource REGISTRIES = new AssetSource() {
        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.EFFECT) {
                return kind.cast(GameplayEffects.def(registryId(ref)));
            }
            if (kind == ESAssetKinds.ABILITY) {
                return kind.cast(GameplayAbilities.def(registryId(ref)));
            }
            return kind == ESAssetKinds.ATTRIBUTE_SET ? kind.cast(AttributeSets.get(registryId(ref))) : null;
        }
    };

    private GameplayAssets() {
    }

    /**
     * <b>The registry's spelling of a reference</b> — the bare id, however the field was filled in.
     *
     * <p>The registry's entries are also offered by the resource browser as built-ins, and a picker
     * stores what the browser calls one — {@code built-in(es:damage)}. Unwrapped here rather than in
     * the picker, so both spellings resolve, a dedicated server's included.
     */
    private static String registryId(String ref) {
        if (ref.startsWith(BUILTIN_PREFIX) && ref.endsWith(")")) {
            return ref.substring(BUILTIN_PREFIX.length(), ref.length() - 1);
        }
        return ref;
    }

    /**
     * {@code kind}'s asset as {@code system}'s body resolves it: the registries, then its tree's
     * library. A system not yet on a tree — the ordinary state during loading — has the registries.
     */
    @Nullable
    public static <T> T get(ESAssetKind<T> kind, @Nullable AbilitySystemComponent system, @Nullable String ref) {
        PrefabInstance tree = system == null || system.owner() == null ? null : system.owner().tree();
        return (tree == null ? ESAssets.NONE : tree.assets()).get(kind, ref);
    }
}
