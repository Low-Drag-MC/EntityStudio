package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Input actions made in Java, named by id wherever an action file would be. The mod's own are registered here by
 * {@link BuiltinInputs}.
 *
 * <p>A registered action is shared and must not change: the input runtime tells an edit by identity, and a fresh copy
 * per lookup would rebuild the action, timers and all, every frame. Registering twice keeps the first.
 */
public final class InputActions {

    private static final AssetRegistry<InputActionDef> REGISTRY = AssetRegistry.of(ESAssetKinds.INPUT_ACTION);

    private InputActions() {}

    public static InputActionDef register(String id, InputActionDef action) {
        return REGISTRY.register(id, action);
    }

    public static InputActionDef register(ResourceLocation id, InputActionDef action) {
        return REGISTRY.register(id, action);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static InputActionDef get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
