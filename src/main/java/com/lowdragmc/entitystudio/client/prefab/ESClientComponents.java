package com.lowdragmc.entitystudio.client.prefab;

/**
 * Which component types this side knows how to <b>draw</b>.
 *
 * <p>The counterpart to {@code ESCommonComponents}, which says what the types <i>are</i> and runs on
 * both sides. This one only exists where there is a screen, and it registers no component types at
 * all — a component is the same class on a dedicated server, and drawing is a separate object
 * ({@link IPrefabDrawer}) keyed by the same type string.
 *
 * <p>That is the whole of the client/server split for the prefab layer: one registry of what things
 * are, one registry of how to draw them, and no class that has to be two things at once.
 */
public final class ESClientComponents {

    private static boolean registered;

    private ESClientComponents() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PrefabDrawers.register("mesh_renderer", MeshDrawer.INSTANCE);
        PrefabDrawers.register("skinned_mesh_renderer", SkinnedMeshDrawer.INSTANCE);
    }
}
