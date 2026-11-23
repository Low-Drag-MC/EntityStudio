package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Physics assets made in Java, named by id wherever a physics asset file would be. A registered asset is shared and
 * must not change; registering twice keeps the first.
 */
public final class PhysicsAssets {

    private static final AssetRegistry<PhysicsAsset> REGISTRY = AssetRegistry.of(ESAssetKinds.PHYSICS_ASSET);

    private PhysicsAssets() {}

    public static PhysicsAsset register(String id, PhysicsAsset asset) {
        return REGISTRY.register(id, asset);
    }

    public static PhysicsAsset register(ResourceLocation id, PhysicsAsset asset) {
        return REGISTRY.register(id, asset);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static PhysicsAsset get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
