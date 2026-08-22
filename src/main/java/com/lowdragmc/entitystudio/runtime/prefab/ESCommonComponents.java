package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;

/**
 * Every component type there is. <b>All of them exist on both sides.</b>
 *
 * <p>There used to be a second, client-only registry, and on a dedicated server the difference was
 * destructive rather than merely absent: an unregistered type is dropped on load <i>and its data
 * discarded</i>, so a server that read a prefab and wrote it back removed every renderer in it. The
 * split was never about what a server can hold — a renderer is a fact about an object, and doc 17
 * §3' says the tree is entity data — it was about the fact that the renderer classes named client
 * types.
 *
 * <p>They no longer do. Drawing is a separate object in {@code PrefabDrawers} and advancing by the
 * display's clock is another in {@code PrefabAnimators}, both client-only registries keyed by the
 * same type string. So a component type is one entry here, on both sides, and what a given side
 * <i>does</i> with it is declared where that side lives.
 *
 * <p><b>The type strings are a persistence contract.</b> Renaming one empties every saved prefab
 * that used it.
 */
public final class ESCommonComponents {

    private static boolean registered;

    private ESCommonComponents() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        ESComponents.register("prefab_instance", PrefabInstanceComponent::new);
        ESComponents.register("skinned_mesh_renderer", SkinnedMeshRendererComponent::new);
        ESComponents.register("mesh_renderer", MeshRendererComponent::new);
        ESComponents.register("animation", AnimationComponent::new);
        ESComponents.register("animation_blueprint", AnimationBlueprintComponent::new);
        ESComponents.register("character_movement", CharacterMovementComponent::new);
        // Input producers. Both sides, including the keyboard one: it holds numbers and produces a
        // request, and the object that reads a KeyMapping is somewhere else entirely. Registering
        // it on the client alone would mean a dedicated server silently dropped the component — and
        // with it every object underneath, because a type it does not know is discarded on load.
        ESComponents.register(com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent.TYPE,
                com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent::new);
        ESComponents.register(com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent.TYPE,
                com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent::new);
    }
}
