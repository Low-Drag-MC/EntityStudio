package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * Component types that exist on <b>both</b> sides.
 *
 * <p>Until now every type was registered from {@code FMLClientSetupEvent}, so on a dedicated server
 * {@code ESComponents} was empty — and an unregistered type is dropped silently on load
 * ({@code ESComponents.create} warns and returns null). That was harmless while the server never
 * loaded a prefab, and stops being harmless the moment a component carries something the server
 * decides: the first will be movement.
 *
 * <p>The split is by <i>what a component needs</i>, not by where its class happens to live. A
 * renderer needs the GPU and the asset library and belongs on the client alone; a nested prefab
 * reference is structure, and structure is the server's business too.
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
        ESComponents.register("character_movement",
                com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent::new);
        com.lowdragmc.entitystudio.runtime.movement.MovementProfiles.registerDefaults();
    }
}
