package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import net.minecraft.world.item.Items;

/**
 * What this side does with a component type: <b>draw</b> it, and <b>depict</b> it.
 *
 * <p>The counterpart to {@code ESCommonComponents}, which says what the types <i>are</i> and runs on
 * both sides. This one only exists where there is a screen. What it registers is the two things
 * only a screen has: how a type is <b>drawn</b> ({@link IComponentDrawer}) and what it looks like in a
 * list ({@link ComponentIcons}), both keyed by the same
 * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType} — and, as the one exception to
 * "a component is the same class on a dedicated server", the types that are <b>purely
 * presentation</b> and of no use to a server at all ({@code PhotonFxPlayerComponent}): those are
 * registered here alone, and a server loads a prefab carrying one with an {@code UnknownComponent}
 * in its place, data intact. The same split the client-only notify types keep (doc 27 §6-5).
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

    private ESClientComponents() {}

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
        // The interfaces this mod ships in code. Client-only, like every world UI: the server has
        // the prefab that names one and no screen to put it on.
        BuiltInWorldUIs.register();
        // the client-only types: presentation, and nothing a server could do with them
        // several per object, as Unreal hangs several Niagara components off one actor: one player
        // per effect, each with its own switch — the registry of live effects is keyed by the
        // component instance, so nothing merges them.
        // ⚠️ clientOnly, and registering it from here is not what keeps it off the server: the
        // integrated server shares this registry, built the real component on its own thread and
        // asked Photon for an FX there, which compiled shaders off the render thread and broke every
        // Photon material for the session. The flag makes a server TREE demote it (PrefabInstance).
        ESComponents.register(com.lowdragmc.entitystudio.runtime.prefab.ESComponentType.of(
                        PhotonFxPlayerComponent.TYPE, PhotonFxPlayerComponent::new)
                .category(com.lowdragmc.entitystudio.runtime.prefab.ESComponentType.RENDERING)
                .clientOnly());
        // it plays an FX file: Photon's own icon for one
        ComponentIcons.register(
                ESComponents.of(PhotonFxPlayerComponent.TYPE), com.lowdragmc.photon.client.PhotonIcons.FX_FILE);
        // Photon draws it, and how far its effect reaches nothing here knows (RenderBounds)
        ComponentDrawers.drawnElsewhere(ESComponents.of(PhotonFxPlayerComponent.TYPE));
        // by type object, not by string: a typo used to mean "silently never drawn", and the two
        // registries could name a type this one does not have
        ComponentDrawers.register(ESComponents.of("mesh_renderer"), MeshDrawer.INSTANCE);
        ComponentDrawers.register(ESComponents.of("skinned_mesh_renderer"), SkinnedMeshDrawer.INSTANCE);
        // ⚠️ The drawer only submits the quad. The interface behind it is rendered off-screen at
        // the top of the frame by WorldUIs — see its class note on why that cannot happen here.
        ComponentDrawers.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent.TYPE),
                WorldUIDrawer.INSTANCE);
        // one drawer against two types: they differ only in where the stack comes from
        ComponentDrawers.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent.TYPE),
                ItemDrawer.INSTANCE);
        ComponentDrawers.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent.TYPE),
                ItemDrawer.INSTANCE);
        ComponentDrawers.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent.TYPE),
                BlockDrawer.INSTANCE);
        // and what each kind looks like in a list — see ComponentIcons for why this is not a field
        // on the type, which is where the display name and the category do live
        ComponentIcons.register(ESComponents.of("skinned_mesh_renderer"), Icons.MESH);
        ComponentIcons.register(ESComponents.of("mesh_renderer"), Icons.MODEL);
        // an item picture for the three that draw items and blocks: no glyph in Icons says "a block",
        // and LDLib2's own "pick an item" button is an ItemStackTexture for the same reason
        ComponentIcons.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent.TYPE),
                new ItemStackTexture(Items.DIAMOND_SWORD));
        ComponentIcons.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent.TYPE),
                new ItemStackTexture(Items.CHEST));
        ComponentIcons.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent.TYPE),
                new ItemStackTexture(Items.STONE));
        // the same glyph LDLib2's own UIResource uses, so a world UI reads as the same kind of
        // thing in our list as it does in the library it points into
        ComponentIcons.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent.TYPE), Icons.WIDGET_BASIC);
        ComponentIcons.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.camera.CameraComponent.TYPE), Icons.CAMERA);
        ComponentIcons.register(
                ESComponents.of(com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent.TYPE), Icons.RIGHT);
        // a component that runs an asset looks like that asset
        icon("animation", "animation_clip");
        icon("animation_blueprint", "abp");
        icon(com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent.TYPE, "state_tree");
        icon(com.lowdragmc.entitystudio.runtime.script.ScriptComponent.TYPE, "blueprint");
        icon(com.lowdragmc.entitystudio.runtime.input.InputContextComponent.TYPE, "input_context");
        icon(com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent.TYPE, "sense");
        // temporary_mover keeps the default: no author places one
        icon("character_movement", "component_character_movement");
        icon(com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent.TYPE, "component_body_shape");
        icon(com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.TYPE, "component_collider");
        icon(com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.TYPE, "component_radial_force");
        icon(com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent.TYPE, "component_player_input");
        icon(com.lowdragmc.entitystudio.runtime.control.ControllerComponent.TYPE, "component_controller");
        icon(com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent.TYPE, "component_ai_controller");
        icon(com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent.TYPE, "component_path_following");
        icon(com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent.TYPE, "component_nav_mover");
        icon(com.lowdragmc.entitystudio.runtime.navigation.NavInvokerComponent.TYPE, "component_nav_invoker");
        icon(com.lowdragmc.entitystudio.runtime.navigation.NavLinkComponent.TYPE, "component_nav_link");
        icon(com.lowdragmc.entitystudio.runtime.navigation.NavModifierComponent.TYPE, "component_nav_modifier");
        icon(
                com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionStimuliSourceComponent.TYPE,
                "component_stimuli_source");
        icon(com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.TYPE, "component_ability_system");
        icon(com.lowdragmc.entitystudio.runtime.combat.BossBarComponent.TYPE, "component_boss_bar");
        icon(com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent.TYPE, "component_world_reticle");
        icon(com.lowdragmc.entitystudio.runtime.ability.target.SingleLineTraceTargetActor.TYPE, "component_line_trace");
        icon(com.lowdragmc.entitystudio.runtime.ability.target.GroundTraceTargetActor.TYPE, "component_ground_trace");
        icon(com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor.TYPE, "component_radius_target");
        icon(com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.TYPE, "component_motion_warping");
        icon(
                com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent.TYPE,
                "component_physical_animation");
        icon(com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent.TYPE, "component_spring_arm");
        icon(com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent.TYPE, "component_rigid_body");
        icon(
                com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent.TYPE,
                "component_physics_constraint");
    }

    /** One of this mod's icons (textures/gui/icon) for a component type; drawn by tools/make_asset_icons.py. */
    private static void icon(String type, String texture) {
        ComponentIcons.register(ESComponents.of(type), Icons.icon(EntityStudio.MODID, texture));
    }
}
