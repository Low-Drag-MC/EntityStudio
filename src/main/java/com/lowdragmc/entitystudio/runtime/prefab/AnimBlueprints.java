package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Animation Blueprints written in Java ({@link AnimBlueprintSource}: a pose graph assembled with
 * {@code AnimGraphBuilder} and an Event Graph in Java), named by id from a prefab as a blueprint file is.
 *
 * <p>Registered in common setup on both sides: a component resolves its blueprint as it starts, and a client that
 * missed it renders the bind pose while the server thinks the character is animating.
 *
 * <p>Code, not a blueprint file: listed in the editor, and asked by the component before the library.
 */
public final class AnimBlueprints {

    private static final AssetRegistry<AnimBlueprintSource> REGISTRY = AssetRegistry.listing(ESAssetKinds.BLUEPRINT);

    private AnimBlueprints() {}

    /**
     * The source is asked for a graph per rebuild, not once: a host may ask again with a different root motion mode,
     * which is a different graph. Registering twice under one id keeps the first.
     */
    public static AnimBlueprintSource register(String id, AnimBlueprintSource source) {
        return REGISTRY.register(id, source);
    }

    public static AnimBlueprintSource register(ResourceLocation id, AnimBlueprintSource source) {
        return REGISTRY.register(id, source);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    /** The source under this reference, or null: then it is a blueprint file. */
    @Nullable
    public static AnimBlueprintSource get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
