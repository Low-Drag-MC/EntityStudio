package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Cloths made in Java ({@code ClothAsset.create} on a mesh, masks set through the asset), named by id wherever a cloth
 * file would be. A registered cloth is shared and must not change; registering twice keeps the first.
 */
public final class ClothAssets {

    private static final AssetRegistry<ClothAsset> REGISTRY = AssetRegistry.of(ESAssetKinds.CLOTH);

    private ClothAssets() {}

    public static ClothAsset register(String id, ClothAsset asset) {
        return REGISTRY.register(id, asset);
    }

    public static ClothAsset register(ResourceLocation id, ClothAsset asset) {
        return REGISTRY.register(id, asset);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static ClothAsset get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
