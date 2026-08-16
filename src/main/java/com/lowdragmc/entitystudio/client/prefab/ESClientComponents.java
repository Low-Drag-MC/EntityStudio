package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstanceComponent;

/**
 * Registers the component types that need client rendering or the asset library.
 *
 * <p>The registry itself lives in {@code runtime/prefab} and must not name these (design doc 17
 * §3): a prefab tree has to be instantiable by the runtime, while a mesh renderer inevitably
 * reaches into rendering. Registering on the way up is what keeps the dependency pointing the right
 * way — a registry that hard-codes its entries is one the layer below cannot use.
 *
 * <p><b>The type strings are a persistence contract.</b> An unregistered type is dropped silently
 * on load ({@code ESComponents.create} warns and returns null), so renaming one empties every saved
 * prefab that used it.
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
        ESComponents.register("skinned_mesh_renderer", SkinnedMeshRendererComponent::new);
        ESComponents.register("mesh_renderer", MeshRendererComponent::new);
        ESComponents.register("prefab_instance", PrefabInstanceComponent::new);
        ESComponents.register("animation", AnimationComponent::new);
        ESComponents.register("animation_blueprint", AnimationBlueprintComponent::new);
    }
}
