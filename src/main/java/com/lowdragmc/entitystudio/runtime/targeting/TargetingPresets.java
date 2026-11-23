package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Targeting presets made in Java, named by id wherever a targeting preset file would be. A registered preset is shared
 * and must not change; registering twice keeps the first.
 */
public final class TargetingPresets {

    private static final AssetRegistry<TargetingPreset> REGISTRY = AssetRegistry.of(ESAssetKinds.TARGETING_PRESET);

    private TargetingPresets() {}

    public static TargetingPreset register(String id, TargetingPreset preset) {
        return REGISTRY.register(id, preset);
    }

    public static TargetingPreset register(ResourceLocation id, TargetingPreset preset) {
        return REGISTRY.register(id, preset);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static TargetingPreset get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
