package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Skeletons made in Java — read from a model a mod carries in its jar, or built in code — named by id wherever an
 * imported skeleton would be. A registered skeleton is shared and must not change; registering twice keeps the first.
 */
public final class Skeletons {

    private static final AssetRegistry<Skeleton> REGISTRY = AssetRegistry.of(ESAssetKinds.SKELETON);

    private Skeletons() {}

    public static Skeleton register(String id, Skeleton skeleton) {
        return REGISTRY.register(id, skeleton);
    }

    public static Skeleton register(ResourceLocation id, Skeleton skeleton) {
        return REGISTRY.register(id, skeleton);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static Skeleton get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
