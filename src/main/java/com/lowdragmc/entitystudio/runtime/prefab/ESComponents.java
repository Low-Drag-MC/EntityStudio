package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Component type registry: serialization dispatch, and the source of the Inspector's
 * "Add Component" menu ({@code ESObjectInspector}).
 *
 * <p><b>Empty until something registers into it.</b> The registry cannot name its own
 * implementations: renderer components have to touch client rendering and the editor's asset
 * library, so they live above this layer and register themselves on the way up (design doc 17 §3).
 * A registry that hard-codes its entries is a registry the layer below cannot use.
 *
 * <p>Plain map for now; migrates to annotation scanning when other mods need to contribute types.
 */
public final class ESComponents {
    private static final Map<String, Supplier<ESComponent>> TYPES = new LinkedHashMap<>();

    private ESComponents() {
    }

    public static void register(String type, Supplier<ESComponent> factory) {
        TYPES.put(type, factory);
    }

    @Nullable
    public static ESComponent create(String type) {
        Supplier<ESComponent> factory = TYPES.get(type);
        if (factory == null) {
            EntityStudio.LOGGER.warn("Unknown component type '{}' — dropped on load", type);
            return null;
        }
        return factory.get();
    }

    public static Iterable<String> types() {
        return TYPES.keySet();
    }
}
