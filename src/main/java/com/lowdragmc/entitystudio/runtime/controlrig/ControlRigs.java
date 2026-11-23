package com.lowdragmc.entitystudio.runtime.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Control Rigs made in Java: a mod builds a {@link ControlRigDefinition} in code — its logic Java ({@code RigLogic})
 * or a graph built with {@code RigGraphBuilder} — registers it in common setup, and a Control Rig node or component
 * names it by its id, as it would a rig file.
 */
public final class ControlRigs {

    private static final AssetRegistry<ControlRigDefinition> REGISTRY = AssetRegistry.of(ESAssetKinds.CONTROL_RIG);

    private ControlRigs() {}

    /** Registering twice under one id keeps the first. */
    public static ControlRigDefinition register(String id, ControlRigDefinition definition) {
        return REGISTRY.register(id, definition);
    }

    public static ControlRigDefinition register(ResourceLocation id, ControlRigDefinition definition) {
        return REGISTRY.register(id, definition);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static ControlRigDefinition get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
