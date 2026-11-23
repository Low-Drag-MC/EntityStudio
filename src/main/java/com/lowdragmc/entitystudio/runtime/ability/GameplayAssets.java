package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Where an effect, an ability or an attribute set comes from: the registry first, then the asking body's own library.
 *
 * <p>The registries are a source every library asks before its own ({@link #REGISTRIES}, see
 * {@link ESAssets}), so every asker agrees what {@code es:damage} is, and a project cannot shadow
 * {@code es:vitals} with a file of that name (doc 33 §8 Q2).
 *
 * <p>The source's library, never the receiver's — which is why {@link #get} takes the system doing the applying.
 * Resolved through whoever is hit, a mod's own damage effect would work against its own bodies and silently vanish
 * against a vanilla zombie.
 */
public final class GameplayAssets {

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

        /**
         * And the calculations registered in Java ({@link Executions}): code rather than a calculation graph, so
         * listed but never handed over — the editor shows each as an entry that describes it.
         */
        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            if (kind == ESAssetKinds.EFFECT) {
                return GameplayEffects.all();
            }
            if (kind == ESAssetKinds.ABILITY) {
                return GameplayAbilities.all();
            }
            if (kind == ESAssetKinds.ATTRIBUTE_SET) {
                return AttributeSets.all().stream().map(AttributeSetDef::id).toList();
            }
            return kind == ESAssetKinds.CALCULATION ? Executions.all() : List.of();
        }
    };

    private GameplayAssets() {}

    /**
     * The registry's spelling of a reference — the bare id. A picker stores what the resource browser calls a built-in
     * ({@code built-in(registered:es:damage)}); unwrapped here rather than in the picker, so both spellings resolve, a
     * dedicated server's included.
     */
    public static String registryId(String ref) {
        return RegistryRefs.bareId(ref);
    }

    /**
     * {@code kind}'s asset as {@code system}'s body resolves it: the registries, then its tree's
     * library. A system not yet on a tree — the ordinary state during loading — has the registries.
     */
    @Nullable
    public static <T> T get(ESAssetKind<T> kind, @Nullable AbilitySystemComponent system, @Nullable String ref) {
        PrefabInstance tree =
                system == null || system.owner() == null ? null : system.owner().tree();
        return (tree == null ? ESAssets.NONE : tree.assets()).get(kind, ref);
    }
}
