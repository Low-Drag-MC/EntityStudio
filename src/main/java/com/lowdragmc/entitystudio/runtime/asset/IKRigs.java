package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * {@link IKRig} assets registered from Java — usable by id anywhere an editor-created {@code es_ik_rig} file would be
 * (both in {@link IKRetargeters} and in the editor's {@code registered} folder).
 */
public final class IKRigs {

    private static final AssetRegistry<IKRig> REGISTRY = AssetRegistry.of(ESAssetKinds.IK_RIG);

    private IKRigs() {}

    public static IKRig register(String id, IKRig rig) {
        return REGISTRY.register(id, rig);
    }

    public static IKRig register(ResourceLocation id, IKRig rig) {
        return REGISTRY.register(id, rig);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static IKRig get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
