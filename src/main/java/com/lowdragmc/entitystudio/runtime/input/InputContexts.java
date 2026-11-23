package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Input contexts made in Java, named by id wherever a context file would be. The mod's own are registered here by
 * {@link BuiltinInputs}. A registered context is shared and must not change; registering twice keeps the first.
 */
public final class InputContexts {

    private static final AssetRegistry<InputContextDef> REGISTRY = AssetRegistry.of(ESAssetKinds.INPUT_CONTEXT);

    private InputContexts() {}

    public static InputContextDef register(String id, InputContextDef context) {
        return REGISTRY.register(id, context);
    }

    public static InputContextDef register(ResourceLocation id, InputContextDef context) {
        return REGISTRY.register(id, context);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static InputContextDef get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
