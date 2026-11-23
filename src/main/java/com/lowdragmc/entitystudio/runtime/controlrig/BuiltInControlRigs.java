package com.lowdragmc.entitystudio.runtime.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.runtime.prefab.CodeAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Control Rigs written in Java, addressed like any other: a mod builds a {@link ControlRigDefinition} in code,
 * registers it under an id in common setup, and a Control Rig node or component names it by that id. The editor lists
 * it in the Control Rigs page's {@code registered} folder.
 *
 * <p>{@link CodeAssets}, typed: its rules hold — a registered id shadows a file of the same name, registering twice
 * keeps the first, and both the bare id and the panel's spelling resolve.
 */
public final class BuiltInControlRigs {

    private BuiltInControlRigs() {}

    public static void register(ResourceLocation id, ControlRigDefinition definition) {
        CodeAssets.register(ESAssetKinds.CONTROL_RIG, id, definition);
    }

    /** The rig registered under this reference, or null. */
    @Nullable
    public static ControlRigDefinition get(@Nullable String ref) {
        return CodeAssets.get(ESAssetKinds.CONTROL_RIG, ref);
    }

    /** Every registered id, in registration order. */
    public static List<String> ids() {
        return CodeAssets.ids(ESAssetKinds.CONTROL_RIG);
    }
}
