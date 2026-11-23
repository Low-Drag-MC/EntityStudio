package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Materials made in Java, named by id wherever a material file would be. The mod registers its own here
 * ({@link RuntimeMaterials}). A registered material is shared and must not change; registering twice keeps the first.
 */
public final class Materials {

    private static final AssetRegistry<Material> REGISTRY = AssetRegistry.of(ESAssetKinds.MATERIAL);

    private Materials() {}

    public static Material register(String id, Material material) {
        return REGISTRY.register(id, material);
    }

    public static Material register(ResourceLocation id, Material material) {
        return REGISTRY.register(id, material);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static Material get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
