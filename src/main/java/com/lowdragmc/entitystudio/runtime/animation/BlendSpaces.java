package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Blend spaces made in Java, named by id wherever a blend space file would be. A registered blend space is shared and
 * must not change; registering twice keeps the first.
 */
public final class BlendSpaces {

    private static final AssetRegistry<BlendSpace> REGISTRY = AssetRegistry.of(ESAssetKinds.BLEND_SPACE);

    private BlendSpaces() {}

    public static BlendSpace register(String id, BlendSpace blendSpace) {
        return REGISTRY.register(id, blendSpace);
    }

    public static BlendSpace register(ResourceLocation id, BlendSpace blendSpace) {
        return REGISTRY.register(id, blendSpace);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static BlendSpace get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
