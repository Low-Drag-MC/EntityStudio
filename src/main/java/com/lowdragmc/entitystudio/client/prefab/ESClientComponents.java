package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;

/**
 * What this side does with a component type: <b>draw</b> it, and <b>depict</b> it.
 *
 * <p>The counterpart to {@code ESCommonComponents}, which says what the types <i>are</i> and runs on
 * both sides. This one only exists where there is a screen, and it registers no component types at
 * all — a component is the same class on a dedicated server. What it registers is the two things
 * only a screen has: how a type is <b>drawn</b> ({@link IComponentDrawer}) and what it looks like in a
 * list ({@link ComponentIcons}), both keyed by the same
 * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType}.
 *
 * <p>Advancing by the display's clock used to be a third one. It is {@code ESComponent.updateFrame}
 * now: a method taking a float names no client type, so it needed no side table to keep it off a
 * dedicated server — only a driver that never runs there.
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
        ComponentDrawers.register(ESComponents.of("mesh_renderer"), MeshDrawer.INSTANCE);
        ComponentDrawers.register(ESComponents.of("skinned_mesh_renderer"), SkinnedMeshDrawer.INSTANCE);
        // and what each kind looks like in a list — see ComponentIcons for why this is not a field
        // on the type, which is where the display name and the category do live
        ComponentIcons.register(ESComponents.of("prefab_instance"), Icons.PROJECT);
        ComponentIcons.register(ESComponents.of("skinned_mesh_renderer"), Icons.MESH);
        ComponentIcons.register(ESComponents.of("mesh_renderer"), Icons.MODEL);
        ComponentIcons.register(ESComponents.of("animation"), Icons.PLAY);
        ComponentIcons.register(ESComponents.of("animation_blueprint"), Icons.CURVE);
        ComponentIcons.register(ESComponents.of("character_movement"), Icons.MOVE);
        ComponentIcons.register(ESComponents.of(
                com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent.TYPE), Icons.RIGHT);
        ComponentIcons.register(ESComponents.of(
                com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent.TYPE), Icons.LEFT_CLICK);
        ComponentIcons.register(ESComponents.of(
                com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent.TYPE), Icons.EYE);
        ComponentIcons.register(ESComponents.of(
                com.lowdragmc.entitystudio.runtime.script.ScriptComponent.TYPE),
                Icons.NODE);
    }
}
