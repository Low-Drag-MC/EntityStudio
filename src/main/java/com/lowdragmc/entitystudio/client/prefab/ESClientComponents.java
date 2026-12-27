package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.bars.BarUIs;
import com.lowdragmc.entitystudio.client.combat.DamageNumbersView;
import com.lowdragmc.entitystudio.client.combat.LockOnView;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.target.GroundTraceTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.SingleLineTraceTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionStimuliSourceComponent;
import com.lowdragmc.entitystudio.runtime.audio.AudioComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.BossBarComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.far.FarVisibilityComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.*;
import com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.photon.client.PhotonIcons;
import net.minecraft.world.item.Items;

/**
 * What this side does with a component type: draw it, and depict it. The counterpart to {@code ESCommonComponents},
 * which says what the types are and runs on both sides; this exists only where there is a screen. It registers how a
 * type is drawn ({@link IComponentDrawer}) and what it looks like in a list ({@link ComponentIcons}), both keyed by the
 * same {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType} — and, as the one exception to "a component
 * is the same class on a dedicated server", the purely presentational types ({@code PhotonFxPlayerComponent}): those
 * are registered here alone, and a dedicated server loads a prefab carrying one with an {@code UnknownComponent} in
 * its place, data intact. The same split the client-only notify types keep (doc 27 §6-5).
 *
 * <p>Advancing by the display's clock is {@code ESComponent.updateFrame}: a method taking a float names no client
 * type, so it needs no side table here, only a driver that never runs on a server.
 *
 * <p>That is the whole client/server split for the prefab layer: one registry of what things are, two of what a client
 * does with them, and no class that has to be two things at once.
 */
public final class ESClientComponents {

    private static boolean registered;

