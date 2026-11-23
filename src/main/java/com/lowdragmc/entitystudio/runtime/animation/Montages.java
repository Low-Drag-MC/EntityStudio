package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Montages made in Java, named by id wherever a montage file would be. A registered montage is shared and must not
 * change; registering twice keeps the first.
 */
public final class Montages {

    private static final AssetRegistry<Montage> REGISTRY = AssetRegistry.of(ESAssetKinds.MONTAGE);

    private Montages() {}

    public static Montage register(String id, Montage montage) {
        return REGISTRY.register(id, montage);
    }

    public static Montage register(ResourceLocation id, Montage montage) {
        return REGISTRY.register(id, montage);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static Montage get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
