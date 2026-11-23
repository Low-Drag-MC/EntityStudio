package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Animation clips made in Java — read from a model a mod carries in its jar, or keyed in code — named by id wherever
 * an imported clip would be. A registered clip is shared and must not change; registering twice keeps the first.
 */
public final class Clips {

    private static final AssetRegistry<Clip> REGISTRY = AssetRegistry.of(ESAssetKinds.CLIP);

    private Clips() {}

    public static Clip register(String id, Clip clip) {
        return REGISTRY.register(id, clip);
    }

    public static Clip register(ResourceLocation id, Clip clip) {
        return REGISTRY.register(id, clip);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static Clip get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