    private ESClientComponents() {}

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        // Its own prerequisite rather than trusting FMLCommonSetupEvent to fire first (it does): a drawer
        // registered against an undeclared type throws. Idempotent.
        ESCommonComponents.register();
        // the interfaces this mod ships in code; client-only like every world UI: the server has the prefab that
        // names one and no screen to put it on
        BuiltInUIs.register();
        // and the bars' (doc 87 §15.7): a HUD's and those over bodies' heads
        BarUIs.register();
        // the target lock's marker (doc 87 §17)
        LockOnView.register();
        // the damage numbers' built-in look, and where a player's numbers arrive (doc 87 §22)
        DamageNumbersView.register();
        // The client-only types: presentation, nothing a server could use. Several per object, as Unreal hangs
        // several Niagara components off one actor: one per effect, each with its own switch; the registry of live
        // effects is keyed by the component instance, so nothing merges them.
        // clientOnly, because registering it from here does not keep it off the integrated server, which shares
        // this registry: it built the real component on its own thread and asked Photon for an FX there, which
        // compiled shaders off the render thread and broke every Photon material for the session. The flag makes a
        // server tree demote it (PrefabInstance).
        ESComponents.register(ESComponentType.of(PhotonFxPlayerComponent.TYPE, PhotonFxPlayerComponent::new)
                .category(ESComponentType.RENDERING)
                .clientOnly());
        // it plays an FX file: Photon's own icon for one
        ComponentIcons.register(ESComponents.of(PhotonFxPlayerComponent.TYPE), PhotonIcons.FX_FILE);
        // Photon draws it, and how far its effect reaches nothing here knows (RenderBounds)
        ComponentDrawers.drawnElsewhere(ESComponents.of(PhotonFxPlayerComponent.TYPE));
        // by type object, not by string: a typo used to mean "silently never drawn"
        ComponentDrawers.register(ESComponents.of("mesh_renderer"), MeshDrawer.INSTANCE);
        ComponentDrawers.register(ESComponents.of("skinned_mesh_renderer"), SkinnedMeshDrawer.INSTANCE);
        // the drawer only submits the quad; the interface is rendered off-screen at the top of the frame by WorldUIs
        // (see there for why it cannot happen here)
        ComponentDrawers.register(ESComponents.of(WorldUIComponent.TYPE), WorldUIDrawer.INSTANCE);
        // one drawer against two types: they differ only in where the stack comes from
        ComponentDrawers.register(ESComponents.of(ItemRendererComponent.TYPE), ItemDrawer.INSTANCE);
        ComponentDrawers.register(ESComponents.of(InventoryRendererComponent.TYPE), ItemDrawer.INSTANCE);
        ComponentDrawers.register(ESComponents.of(BlockRendererComponent.TYPE), BlockDrawer.INSTANCE);
        // what each kind looks like in a list (ComponentIcons says why this is not a field on the type)
        ComponentIcons.register(ESComponents.of("skinned_mesh_renderer"), Icons.MESH);
        ComponentIcons.register(ESComponents.of("mesh_renderer"), Icons.MODEL);
        // an item picture for the three that draw items and blocks: no glyph in Icons says "a block",
        // and LDLib2's own "pick an item" button is an ItemStackTexture for the same reason
        ComponentIcons.register(ESComponents.of(ItemRendererComponent.TYPE), new ItemStackTexture(Items.DIAMOND_SWORD));
        ComponentIcons.register(ESComponents.of(InventoryRendererComponent.TYPE), new ItemStackTexture(Items.CHEST));
        ComponentIcons.register(ESComponents.of(BlockRendererComponent.TYPE), new ItemStackTexture(Items.STONE));
        ComponentIcons.register(ESComponents.of(BlobShadowComponent.TYPE), new ItemStackTexture(Items.BLACK_CARPET));
        ComponentIcons.register(ESComponents.of(PlayerSkinComponent.TYPE), new ItemStackTexture(Items.PLAYER_HEAD));
        ComponentIcons.register(ESComponents.of(PlayerFacingComponent.TYPE), new ItemStackTexture(Items.COMPASS));
        ComponentIcons.register(ESComponents.of(CameraComponent.TYPE), Icons.CAMERA);
        // no glyph in Icons says "a light" either
        ComponentIcons.register(ESComponents.of(LightComponent.TYPE), new ItemStackTexture(Items.LANTERN));
        // Photon draws it, over the finished picture: nothing of it is a mesh with bounds
        ComponentDrawers.drawnElsewhere(ESComponents.of(LightComponent.TYPE));
        // nor "a sound": the note block is the game's own thing that plays one
        ComponentIcons.register(ESComponents.of(AudioComponent.TYPE), new ItemStackTexture(Items.NOTE_BLOCK));
        // nor "a wind": the wind charge is the one thing in the game that looks like moving air
        ComponentIcons.register(ESComponents.of(WindSourceComponent.TYPE), new ItemStackTexture(Items.WIND_CHARGE));
        // nor "seen from afar"
        ComponentIcons.register(ESComponents.of(FarVisibilityComponent.TYPE), new ItemStackTexture(Items.SPYGLASS));
        ComponentIcons.register(ESComponents.of(WalkForwardComponent.TYPE), Icons.RIGHT);
        // a component that runs an asset looks like that asset
        icon("animation", "animation_clip");
        icon("animation_blueprint", "abp");
        icon(AnimLayerOverlayComponent.TYPE, "component_anim_layer_overlay");
        icon(FollowPoseComponent.TYPE, "component_follow_pose");
        icon(ControlRigComponent.TYPE, "control_rig");
        icon(StateTreeComponent.TYPE, "state_tree");
        icon(ScriptComponent.TYPE, "blueprint");
        icon(InputContextComponent.TYPE, "input_context");
        icon(SequencePlayerComponent.TYPE, "sequence");
        icon(AIPerceptionComponent.TYPE, "sense");
        icon("character_movement", "component_character_movement");
        icon(TemporaryMoverComponent.TYPE, "component_temporary_mover");
        icon(BodyShapeComponent.TYPE, "component_body_shape");
        icon(ColliderComponent.TYPE, "component_collider");
        icon(RadialForceComponent.TYPE, "component_radial_force");
        icon(PlayerInputComponent.TYPE, "component_player_input");
        icon(ControllerComponent.TYPE, "component_controller");
        icon(AIControllerComponent.TYPE, "component_ai_controller");
        icon(PathFollowingComponent.TYPE, "component_path_following");
        icon(NavMoverComponent.TYPE, "component_nav_mover");
        icon(NavInvokerComponent.TYPE, "component_nav_invoker");
        icon(NavLinkComponent.TYPE, "component_nav_link");
        icon(NavModifierComponent.TYPE, "component_nav_modifier");
        icon(PerceptionStimuliSourceComponent.TYPE, "component_stimuli_source");
        icon(AbilitySystemComponent.TYPE, "component_ability_system");
        icon(AbilityGrantComponent.TYPE, "component_ability_grant");
        icon(WorldUIComponent.TYPE, "component_world_ui");
        icon(BossBarComponent.TYPE, "component_boss_bar");
        icon(HUDComponent.TYPE, "component_hud");
        icon(WorldReticleComponent.TYPE, "component_world_reticle");
        icon(SingleLineTraceTargetActor.TYPE, "component_line_trace");
        icon(GroundTraceTargetActor.TYPE, "component_ground_trace");
        icon(RadiusTargetActor.TYPE, "component_radius_target");
        icon(MotionWarpingComponent.TYPE, "component_motion_warping");
        icon(PhysicalAnimationComponent.TYPE, "component_physical_animation");
        icon(SpringArmComponent.TYPE, "component_spring_arm");
        icon(RigidBodyComponent.TYPE, "component_rigid_body");
        icon(PhysicsConstraintComponent.TYPE, "component_physics_constraint");
    }

    /** One of this mod's icons (textures/gui/icon) for a component type; drawn by tools/make_asset_icons.py. */
    private static void icon(String type, String texture) {
        ComponentIcons.register(ESComponents.of(type), Icons.icon(EntityStudio.MODID, texture));
    }
}
