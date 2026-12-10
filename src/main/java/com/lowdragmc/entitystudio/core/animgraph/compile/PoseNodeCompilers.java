package com.lowdragmc.entitystudio.core.animgraph.compile;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * The pose nodes other mods add to the Animation Blueprint, by type id — how a mod adds one without touching the
 * compiler, as {@code NativeFunctions} is for a value node. ES's own nodes are compiled by the compiler itself and are
 * not here.
 *
 * <p>An id is {@code namespace:path}, which no id of ES's own is ({@link NodeTypeIds}), so the two cannot collide.
 * Register on both sides before a blueprint loads (common setup): a server compiles the blueprints its bodies run too.
 * Registering an id again replaces the compiler, as registering a function again does.
 */
public final class PoseNodeCompilers {

    private static final Map<String, PoseNodeCompiler> COMPILERS = new ConcurrentHashMap<>();

    private PoseNodeCompilers() {}

    public static void register(String typeId, PoseNodeCompiler compiler) {
        if (typeId == null || typeId.indexOf(':') <= 0 || typeId.indexOf(':') == typeId.length() - 1) {
            throw new IllegalArgumentException("a pose node added by a mod is namespace:path, not " + typeId);
        }
        COMPILERS.put(typeId, compiler);
    }

    /** For a test that registered one, so the next run starts without it. */
    public static void unregister(String typeId) {
        COMPILERS.remove(typeId);
    }

    @Nullable
    public static PoseNodeCompiler get(String typeId) {
        return COMPILERS.get(typeId);
    }
}
