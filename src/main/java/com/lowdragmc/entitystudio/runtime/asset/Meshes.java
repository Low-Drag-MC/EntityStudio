package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Meshes made in Java — read from a model a mod carries in its jar, or built in code — named by id wherever an
 * imported mesh would be. A registered mesh is shared and must not change; registering twice keeps the first.
 */
public final class Meshes {

    private static final AssetRegistry<Mesh> REGISTRY = AssetRegistry.of(ESAssetKinds.MESH);

    private Meshes() {}

    public static Mesh register(String id, Mesh mesh) {
        return REGISTRY.register(id, mesh);
    }

    public static Mesh register(ResourceLocation id, Mesh mesh) {
        return REGISTRY.register(id, mesh);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static Mesh get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
