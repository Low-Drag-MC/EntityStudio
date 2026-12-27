package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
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
import com.lowdragmc.entitystudio.runtime.combat.DamageNumbersComponent;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.combat.LockOnComponent;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.far.FarVisibilityComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.*;
import com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The component types this mod ships on both sides (the client-only ones, such as the FX player, are registered in
 * {@code ESClientComponents}).
 *
 * <p>There used to be a second, client-only registry for renderers, and a dedicated server then dropped them on load
 * with their data, so a server that wrote a prefab back removed every renderer in it. A renderer is a fact about an
 * object (doc 17 §3': the tree is entity data); the split existed only because the renderer classes named client
 * types. They no longer do: drawing is a separate object in {@code ComponentDrawers}, a client-only registry keyed by
 * the same type, and advancing by the display's clock is {@code ESComponent.updateFrame}, which is simply never driven
 * where there are no frames. So a type is one entry here, and what a side does with it is declared where that side
 * lives.
 *
 * <p>The type strings are a persistence contract: renaming one empties every saved prefab that used it.
 */
public final class ESCommonComponents {

    private static boolean registered;

    /**
     * The types declared here, in declaration order — not everything in the registry, which also holds what add-ons
     * and tests put there. Filled as they register, so it cannot drift from the declarations. For
     * {@code ESCommonComponentsTest}, whose rules only make sense for the components this mod is responsible for.
     */
    private static final List<ESComponentType> SHIPPED = new ArrayList<>();

    private ESCommonComponents() {}

    static List<ESComponentType> shipped() {
        return List.copyOf(SHIPPED);
    }

    private static void shipped(ESComponentType type) {
        SHIPPED.add(ESComponents.register(type));
    }

    /** A collider started on {@code profile} by its Java factory, labelled as that profile is. */
    private static ESComponentType.Preset colliderPreset(String profile, Function<EsShape, ColliderComponent> factory) {
        int colon = profile.indexOf(':');
        return new ESComponentType.Preset(
                profile.substring(colon + 1), ProfileName.labelKey(profile), () -> factory.apply(new EsShape()));
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        // The renderers hold what to draw and where, which needs no update hook, so they are in no update list.
        // One mesh to an object, as Unity's one renderer to a GameObject: a second mesh is a child.
        shipped(ESComponentType.of("skinned_mesh_renderer", SkinnedMeshRendererComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        shipped(ESComponentType.of("mesh_renderer", MeshRendererComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        // The three that draw geometry this mod does not own (doc 38). No update hook either: an inventory renderer
        // asks the entity at the draw, not on a tick.
        shipped(ESComponentType.of(ItemRendererComponent.TYPE, ItemRendererComponent::new)
                .category(ESComponentType.RENDERING));
        shipped(ESComponentType.of(InventoryRendererComponent.TYPE, InventoryRendererComponent::new)
                .category(ESComponentType.RENDERING));
        shipped(ESComponentType.of(BlockRendererComponent.TYPE, BlockRendererComponent::new)
                .category(ESComponentType.RENDERING));
        shipped(ESComponentType.of(BlobShadowComponent.TYPE, BlobShadowComponent::new)
                .category(ESComponentType.RENDERING));
        // A user interface in the world (doc 40). The server knows an object carries one and how big it is (what a
        // hit query against an interactive one will need) and holds no drawing code, as Unreal keeps UWidgetComponent
        // on the server. Several to an object: a health bar and a name plate are two interfaces at two offsets.
        shipped(ESComponentType.of(WorldUIComponent.TYPE, WorldUIComponent::new).category(ESComponentType.RENDERING));
        // a user interface on the screen of whoever looks through the body (doc 68); two-sided like the World UI
        shipped(ESComponentType.of(HUDComponent.TYPE, HUDComponent::new).category(ESComponentType.RENDERING));
        // a clip's playhead moves on the display's clock, so it overrides updateFrame and not updateTick
        shipped(ESComponentType.of("animation", AnimationComponent::new).category(ESComponentType.ANIMATION));
        // One to an object, as Unreal's one AnimInstance to a skeletal mesh: a prefab animates several objects with
        // one each, and an entity carries several prefabs
        shipped(ESComponentType.of("animation_blueprint", AnimationBlueprintComponent::new)
                .category(ESComponentType.ANIMATION)
                .disallowMultiple()
                // after movement: reading how the body moves before it was decided is a frame of lag that looks like
                // animation blending
                .tickOrder(ESComponentType.TickOrder.ANIMATION)
                // and the same on the frame pass, where it is the pose evaluation
                .frameOrder(ESComponentType.TickOrder.ANIMATION));
        // a rig posed as another mount's is (doc 76 §10.4): one to a rig, standing in for its own blueprint
        shipped(ESComponentType.of(FollowPoseComponent.TYPE, FollowPoseComponent::new)
                .category(ESComponentType.ANIMATION)
                .disallowMultiple()
                .tickOrder(ESComponentType.TickOrder.ANIMATION)
                .frameOrder(ESComponentType.TickOrder.ANIMATION));
        // A blueprint whose layers the entity's Animation Blueprint takes while this runs (doc 76). Several to an
        // object: a prefab may change several groups of layers, each its own blueprint. Gathered by the blueprint, on
        // both sides.
        shipped(ESComponentType.of(AnimLayerOverlayComponent.TYPE, AnimLayerOverlayComponent::new)
                .category(ESComponentType.ANIMATION));
        // A Control Rig run without a blueprint (doc 70 §13.12): the pose source of its object's bones when it names a
        // skeleton, and the mover of the objects its outputs name. Both sides, as every pose source: the server's copy
        // binds the bones and the outputs and runs nothing. One to an object, unlike Unreal: it is a pose source, and
        // ESObject refuses a second one. On the frame pass with the animation, after what moves objects it reads.
        shipped(ESComponentType.of(ControlRigComponent.TYPE, ControlRigComponent::new)
                .category(ESComponentType.ANIMATION)
                .frameOrder(ESComponentType.TickOrder.ANIMATION));
        // the body's one mover: whatever moves the body asks for it, and a second would move it twice
        shipped(ESComponentType.of("character_movement", CharacterMovementComponent::new)
                .category(ESComponentType.MOVEMENT)
                .disallowMultiple()
                .tickOrder(ESComponentType.TickOrder.MOVEMENT));
        // Registered like any other though no author places one: it arrives on the built-in tree TemporaryMovers lends
        // to a body with no mover of its own, and a type a side does not know loads there as an inert
        // UnknownComponent. Ordered with movement, and after the mover on that tree by document order (TemporaryMovers
        // adds the mover first; the sort is stable), so it sees the group the mover has just ticked rather than last
        // tick's; otherwise the body is handed back a tick late.
        shipped(ESComponentType.of(TemporaryMoverComponent.TYPE, TemporaryMoverComponent::new)
                .category(ESComponentType.MOVEMENT)
                .disallowMultiple()
                .tickOrder(ESComponentType.TickOrder.MOVEMENT));
        // Which parts of a player model the wearer's skin settings show (doc 71 §11): drawing only, so it does nothing
        // on a server, but registered on both sides as every component is, so a tree reads the same on each.
        shipped(ESComponentType.of(PlayerSkinComponent.TYPE, PlayerSkinComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        // How much room the body takes up, per stance: the one box Minecraft moves and pushes, sized by the prefab
        // rather than the host's class (doc 28 §3). Does not tick: the mover reads it after its own simulation and the
        // size event when the entity refreshes.
        shipped(ESComponentType.of(BodyShapeComponent.TYPE, BodyShapeComponent::new)
                .category(ESComponentType.MOVEMENT)
                .disallowMultiple());
        // Which way a player's body faces when vanilla moves it (doc 89): what player_input and the walking mode's
        // turn say for a body a mover drives. Does not tick: the player's own client turns the body at the end of the
        // entity's own tick (LivingEntityMixin), and every other copy holds it where that client says.
        shipped(ESComponentType.of(PlayerFacingComponent.TYPE, PlayerFacingComponent::new)
                .category(ESComponentType.MOVEMENT)
                .disallowMultiple());
        // A query volume, any number of them (doc 28 §2). Ticks on both sides after the pose it follows, and never
        // takes part in walking: terrain collision is the body_shape box going through Entity.move.
        //
        // Offered as the four ways a volume is used (doc 41 §4.2): each starts on its profile with the overlap events
        // that use wants, where Unreal takes both from the component class it adds.
        shipped(ESComponentType.of(ColliderComponent.TYPE, ColliderComponent::new)
                .category(ESComponentType.COLLISION)
                .tickOrder(ESComponentType.TickOrder.COLLISION)
                .presets(
                        colliderPreset(CollisionProfiles.HURT_BOX, ColliderComponent::hurtBox),
                        colliderPreset(CollisionProfiles.SHIELD, ColliderComponent::shield),
                        colliderPreset(CollisionProfiles.ATTACK_VOLUME, ColliderComponent::attackVolume),
                        colliderPreset(CollisionProfiles.TRIGGER, ColliderComponent::trigger),
                        // named for what it is rather than its profile: "Block All" says what a trace does with it,
                        // and somebody adding a wall is looking for a solid. Buildable (doc 83): a wall or a floor is
                        // what a torch goes on; the profile itself is not, since a body on Block All is not scenery
                        new ESComponentType.Preset("solid", "es.component.collider.solid", () -> {
                            ColliderComponent solid = ColliderComponent.solid(new EsShape());
                            solid.setBuildable(true);
                            return solid;
                        })));
        // There is no "physics bone" component, though there was: a chain that swings is a node in an animation
        // blueprint (AnimDynamicsNode), where Unreal puts AnimDynamics and the only place it can take an Alpha, be
        // ordered against the rest of the pose, and be reached by some states of a machine and not others.
        //
        // Input producers. Both sides, the keyboard one included: it produces a request, and what reads a KeyMapping is
        // elsewhere. Registered on the client alone, it would load on a dedicated server as an inert UnknownComponent,
        // and the server's mover, which pulls from its producers in its own tick, would get no input. Single player
        // would not show it: the registry is process-wide.
        //
        // Neither ticks, which is Mover's shape rather than an economy: a mover pulls from its producers inside its own
        // tick (UMoverComponent gathers from InputProducers), so a producer that ticked would sample the keyboard a
        // tick early or late depending on where it sits in the document.
        shipped(ESComponentType.of(WalkForwardComponent.TYPE, WalkForwardComponent::new)
                .category(ESComponentType.CONTROL));
        // Brings an input context with it: on its own it binds no key (see ESComponentType#companions).
        //
        // Frame visibility ALWAYS, and not as an optimisation question. Its frame work is the handlers an author put
        // on the frame clock, the camera above all, and WHEN_DRAWN asks whether anything drew the owner recently.
        // Minecraft draws no local player in first person and neither does ESMountRenderer, so nothing calls
        // noteDrawn() for the tree of the person holding the mouse: looking around would work in third person and do
        // nothing in first. WHEN_DRAWN is for work whose only product is what is on screen; where the camera points
        // decides what is on screen.
        //
        // Declared by the class, so a subclass registered under its own id gets all of this too
        // (PlayerInputComponent.declare).
        shipped(PlayerInputComponent.declare(PlayerInputComponent.TYPE, PlayerInputComponent::new));
        // Unreal's AController: the control rotation and the two input locks (see ControllerComponent for who owns
        // what). Separate from player_input, as in the engine, and the split is load-bearing: an AI has a controller
        // and no enhanced input component, and a prefab binding actions for a body somebody else steers (a vehicle's
        // dashboard) has the input component and must not hold the camera.
        shipped(ESComponentType.of(ControllerComponent.TYPE, ControllerComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple());
        // Unreal's AAIController, UPathFollowingComponent and UNavMoverComponent (doc 50 §5.5): an AI asks for a
        // move, path following follows the path, and the nav mover (an input producer, asked inside the mover's tick)
        // moves the body along it. Each brings the others: none moves a body alone, and nothing on screen would say
        // which is missing. One of each to a body, as one controller possesses a pawn: a second would follow a second
        // path
        shipped(ESComponentType.of(AIControllerComponent.TYPE, AIControllerComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple()
                .companions(PathFollowingComponent.TYPE, NavMoverComponent.TYPE));
        shipped(ESComponentType.of(PathFollowingComponent.TYPE, PathFollowingComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple()
                .companions(NavMoverComponent.TYPE));
        shipped(ESComponentType.of(NavMoverComponent.TYPE, NavMoverComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple()
                .companions(PathFollowingComponent.TYPE));
        // Unreal's UNavigationInvokerComponent (doc 50 §5.11): navigation built round a body that follows no path
        // itself
        shipped(ESComponentType.of(NavInvokerComponent.TYPE, NavInvokerComponent::new)
                .category(ESComponentType.CONTROL));
        // Unreal's ANavLinkProxy (doc 60 §3.2): simple links walked across, and a smart link a graph takes bodies
        // across
        shipped(ESComponentType.of(NavLinkComponent.TYPE, NavLinkComponent::new).category(ESComponentType.CONTROL));
        // Unreal's UNavModifierComponent (doc 60 §3.1): the ground round a body made another area — nobody's, by
        // default
        shipped(ESComponentType.of(NavModifierComponent.TYPE, NavModifierComponent::new)
                .category(ESComponentType.CONTROL));
        // Unreal's UAIPerceptionComponent and UAIPerceptionStimuliSourceComponent (doc 50 §6): what a body perceives,
        // and a non-living body made something perceived. Neither brings the other: every living body is already a
        // source of sight, as Unreal's pawns are. One of each to a body: what it perceives is the body's, and a source
        // registers the body, so a second stopping would take the first's registration with it
        shipped(ESComponentType.of(AIPerceptionComponent.TYPE, AIPerceptionComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple());
        shipped(ESComponentType.of(PerceptionStimuliSourceComponent.TYPE, PerceptionStimuliSourceComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple());
        // Unreal's UStateTreeComponent (doc 52): a state tree run on the body, AI or not. Its context is the body;
        // everything else a node needs is found on the body as external data
        shipped(ESComponentType.of(StateTreeComponent.TYPE, StateTreeComponent::new)
                .category(ESComponentType.CONTROL));
        // The script, Unreal's actor blueprint. Begin Play, End Play and Tick run on the server and every client copy;
        // the input entries run on the client that steers the body, driven by player_input (see ScriptComponent).
        // Several per object, like Unity's MonoBehaviours: one script per concern, each with its own enable switch.
        // Every dispatcher (input, montage events, rpc) already addresses the components one by one, so nothing merges
        // them.
        shipped(ESComponentType.of(ScriptComponent.TYPE, ScriptComponent::new).category(ESComponentType.CONTROL));
        // The camera you look through this prefab with, and the arm it can hang off: Unreal's UCameraComponent and
        // USpringArmComponent, read by client/camera/ESCameraDriver. One of each to an object, as Unity's camera: both
        // are where their object is, and the arm finds its camera under it
        shipped(ESComponentType.of(CameraComponent.TYPE, CameraComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        shipped(ESComponentType.of(SpringArmComponent.TYPE, SpringArmComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        // A point or spot light at its object, drawn on a client through runtime/light/Lights. Frame visibility ALWAYS:
        // a light draws the level around it, not its owner; skipped while the owner is not drawn (the local player in
        // first person) it would never come on, or be left where it was
        shipped(ESComponentType.of(LightComponent.TYPE, LightComponent::new)
                .category(ESComponentType.RENDERING)
                .frameVisibility(ESComponentType.FrameVisibility.ALWAYS));
        // A sound playing where its object is, heard on a client through runtime/audio/SoundPlayback. Frame visibility
        // ALWAYS, for the light's reason: a car's engine goes on behind the player, out of view
        shipped(ESComponentType.of(AudioComponent.TYPE, AudioComponent::new)
                .category(ESComponentType.AUDIO)
                .frameVisibility(ESComponentType.FrameVisibility.ALWAYS));
        // Wind where its object is, for every cloth and physics chain in the level (doc 72 §4.8), beside the light as
        // the other thing a prefab puts into the level around it. Both sides, though only a client's frame reads it;
        // nothing to tick: where it stands is read when the wind is asked for (runtime/wind/WindSources)
        shipped(ESComponentType.of(WindSourceComponent.TYPE, WindSourceComponent::new)
                .category(ESComponentType.RENDERING));
        // Has the body seen from further than Minecraft sends it (doc 99 §2.3). Both sides: the server reads it to know
        // whom to tell of the body, a client how far away to draw it
        shipped(ESComponentType.of(FarVisibilityComponent.TYPE, FarVisibilityComponent::new)
                .category(ESComponentType.RENDERING));
        // Declares an input context and nothing else; the client reconciles what is declared (InputContextComponent).
        // Several to an object, because contexts are additive and picking one would be a silent loss.
        shipped(ESComponentType.of(InputContextComponent.TYPE, InputContextComponent::new)
                .category(ESComponentType.CONTROL));
        // The gameplay funnel: tags, attributes, effects and abilities. One per body. The server decides; every copy
        // holds what it is told plus what its own animation windows put there (doc 33 §4.6).
        shipped(ESComponentType.of(AbilitySystemComponent.TYPE, AbilitySystemComponent::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        // Attribute sets, ability sets and abilities on the entity's ability system while this runs (doc 76), following
        // the body it is on. Several to an object: each is a grant of its own, taken back on its own.
        shipped(ESComponentType.of(AbilityGrantComponent.TYPE, AbilityGrantComponent::new)
                .category(ESComponentType.GAMEPLAY));
        // Minecraft's boss bar on the screens of those who see the body (doc 52 §4.18.7). Both sides: the server's copy
        // shows it, a client's does nothing — the bar is drawn from what Minecraft's boss event tells each client.
        shipped(ESComponentType.of(BossBarComponent.TYPE, BossBarComponent::new).category(ESComponentType.GAMEPLAY));
        // health, stamina, mana and poise as bars over others' heads (doc 87 §14, §15.7); one's own are a HUD's
        // interface. Both sides, drawn by the client alone.
        shipped(ESComponentType.of(WorldBarsComponent.TYPE, WorldBarsComponent::new)
                .category(ESComponentType.RENDERING));
        // a player's target lock (doc 87 §17): their machine picks, turns the view and draws the marker, and tells the
        // server, whose copy answers who is locked on. One per object: two on a body would fight over the view
        shipped(ESComponentType.of(LockOnComponent.TYPE, LockOnComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple());
        // damage numbers on a player's screen (doc 87 §22): the server decides what each player is sent, their machine
        // draws it. One per object: two would show every number twice
        shipped(ESComponentType.of(DamageNumbersComponent.TYPE, DamageNumbersComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        // what a body plays when it is hit (doc 87 §35): each client its flinch, the server the montage of the state it
        // is in. One per object: two would play over each other
        shipped(ESComponentType.of(HitReactionComponent.TYPE, HitReactionComponent::new)
                .category(ESComponentType.ANIMATION)
                .disallowMultiple());
        // Plays a sequence where its body stands, cast with the objects of the scene it is in (doc 69 §31). The
        // server's: a client's copy does nothing, being told of what plays.
        shipped(ESComponentType.of(SequencePlayerComponent.TYPE, SequencePlayerComponent::new)
                .category(ESComponentType.GAMEPLAY));
        // What makes a prefab a target actor's reticle (doc 41 §17.10): the class defaults of Unreal's
        // AGameplayAbilityWorldReticle. Both sides, though a reticle is only put up on the aiming player's client: it
        // is
        // not pure presentation, and only that is registered client-only (ESClientComponents).
        shipped(ESComponentType.of(WorldReticleComponent.TYPE, WorldReticleComponent::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        // What makes a prefab a target actor class, Unreal's three native ones. Both sides: one that does its work on
        // the server is spawned there too. One to an object: it is the class
        shipped(ESComponentType.of(SingleLineTraceTargetActor.TYPE, SingleLineTraceTargetActor::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        shipped(ESComponentType.of(GroundTraceTargetActor.TYPE, GroundTraceTargetActor::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        shipped(ESComponentType.of(RadiusTargetActor.TYPE, RadiusTargetActor::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        // Bones pulled toward the animation while they simulate, Unreal's UPhysicalAnimationComponent (doc 56 §20).
        // Both sides: the bodies run wherever the pose source's physics is asked for.
        shipped(ESComponentType.of(PhysicalAnimationComponent.TYPE, PhysicalAnimationComponent::new)
                .category(ESComponentType.ANIMATION));
        // A rigid body made of the colliders under its object (doc 56 §21.7): after what moves its object (the mover,
        // the animation), so a body that follows is driven to where it is now; before the colliders, so one that
        // simulates has put its object there first. On the frame pass, before anything that draws where an object is.
        shipped(ESComponentType.of(RigidBodyComponent.TYPE, RigidBodyComponent::new)
                .category(ESComponentType.COLLISION)
                .disallowMultiple()
                .tickOrder((ESComponentType.TickOrder.ANIMATION + ESComponentType.TickOrder.COLLISION) / 2)
                .frameOrder(ESComponentType.TickOrder.MOVEMENT / 2));
        // Two rigid bodies held together, Unreal's UPhysicsConstraintComponent (doc 56 §21.7 #8): after the rigid
        // bodies it joins
        shipped(ESComponentType.of(PhysicsConstraintComponent.TYPE, PhysicsConstraintComponent::new)
                .category(ESComponentType.COLLISION)
                .tickOrder((ESComponentType.TickOrder.ANIMATION + ESComponentType.TickOrder.COLLISION) / 2 + 1));
        // A push or a pull on everything within a radius, Unreal's URadialForceComponent. The server's copy pushes; a
        // client's is the same prefab drawing its effects.
        shipped(ESComponentType.of(RadialForceComponent.TYPE, RadialForceComponent::new)
                .category(ESComponentType.MOVEMENT));
        // The warp targets a body carries and their conditions (doc 34): the server's are replicated, a client's own
        // are its prediction. Read by the mover before every solve.
        shipped(ESComponentType.of(MotionWarpingComponent.TYPE, MotionWarpingComponent::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
    }
}
