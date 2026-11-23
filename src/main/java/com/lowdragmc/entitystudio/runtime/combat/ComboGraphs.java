package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Combo graphs made in Java, named by id wherever a combo graph file would be. A registered graph is shared and must
 * not change; registering twice keeps the first.
 */
public final class ComboGraphs {

    private static final AssetRegistry<ComboGraph> REGISTRY = AssetRegistry.of(ESAssetKinds.COMBO_GRAPH);

    private ComboGraphs() {}

    public static ComboGraph register(String id, ComboGraph graph) {
        return REGISTRY.register(id, graph);
    }

    public static ComboGraph register(ResourceLocation id, ComboGraph graph) {
        return REGISTRY.register(id, graph);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static ComboGraph get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
