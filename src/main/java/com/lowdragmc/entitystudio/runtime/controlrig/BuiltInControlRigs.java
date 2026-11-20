package com.lowdragmc.entitystudio.runtime.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Control Rigs written in Java, addressed like any other: what {@code BuiltInBlueprints} does for Animation
 * Blueprints. A mod builds a {@link ControlRigDefinition} in code, registers it under an id in common setup, and a
 * Control Rig node or component names it by that id.
 *
 * <p>A registered id shadows a file of the same name, deliberately: the id is a name something relies on.
 */
public final class BuiltInControlRigs {

    private static final Map<ResourceLocation, ControlRigDefinition> BY_ID = new LinkedHashMap<>();

    /** The registry as an asset source, asked before any library's files. */
    public static final AssetSource SOURCE = AssetSource.of(ESAssetKinds.CONTROL_RIG, BuiltInControlRigs::get);

    private BuiltInControlRigs() {}

    /** Registering twice under one id keeps the first, so a class initialiser that runs twice changes nothing. */
    public static synchronized void register(ResourceLocation id, ControlRigDefinition definition) {
        BY_ID.putIfAbsent(id, definition);
    }

    /**
     * The rig registered under this reference, or null. Parsed as a {@link ResourceLocation}, so a file reference
     * (whose brackets a resource location cannot hold) is never found here.
     */
    @Nullable
    public static synchronized ControlRigDefinition get(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(ref);
        return id == null ? null : BY_ID.get(id);
    }

    /** Every registered id, in registration order: what the editor offers beside the file library. */
    public static synchronized List<ResourceLocation> ids() {
        return List.copyOf(BY_ID.keySet());
    }
}
