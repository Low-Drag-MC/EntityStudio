package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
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
 * <p>They no longer do. Drawing is a separate object in {@code ComponentDrawers}, a client-only registry
 * keyed by the same type. Advancing by the display's clock is {@code ESComponent.updateFrame} — on the
 * component, because an amount of time names nothing a server cannot load, and simply never driven
 * where there are no frames. So a component type is one entry here, on both sides, and what a given
 * side <i>does</i> with it is declared where that side lives.
 *
 * <p><b>The type strings are a persistence contract.</b> Renaming one empties every saved prefab
 * that used it.
 */
public final class ESCommonComponents {

    private static boolean registered;

    /**
     * The types declared here, in declaration order — <b>not</b> everything in the registry, which
     * also holds whatever add-ons and tests put there.
     *
     * <p>Filled by {@link #shipped} as it registers, so it cannot drift out of step with the
     * declarations below the way a hand-kept second list would. It exists for
     * {@code ESCommonComponentsTest}, which reflects over each of them to check that the tick
     * declaration and the {@code updateTick} override agree — a check that only makes sense for the
     * components this mod is responsible for.
     */
    private static final java.util.List<ESComponentType> SHIPPED = new java.util.ArrayList<>();

    private ESCommonComponents() {}

    static java.util.List<ESComponentType> shipped() {
        return java.util.List.copyOf(SHIPPED);
    }

    private static void shipped(ESComponentType type) {
        SHIPPED.add(ESComponents.register(type));
    }

