package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Physical materials made in Java, named by id wherever a physical material file would be. A registered material is
 * shared and must not change; registering twice keeps the first.
 */
public final class PhysicalMaterials {

    private static final AssetRegistry<PhysicalMaterial> REGISTRY = AssetRegistry.of(ESAssetKinds.PHYSICAL_MATERIAL);

    private PhysicalMaterials() {}

    public static PhysicalMaterial register(String id, PhysicalMaterial material) {
        return REGISTRY.register(id, material);
    }

    public static PhysicalMaterial register(ResourceLocation id, PhysicalMaterial material) {
        return REGISTRY.register(id, material);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static PhysicalMaterial get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
