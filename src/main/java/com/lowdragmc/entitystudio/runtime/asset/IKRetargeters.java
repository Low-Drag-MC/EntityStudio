package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * {@link IKRetargeter} assets registered from Java — usable by id anywhere an editor-created {@code es_ik_retargeter}
 * file would be (including {@code RetargetClipNode} and the editor's {@code registered} folder).
 */
public final class IKRetargeters {

    private static final AssetRegistry<IKRetargeter> REGISTRY = AssetRegistry.of(ESAssetKinds.IK_RETARGETER);

    private IKRetargeters() {}

    public static IKRetargeter register(String id, IKRetargeter retargeter) {
        return REGISTRY.register(id, retargeter);
    }

    public static IKRetargeter register(ResourceLocation id, IKRetargeter retargeter) {
        return REGISTRY.register(id, retargeter);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static IKRetargeter get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