    /** A collider started on {@code profile} by its Java factory, labelled as that profile is. */
    private static ESComponentType.Preset colliderPreset(
            String profile,
            java.util.function.Function<
                            com.lowdragmc.entitystudio.core.collision.EsShape,
                            com.lowdragmc.entitystudio.runtime.collision.ColliderComponent>
                    factory) {
        int colon = profile.indexOf(':');
        return new ESComponentType.Preset(
                profile.substring(colon + 1),
                com.lowdragmc.entitystudio.core.collision.ProfileName.labelKey(profile),
                () -> factory.apply(new com.lowdragmc.entitystudio.core.collision.EsShape()));
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        // The renderers hold what to draw and where — facts a server needs and neither of them needs
        // any update to maintain: neither class overrides either hook, so neither is in any list.
        // Drawing is a separate object registered on the client (ComponentDrawers).
        // One mesh to an object, as Unity's one renderer to a GameObject: a second mesh is a child.
        shipped(ESComponentType.of("skinned_mesh_renderer", SkinnedMeshRendererComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        shipped(ESComponentType.of("mesh_renderer", MeshRendererComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        // The three that draw geometry this mod does not own (doc 38). Both sides for the same reason
        // as the two above. None of them overrides either hook, so none is in any update list — an
        // inventory renderer asks the entity at the draw, not on a tick.
        shipped(ESComponentType.of(ItemRendererComponent.TYPE, ItemRendererComponent::new)
                .category(ESComponentType.RENDERING));
        shipped(ESComponentType.of(InventoryRendererComponent.TYPE, InventoryRendererComponent::new)
                .category(ESComponentType.RENDERING));
        shipped(ESComponentType.of(BlockRendererComponent.TYPE, BlockRendererComponent::new)
                .category(ESComponentType.RENDERING));
        // A user interface in the world (doc 40). Two-sided for the same reason as every renderer
        // above: the server knows an object carries one and how big it is — which is what a hit
        // query against an interactive one will need — and holds no drawing code. Unreal keeps
        // UWidgetComponent on the server on the same terms. Several to an object: a boss can carry a
        // health bar and a name plate, two interfaces at two offsets rather than one document.
        shipped(ESComponentType.of(WorldUIComponent.TYPE, WorldUIComponent::new).category(ESComponentType.RENDERING));
        // A clip's playhead moves on the display's clock, not the simulation's — so it overrides
        // updateFrame and not updateTick, which is the whole of saying so.
        shipped(ESComponentType.of("animation", AnimationComponent::new).category(ESComponentType.ANIMATION));
        // One to an object, as Unreal's one AnimInstance to a skeletal mesh: a prefab animates several objects with
        // one each, and an entity carries several prefabs
        shipped(ESComponentType.of("animation_blueprint", AnimationBlueprintComponent::new)
                .category(ESComponentType.ANIMATION)
                .disallowMultiple()
                // after movement: what a graph is about is how the body is moving, and reading it
                // before it was decided is a frame of lag that looks like animation blending
                .tickOrder(ESComponentType.TickOrder.ANIMATION)
                // and the same on the frame pass, where it is the pose evaluation
                .frameOrder(ESComponentType.TickOrder.ANIMATION));
        // ⚠️ The mover, the body's one: whatever moves the body asks for it, and a second would move it twice
        shipped(ESComponentType.of("character_movement", CharacterMovementComponent::new)
                .category(ESComponentType.MOVEMENT)
                .disallowMultiple()
                .tickOrder(ESComponentType.TickOrder.MOVEMENT));
        // ⚠️ Registered like any other even though no author ever places one: it arrives on the
        // built-in tree TemporaryMovers lends to a body with no mover of its own, and a component
        // type a side does not know is discarded on load — taking every object underneath it with
        // it. After movement, so it sees the group the mover has just ticked rather than last
        // tick's, which is the difference between handing a body back on the right tick and a tick
        // late, every time.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.movement.TemporaryMoverComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.movement.TemporaryMoverComponent::new)
                .category(ESComponentType.MOVEMENT)
                .disallowMultiple()
                .tickOrder(ESComponentType.TickOrder.MOVEMENT));
        // How much room the body takes up, per stance — the one box Minecraft moves and pushes,
        // sized by the prefab rather than by the host's class (doc 28 §3). Does not tick: the mover
        // reads it after its own simulation and the size event reads it when the entity refreshes.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent::new)
                .category(ESComponentType.MOVEMENT)
                .disallowMultiple());
        // A query volume — layer two, and any number of them (doc 28 §2). Ticks on both sides,
        // after the pose it follows, and never takes part in walking: terrain collision is the one
        // body_shape box going through Entity.move and no collider is in it.
        //
        // Offered as the four ways a volume is used (doc 41 §4.2): each starts on its profile with the
        // overlap events that use wants, where Unreal takes both from the component class it adds.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.collision.ColliderComponent::new)
                .category(ESComponentType.COLLISION)
                .tickOrder(ESComponentType.TickOrder.COLLISION)
                .presets(
                        colliderPreset(
                                com.lowdragmc.entitystudio.core.collision.CollisionProfiles.HURT_BOX,
                                com.lowdragmc.entitystudio.runtime.collision.ColliderComponent::hurtBox),
                        colliderPreset(
                                com.lowdragmc.entitystudio.core.collision.CollisionProfiles.SHIELD,
                                com.lowdragmc.entitystudio.runtime.collision.ColliderComponent::shield),
                        colliderPreset(
                                com.lowdragmc.entitystudio.core.collision.CollisionProfiles.ATTACK_VOLUME,
                                com.lowdragmc.entitystudio.runtime.collision.ColliderComponent::attackVolume),
                        colliderPreset(
                                com.lowdragmc.entitystudio.core.collision.CollisionProfiles.TRIGGER,
                                com.lowdragmc.entitystudio.runtime.collision.ColliderComponent::trigger)));
        // ⚠️ There is no "physics bone" component, and there was: a chain that swings is a NODE in an
        // animation blueprint (`AnimDynamicsNode`), which is where Unreal puts AnimDynamics and is the
        // only place it can take an Alpha, be ordered against the rest of the pose, and be reached by
        // some states of a machine and not others.
        // Input producers. Both sides, including the keyboard one: it holds numbers and produces a
        // request, and the object that reads a KeyMapping is somewhere else entirely. Registering
        // it on the client alone would mean a dedicated server silently dropped the component — and
        // with it every object underneath, because a type it does not know is discarded on load.
        //
        // Neither ticks, and that is Mover's shape rather than an economy: a mover PULLS from its
        // producers inside its own tick (UMoverComponent gathers from InputProducers), so a producer
        // that ticked would be sampling the keyboard at whatever point in document order it happened
        // to sit — one tick early or one tick late, decided by nothing an author can see.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent::new)
                .category(ESComponentType.CONTROL));
        // ⚠️ Brings an input context with it. On its own this component binds no key: it runs a
        // script when an action fires, and which key produces an action is the other component. See
        // ESComponentType#companions for the report that made this necessary.
        //
        // ⚠️⚠️ ALWAYS, and this one is not an optimisation question. This component's frame work is
        // the handlers an author put on the frame clock — the camera above all — and the default
        // (WHEN_DRAWN) asks whether anything has DRAWN the owner recently. Minecraft draws no local
        // player in first person and neither does ESMountRenderer, so nothing ever calls noteDrawn()
        // for the tree of the person holding the mouse: on the default, looking around would work in
        // third person and do nothing at all in first. The saving WHEN_DRAWN buys is for work whose
        // only product is what is on screen, and where the camera points is not that — it is what
        // decides what is on screen.
        //
        // ⚠️ Declared by the class itself, so a subclass registered under its own id gets all of
        // this too — see PlayerInputComponent.declare.
        shipped(com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent.declare(
                com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent.TYPE,
                com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent::new));
        // Unreal's AController: the control rotation and the two input locks. Its own component
        // rather than fields on the two above, which is where both of those used to live — see
        // ControllerComponent for the table of who owns what.
        //
        // ⚠️ Separate from player_input, not merged into it, because they are separate classes in
        // the engine and the split is load-bearing: an AI has a controller and no enhanced input
        // component at all, and a prefab that binds actions for a body somebody ELSE is steering
        // (a vehicle's dashboard) has the input component and must not hold the camera.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.control.ControllerComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.control.ControllerComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple());
        // Unreal's AAIController, UPathFollowingComponent and UNavMoverComponent (doc 50 §5.5): an AI asks for a
        // move, path following follows the path, and the nav mover — an input producer, asked inside the mover's
        // tick like the two above — moves the body along it. Each brings the others: none of them moves a body
        // alone, and nothing on screen would say which one is missing. One of each to a body, as one controller
        // possesses a pawn: a second would follow a second path
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple()
                .companions(
                        com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent.TYPE));
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple()
                .companions(com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent.TYPE));
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple()
                .companions(com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent.TYPE));
        // Unreal's UNavigationInvokerComponent (doc 50 §5.11): navigation built round a body that follows no path
        // itself
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.navigation.NavInvokerComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.navigation.NavInvokerComponent::new)
                .category(ESComponentType.CONTROL));
        // Unreal's ANavLinkProxy (doc 60 §3.2): simple links walked across, and a smart link a graph takes bodies
        // across
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.navigation.NavLinkComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.navigation.NavLinkComponent::new)
                .category(ESComponentType.CONTROL));
        // Unreal's UNavModifierComponent (doc 60 §3.1): the ground round a body made another area — nobody's, by
        // default
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.navigation.NavModifierComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.navigation.NavModifierComponent::new)
                .category(ESComponentType.CONTROL));
        // Unreal's UAIPerceptionComponent and UAIPerceptionStimuliSourceComponent (doc 50 §6): what a body perceives,
        // and a body that is not a living one made something perceived. Neither brings the other — every living body is
        // a source of sight already, as Unreal's pawns are. One of each to a body: what it perceives is the body's, and
        // a source registers the body, so a second stopping would take the first's registration with it
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple());
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionStimuliSourceComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionStimuliSourceComponent::new)
                .category(ESComponentType.CONTROL)
                .disallowMultiple());
        // Unreal's UStateTreeComponent (doc 52): a state tree run on the body — one component for AI and not, its
        // context
        // the body, everything else a node needs found on the body as external data
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent::new)
                .category(ESComponentType.CONTROL));
        // The script — Unreal's actor blueprint. Both sides: Begin Play, End Play and Tick run on
        // the server and on every client copy, and the input entries run on the client that steers
        // the body, driven by the player input component above (see ScriptComponent).
        // Several per object, like Unity's MonoBehaviours: one script per concern, each with its own
        // enable switch on the component bar. Every dispatcher — input, montage events, rpc — already
        // addresses the components one by one, so nothing merges them.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.script.ScriptComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.script.ScriptComponent::new)
                .category(ESComponentType.CONTROL));
        // The camera you look through while you look through this prefab, and the arm it can hang off —
        // Unreal's UCameraComponent and USpringArmComponent. Registered on both dists for the reason
        // every component here is: a type a dedicated server does not know is discarded on load, and it
        // would take the whole object under it with it. Read by client/camera/ESCameraDriver.
        // One of each to an object, as Unity's camera: both are where their object is, and the arm finds its camera
        // under it
        shipped(ESComponentType.of(CameraComponent.TYPE, CameraComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        shipped(ESComponentType.of(SpringArmComponent.TYPE, SpringArmComponent::new)
                .category(ESComponentType.RENDERING)
                .disallowMultiple());
        // Declares an input context, and does nothing else — the client reconciles what is declared
        // (see InputContextComponent). Several to an object, because contexts are additive: a prefab
        // contributing two of them means two, and picking one would be a silent loss.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.input.InputContextComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.input.InputContextComponent::new)
                .category(ESComponentType.CONTROL));
        // The gameplay funnel — tags this round, attributes and effects and abilities after it.
        // One per body, both sides: the server decides, every copy holds what it is told plus what
        // its own animation windows put there (doc 33 §4.6). Does not tick yet; the effect layer
        // will give it a tick for durations and periods.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        // Minecraft's boss bar on the screens of those who see the body (doc 52 §4.18.7). Both sides: the server's copy
        // shows it, a client's does nothing — the bar is drawn from what Minecraft's boss event tells each client.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.combat.BossBarComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.combat.BossBarComponent::new)
                .category(ESComponentType.GAMEPLAY));
        // What makes a prefab a target actor's reticle (doc 41 §17.10): the class defaults of Unreal's
        // AGameplayAbilityWorldReticle. Both sides, though a reticle is only ever put up on the aiming
        // player's client: a prefab carrying one still loads on a server, and a type it does not know
        // would be dropped with everything under it.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        // What makes a prefab a target actor class — Unreal's three native ones. Both sides: a class that does its
        // work on the server is spawned there too. One to an object: it is the class
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.ability.target.SingleLineTraceTargetActor.TYPE,
                        com.lowdragmc.entitystudio.runtime.ability.target.SingleLineTraceTargetActor::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.ability.target.GroundTraceTargetActor.TYPE,
                        com.lowdragmc.entitystudio.runtime.ability.target.GroundTraceTargetActor::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor.TYPE,
                        com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
        // Bones pulled toward the animation while they simulate — Unreal's UPhysicalAnimationComponent (doc 56 §20).
        // Both
        // sides: the bodies run wherever the pose source's physics is asked for.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent::new)
                .category(ESComponentType.ANIMATION));
        // A rigid body made of the colliders under its object (doc 56 §21.7): after what moves its object — the mover,
        // the
        // animation — so a body that follows is driven to where it is now; before the colliders, so one that simulates
        // has put its object there first. Between frames, before anything that draws where an object is.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent::new)
                .category(ESComponentType.COLLISION)
                .disallowMultiple()
                .tickOrder((ESComponentType.TickOrder.ANIMATION + ESComponentType.TickOrder.COLLISION) / 2)
                .frameOrder(ESComponentType.TickOrder.MOVEMENT / 2));
        // Two rigid bodies held together — Unreal's UPhysicsConstraintComponent (doc 56 §21.7 #8): after the rigid
        // bodies,
        // whose bodies it joins
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent::new)
                .category(ESComponentType.COLLISION)
                .tickOrder((ESComponentType.TickOrder.ANIMATION + ESComponentType.TickOrder.COLLISION) / 2 + 1));
        // A push or a pull on everything within a radius — Unreal's URadialForceComponent. Both sides: the
        // server's copy pushes, a client's is the same prefab drawing its effects.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent::new)
                .category(ESComponentType.MOVEMENT));
        // The warp targets a body carries and the conditions on them (doc 34): the server's are
        // replicated, a client's own are its prediction. Read by the mover before every solve.
        shipped(ESComponentType.of(
                        com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.TYPE,
                        com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent::new)
                .category(ESComponentType.GAMEPLAY)
                .disallowMultiple());
    }
}
