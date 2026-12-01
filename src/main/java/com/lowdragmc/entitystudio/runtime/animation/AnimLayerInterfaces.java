package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.ir.AnimLayerInterface;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Animation layer interfaces made in Java, named by id wherever an interface file would be — the built-in player's
 * ({@code PlayerAnimLayers}) among them. Registering twice keeps the first.
 */
public final class AnimLayerInterfaces {

    private static final AssetRegistry<AnimLayerInterface> REGISTRY =
            AssetRegistry.of(ESAssetKinds.ANIM_LAYER_INTERFACE);

    private AnimLayerInterfaces() {}

    public static AnimLayerInterface register(String id, AnimLayerInterface value) {
        return REGISTRY.register(id, value);
    }

    public static AnimLayerInterface register(ResourceLocation id, AnimLayerInterface value) {
        return REGISTRY.register(id, value);
    }

    @Nullable
    public static AnimLayerInterface get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
