package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;

/**
 * What this side does with a component type: <b>draw</b> it, and <b>advance</b> it.
 *
 * <p>The counterpart to {@code ESCommonComponents}, which says what the types <i>are</i> and runs on
 * both sides. This one only exists where there is a screen, and it registers no component types at
 * all — a component is the same class on a dedicated server. What it registers is the two things
 * only a screen has: how a type is <b>drawn</b> ({@link IPrefabDrawer}) and how it is advanced by
 * the <b>display's clock</b> ({@link IPrefabAnimator}), both keyed by the same
 * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType}.
 *
 * <p>That is the whole of the client/server split for the prefab layer: one registry of what things
 * are, two of what a client does with them, and no class that has to be two things at once.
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
        // ⚠️ Its own prerequisite, rather than trusting that FMLCommonSetupEvent fires before
        // FMLClientSetupEvent — which it does, but registering a drawer against a type nobody has
        // declared yet now THROWS rather than being quietly filed under a string nobody looks up.
        // Idempotent, so saying it here costs a boolean.
        com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents.register();
        // by type object, not by string: a typo used to mean "silently never drawn", and the two
        // registries could name a type this one does not have
        PrefabDrawers.register(ESComponents.of("mesh_renderer"), MeshDrawer.INSTANCE);
        PrefabDrawers.register(ESComponents.of("skinned_mesh_renderer"), SkinnedMeshDrawer.INSTANCE);
        PrefabAnimators.register(ESComponents.of("animation"), ClipAnimator.INSTANCE);
        PrefabAnimators.register(ESComponents.of("animation_blueprint"), BlueprintAnimator.INSTANCE);
    }
}
