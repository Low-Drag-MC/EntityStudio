package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.GraphAuthoring;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PrefabProvider;
import com.lowdragmc.entitystudio.gui.editor.resource.PrefabResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.gui.editor.animgraph.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.gui.editor.animgraph.GraphAuthoring.connect;
import static com.lowdragmc.entitystudio.gui.editor.animgraph.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.gui.editor.animgraph.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.gui.editor.animgraph.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.gui.editor.animgraph.GraphAuthoring.wire;

/**
 * <b>The example: a whole character, authored in code, written into the project as ordinary assets.</b>
 *
 * <p>What it produces is a prefab and a blueprint a user can open, look at, edit and break — not a
 * runtime special case. Every node it creates goes through the editor's own graph model, so the
 * result is indistinguishable from one somebody built with a mouse, and anything this can express an
 * author can express too.
 *
 * <p><b>Why in code at all.</b> An example built by hand is a binary blob that nobody can review, that
 * drifts the moment a node gains an option, and that cannot be rebuilt on a different model. This is
 * a recipe: swap the {@link ClipSet} and the same locomotion appears on another character.
 *
 * <h2>What it builds</h2>
 *
 * <pre>
 * Blend spaces          Locomotion   speed [× direction, when the set has strafes]
 *                       Crouch       speed
 *                       Swim         speed                      (when the set has swimming)
 *
 * Event Graph           mover ─┬─ Speed, Velocity, VerticalSpeed
 *                              ├─ Grounded, Falling, Crouching, Sprinting, Swimming
 *                              └─ Facing → Direction (the strafe axis)
 *
 * Main Anim Graph       [State Machine: Locomotion] → Output Pose
 *
 *   Entry → Ground ⇄ Crouch
 *             │  ╲
 *             │   ╲── JumpStart ── InAir ── Land ──┐
 *             │        (a jump)   (any fall)       │
 *             └────────────────────────────────────┘
 *           Ground/Crouch/InAir → Swim → Ground
 * </pre>
 *
 * <h2>Two things that are easy to get wrong and are not visible afterwards</h2>
 *
 * <ol>
 *   <li><b>Root motion is set to {@code IGNORE_ROOT_MOTION}.</b> The default is Unreal's —
 *       montages only — under which a graph-played clip keeps its travel <i>in the pose</i>, so a
 *       walk cycle walks away from its own collision box while the mover walks the box somewhere
 *       else. Locomotion is the one case that always wants the clip on the spot.</li>
 *   <li><b>Transition order is priority order.</b> {@code Ground → InAir} ("we left the ground") and
 *       {@code Ground → JumpStart} ("we left the ground going up") are both true on the tick a jump
 *       starts, and the first satisfied one wins — so the jump has to be declared first or the
 *       take-off animation never plays and nothing says why.</li>
 * </ol>
 */
public final class CharacterExample {

    private CharacterExample() {
    }

    // ---- the variables the graph runs on. Public, because the tests read them by name ----

    public static final String SPEED = "Speed";
    public static final String VELOCITY = "Velocity";
    public static final String VERTICAL_SPEED = "VerticalSpeed";
    public static final String GROUNDED = "Grounded";
    public static final String FALLING = "Falling";
    public static final String CROUCHING = "Crouching";
    public static final String SPRINTING = "Sprinting";
    public static final String SWIMMING = "Swimming";
    public static final String FACING = "Facing";
    public static final String DIRECTION = "Direction";

    // ---- state names, likewise ----

    public static final String GROUND = "Ground";
    public static final String CROUCH = "Crouch";
    public static final String JUMP_START = "JumpStart";
    public static final String IN_AIR = "InAir";
    public static final String LAND = "Land";
    public static final String SWIM = "Swim";

    /**
     * The speeds the locomotion blend space is laid out over, in blocks per second.
     *
     * <p>Vanilla's own: 4.317 walking, ×1.3 sprinting. The middle sample is where the walk clip
     * gives way to the run, and it is deliberately below the walk speed so that ordinary walking is
     * already past it — a blend space whose samples straddle the speed a character actually travels
     * at spends its whole life cross-fading two clips at half weight, which looks like neither.
     */
    private static final float WALK_SPEED = 1.6f;
    private static final float RUN_SPEED = 4.317f;
    private static final float SPRINT_SPEED = 5.6f;
    private static final float CROUCH_SPEED = 1.3f;
    private static final float SWIM_SPEED = 3.0f;

    /** What {@link #install} produced, and what it could not. */
    public record Installed(String prefabRef, String blueprintRef, String locomotionSpaceRef,
                            String crouchSpaceRef, @Nullable String swimSpaceRef,
                            boolean twoDimensional, float bodyLookLeash,
                            List<String> missingClips) {
    }

    /**
     * <b>How far the body may lag the camera, decided by what the character can animate.</b>
     *
     * <p>The one number that turns the same prefab into either of the two schemes people actually
     * mean by "third person", and it is derived rather than typed because the right answer follows
     * from the clip set:
     *
     * <ul>
     *   <li><b>0 with strafes</b> — the body is welded to the camera, so the angle between facing
     *       and travel becomes the full strafe axis and the 2D blend space above is reachable.
     *       This is vanilla Minecraft's third person as most people describe it, and every
     *       shooter's.</li>
     *   <li><b>180 without</b> — the body turns to face wherever it is going, so a forward walk
     *       cycle is always the correct clip. Press A and the character turns and runs left; press S
     *       and it turns around and runs at the camera.</li>
     * </ul>
     *
     * <p><b>Vanilla's own 50 is deliberately not the fallback</b>, and that is worth stating because
     * it looks like the safe middle. With a one-dimensional clip set it is the <i>worst</i> of the
     * three: the body is allowed to sit up to 50° away from the direction of travel, and there is no
     * clip for a body walking 50° off its own facing — so the legs slide. 50 is only right once the
     * set covers those angles, either with clips or with something that warps them, and neither
     * exists here. Real vanilla gets away with it because a Minecraft player is a box.
     */
    private static float leashFor(boolean twoDimensional) {
        return twoDimensional ? 0f : 180f;
    }

    /**
     * Builds the whole example on {@code sourceName} and writes it into the project.
     *
     * @param sourceName the source model's display name, as it appears in the Resources panel
     * @param clips      which clip plays which role — see {@link ClipSet}
     * @param name       what to call the assets; {@code "Character"} gives {@code Character.esprefab}
     * @throws IllegalStateException when the source is not in the library at all. A <i>clip</i> that
     *                               is missing is not fatal: it is reported in
     *                               {@link Installed#missingClips} and the state that wanted it falls
     *                               back, because an example that refuses to build on a model with
     *                               one animation short is an example nobody can try
     */
    public static Installed install(String sourceName, ClipSet clips, String name) {
        SourceModel source = findSource(sourceName);
        String sourceRef = refOf(SourceModelResource.INSTANCE, sourceName);
        Clips resolved = new Clips(source.uuid(), clips);

        boolean twoDimensional = clips.hasStrafe() && resolved.hasAll(
                clips.walkBack(), clips.strafeLeft(), clips.strafeRight());
        String locomotionRef = writeBlendSpace(locomotionSpace(name, resolved, twoDimensional,
                sourceRef), name + "Locomotion");
        String crouchRef = writeBlendSpace(crouchSpace(name, resolved, sourceRef),
                name + "Crouch");
        String swimRef = resolved.hasAll(clips.swimIdle(), clips.swimForward())
                ? writeBlendSpace(swimSpace(name, resolved, sourceRef), name + "Swim") : null;

        AnimationBlueprint blueprint = buildBlueprint(sourceRef, resolved, locomotionRef, crouchRef,
                swimRef, twoDimensional);
        String blueprintRef = writeAsset(AnimationBlueprintResource.INSTANCE, name + "Locomotion",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        float leash = leashFor(twoDimensional);
        String prefabRef = writePrefab(name, buildPrefab(name, source, blueprintRef, leash));

        if (!resolved.missing.isEmpty()) {
            EntityStudio.LOGGER.warn("[es] the {} example was built without {} — those states fall "
                    + "back to a clip that does exist", name, resolved.missing);
        }
        return new Installed(prefabRef, blueprintRef, locomotionRef, crouchRef, swimRef,
                twoDimensional, leash, List.copyOf(resolved.missing));
    }

    // ---- clips ----

    /**
     * Clip references for one source model, by role, resolved once.
     *
     * <p><b>Scoped to the source's own cache folder.</b> Display names are not unique — two models
     * each having a {@code Walk} is ordinary — and a name-based lookup across the whole library
     * silently picks whichever was indexed first, which produces a character animated by somebody
     * else's skeleton. The cache path carries the source's uuid, so the filter is exact.
     */
    private static final class Clips {

        private final Map<String, String> byName = new LinkedHashMap<>();
        private final List<String> missing = new ArrayList<>();
        private final ClipSet set;

        Clips(String sourceUuid, ClipSet set) {
            this.set = set;
            String marker = "/" + sourceUuid + "/";
            for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
                if (entry.getKey().contains(marker)) {
                    byName.putIfAbsent(entry.getValue(), entry.getKey());
                }
            }
        }

        /** The ref for a role, or the idle clip when that role's animation is not in this source. */
        String or(@Nullable String wanted, String fallbackRole) {
            String found = wanted == null ? null : byName.get(wanted);
            if (found != null) {
                return found;
            }
            if (wanted != null && !missing.contains(wanted)) {
                missing.add(wanted);
            }
            String fallback = byName.get(fallbackRole);
            if (fallback == null) {
                throw new IllegalStateException("this source has neither " + wanted + " nor the "
                        + "fallback " + fallbackRole + " — it is not a character");
            }
            return fallback;
        }

        /** The idle clip, which every fallback lands on and which must exist. */
        String idle() {
            return or(set.idle(), set.idle());
        }

        /** Whether this source really carries the named clip. */
        boolean has(@Nullable String name) {
            return name != null && byName.containsKey(name);
        }

        boolean hasAll(String... names) {
            for (String candidate : names) {
                if (candidate == null || !byName.containsKey(candidate)) {
                    return false;
                }
            }
            return true;
        }
    }

    // ---- blend spaces ----

    /**
     * Idle → walk → run → sprint along speed, and — when the set has strafes — the same row again
     * at ±90° and 180°.
     *
     * <p>The 2D version is what Epic's {@code BS_MM_WalkRunStrafe} is: a character running north
     * while the camera points east plays the sideways clip rather than turning to face its own
     * velocity. Without a strafe set the row at direction 0 is all there is, and the character
     * always faces where it is going — which is honest, and is what {@code ClipSet.hasStrafe} exists
     * to make visible rather than silently approximate.
     */
    private static BlendSpace locomotionSpace(String name, Clips clips, boolean twoDimensional,
                                              String previewSource) {
        var speed = new BlendSpace.Axis(SPEED, 0f, SPRINT_SPEED, 0.15f);
        String idle = clips.idle();
        String walk = clips.or(clips.set.walk(), clips.set.idle());
        String run = clips.or(clips.set.run(), clips.set.walk());
        String sprint = clips.or(clips.set.sprint(), clips.set.run());
        if (!twoDimensional) {
            return new BlendSpace(name + "Locomotion", speed, null, List.of(
                    new BlendSpace.Sample(idle, 0f, 0f),
                    new BlendSpace.Sample(walk, WALK_SPEED, 0f),
                    new BlendSpace.Sample(run, RUN_SPEED, 0f),
                    new BlendSpace.Sample(sprint, SPRINT_SPEED, 0f)), previewSource);
        }
        String back = clips.or(clips.set.walkBack(), clips.set.walk());
        String left = clips.or(clips.set.strafeLeft(), clips.set.walk());
        String right = clips.or(clips.set.strafeRight(), clips.set.walk());
        var direction = new BlendSpace.Axis(DIRECTION, -180f, 180f, 0.15f);
        return new BlendSpace(name + "Locomotion", speed, direction, List.of(
                // standing still is the same pose whichever way the stick was last pointing, so the
                // idle sits on every column: without it the triangulation at speed 0 interpolates
                // between two walk cycles and the character marches on the spot
                new BlendSpace.Sample(idle, 0f, -180f),
                new BlendSpace.Sample(idle, 0f, -90f),
                new BlendSpace.Sample(idle, 0f, 0f),
                new BlendSpace.Sample(idle, 0f, 90f),
                new BlendSpace.Sample(idle, 0f, 180f),

                new BlendSpace.Sample(back, WALK_SPEED, -180f),
                new BlendSpace.Sample(left, WALK_SPEED, -90f),
                new BlendSpace.Sample(walk, WALK_SPEED, 0f),
                new BlendSpace.Sample(right, WALK_SPEED, 90f),
                new BlendSpace.Sample(back, WALK_SPEED, 180f),

                new BlendSpace.Sample(back, RUN_SPEED, -180f),
                new BlendSpace.Sample(left, RUN_SPEED, -90f),
                new BlendSpace.Sample(run, RUN_SPEED, 0f),
                new BlendSpace.Sample(right, RUN_SPEED, 90f),
                new BlendSpace.Sample(back, RUN_SPEED, 180f),

                new BlendSpace.Sample(sprint, SPRINT_SPEED, 0f)), previewSource);
    }

    private static BlendSpace crouchSpace(String name, Clips clips, String previewSource) {
        var speed = new BlendSpace.Axis(SPEED, 0f, CROUCH_SPEED, 0.15f);
        String crouchIdle = clips.or(clips.set.crouchIdle(), clips.set.idle());
        String crouchWalk = clips.or(clips.set.crouchWalk(), clips.set.walk());
        if (clips.set.crouchBack() == null) {
            return new BlendSpace(name + "Crouch", speed, null, List.of(
                    new BlendSpace.Sample(crouchIdle, 0f, 0f),
                    new BlendSpace.Sample(crouchWalk, CROUCH_SPEED, 0f)), previewSource);
        }
        var direction = new BlendSpace.Axis(DIRECTION, -180f, 180f, 0.15f);
        String crouchBack = clips.or(clips.set.crouchBack(), clips.set.crouchWalk());
        return new BlendSpace(name + "Crouch", speed, direction, List.of(
                new BlendSpace.Sample(crouchIdle, 0f, -180f),
                new BlendSpace.Sample(crouchIdle, 0f, 0f),
                new BlendSpace.Sample(crouchIdle, 0f, 180f),
                new BlendSpace.Sample(crouchBack, CROUCH_SPEED, -180f),
                new BlendSpace.Sample(crouchWalk, CROUCH_SPEED, 0f),
                new BlendSpace.Sample(crouchBack, CROUCH_SPEED, 180f)), previewSource);
    }

    private static BlendSpace swimSpace(String name, Clips clips, String previewSource) {
        var speed = new BlendSpace.Axis(SPEED, 0f, SWIM_SPEED, 0.15f);
        return new BlendSpace(name + "Swim", speed, null, List.of(
                new BlendSpace.Sample(clips.or(clips.set.swimIdle(), clips.set.idle()), 0f, 0f),
                new BlendSpace.Sample(clips.or(clips.set.swimForward(), clips.set.walk()),
                        SWIM_SPEED, 0f)), previewSource);
    }

    // ---- the blueprint ----

    private static AnimationBlueprint buildBlueprint(String sourceRef, Clips clips,
                                                     String locomotionRef, String crouchRef,
                                                     @Nullable String swimRef,
                                                     boolean twoDimensional) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        // See the class note: the default keeps a clip's travel in the pose, which for locomotion
        // means the mesh walks away from the body the mover is moving.
        blueprint.setRootMotionMode(RootMotionMode.IGNORE_ROOT_MOTION);

        declare(blueprint, VarType.FLOAT, SPEED);
        declare(blueprint, VarType.VECTOR, VELOCITY);
        declare(blueprint, VarType.FLOAT, VERTICAL_SPEED);
        // true, not false. This is the value the preview and any un-driven instance runs on once
        // the guard above stops the Event Graph writing, and "not grounded" sends the state machine
        // straight to the airborne state — a character that has never moved, falling for ever.
        declare(blueprint, VarType.BOOL, GROUNDED).setDefaultValue(1f);
        declare(blueprint, VarType.BOOL, FALLING);
        declare(blueprint, VarType.BOOL, CROUCHING);
        declare(blueprint, VarType.BOOL, SPRINTING);
        declare(blueprint, VarType.BOOL, SWIMMING);
        declare(blueprint, VarType.FLOAT, FACING);
        declare(blueprint, VarType.FLOAT, DIRECTION);
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint);
        buildMainGraph(main, clips, locomotionRef, crouchRef, swimRef, twoDimensional);
        return blueprint;
    }

    /**
     * Everything the pose graph reads, asked of the mover once and written into variables.
     *
     * <p>One {@code es_get_owning_movement} feeding every reader, which is the pattern that node
     * exists for: resolve the mover as a value and every question after it is visibly about the same
     * object.
     */
    private static void buildEventGraph(AnimationBlueprint blueprint) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = addNode(event, EsMovementNodes.GetOwningMovement.class,
                new Vector2f(-1600, 0));

        // <b>Nothing is written when there is no mover to read.</b> This is the branch every Unreal
        // ABP template opens with — {@code Cast to Character → if invalid, return} — and it is not
        // politeness: the editor preview runs the Event Graph (so does Persona,
        // {@code UAnimInstance::UpdateAnimation} calls {@code BlueprintUpdateAnimation}
        // unconditionally), and there is no entity behind it. Without the guard every reader
        // returns its zero, those zeros are written into the variables every frame, and the preview
        // is permanently "speed 0, not grounded" — which the state machine reads as airborne, and
        // which makes the preview value panel look broken because anything typed in is overwritten
        // a frame later.
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-1400, -420));
        wire(event, mover, "found", guard, "cond");
        wire(event, entry, "next", guard, "in");

        NodeModel velocity = read(event, mover, EsMovementNodes.GetVelocity.class, -1100, -320);
        NodeModel last = set(event, guard, "trueExec", VELOCITY, velocity, "out", -820, -320);
        last = setFrom(event, last, mover, EsMovementNodes.GetSpeed.class, SPEED, -1100, -240);
        last = setFrom(event, last, mover, EsMovementNodes.IsGrounded.class, GROUNDED, -1100, -160);
        last = setFrom(event, last, mover, EsMovementNodes.IsFalling.class, FALLING, -1100, -80);
        last = setFrom(event, last, mover, EsMovementNodes.IsCrouching.class, CROUCHING, -1100, 0);
        last = setFrom(event, last, mover, EsMovementNodes.IsSprinting.class, SPRINTING, -1100, 80);
        last = setFrom(event, last, mover, EsMovementNodes.IsSwimming.class, SWIMMING, -1100, 160);
        last = setFrom(event, last, mover, EsMovementNodes.GetActorYaw.class, FACING, -1100, 240);

        // vertical speed: the Y of the velocity we already read, so a jump can be told from a fall
        NodeModel breakVelocity = addNode(event,
                com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Break.class,
                new Vector2f(-820, 340));
        wire(event, velocity, "out", breakVelocity, "in");
        last = set(event, last, "next", VERTICAL_SPEED, breakVelocity, "y", -520, 340);

        // direction: the angle between where the body faces and where it is actually going, which is
        // the strafe axis. Written whether or not the blend space uses it, because it costs four
        // nodes and its absence is what makes somebody think 2D locomotion is a bigger change than
        // swapping the blend space.
        NodeModel facingSin = addNode(event, EsEventNodes.Sin.class, new Vector2f(-820, 460));
        NodeModel facingCos = addNode(event, EsEventNodes.Cos.class, new Vector2f(-820, 520));
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 490));
        setOption(getFacing, "var", FACING);
        wire(event, getFacing, "out", facingSin, "degrees");
        wire(event, getFacing, "out", facingCos, "degrees");
        NodeModel makeFacing = addNode(event,
                com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Make.class,
                new Vector2f(-620, 460));
        wire(event, facingSin, "out", makeFacing, "x");
        wire(event, facingCos, "out", makeFacing, "z");
        NodeModel flat = addNode(event,
                com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Flatten.class,
                new Vector2f(-620, 600));
        wire(event, velocity, "out", flat, "in");
        NodeModel between = addNode(event,
                com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.YawBetween.class,
                new Vector2f(-420, 520));
        wire(event, makeFacing, "out", between, "from");
        wire(event, flat, "out", between, "to");
        NodeModel wrapped = addNode(event, EsEventNodes.WrapDegrees.class, new Vector2f(-220, 520));
        wire(event, between, "out", wrapped, "degrees");
        set(event, last, "next", DIRECTION, wrapped, "out", 60, 520);
    }

    /** A {@code Set Variable} fed by a movement reader, appended to the execution chain. */
    private static NodeModel setFrom(CustomGraphModelImpl event, NodeModel previous, NodeModel mover,
                                     Class<? extends com.lowdragmc.kilagraph.graph.core.AnnotatedNode> reader,
                                     String variable, float x, float y) {
        NodeModel node = read(event, mover, reader, x, y);
        return set(event, previous, "next", variable, node, "out", x + 280, y);
    }

    private static NodeModel read(CustomGraphModelImpl event, NodeModel mover,
                                  Class<? extends com.lowdragmc.kilagraph.graph.core.AnnotatedNode> reader,
                                  float x, float y) {
        NodeModel node = addNode(event, reader, new Vector2f(x, y));
        wire(event, mover, "out", node, "target");
        return node;
    }

    private static NodeModel set(CustomGraphModelImpl event, NodeModel previous, String previousPort,
                                 String variable, NodeModel value, String valuePort,
                                 float x, float y) {
        NodeModel node = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(x, y));
        setOption(node, "var", variable);
        wire(event, value, valuePort, node, "value");
        wire(event, previous, previousPort, node, "trigger");
        return node;
    }

    private static com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariable declare(
            AnimationBlueprint blueprint, VarType type, String name) {
        var variable = blueprint.addVariable(type);
        blueprint.renameVariable(variable, name);
        return variable;
    }

    // ---- the state machine ----

    private static void buildMainGraph(AnimGraph main, Clips clips, String locomotionRef,
                                       String crouchRef, @Nullable String swimRef,
                                       boolean twoDimensional) {
        CustomGraphModelImpl model = main.graphModel;
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        NodeModel machineNode = model.createNodeWithType(StateMachineNodeModel.class, "Locomotion",
                new Vector2f(-160, 0), null, node -> node.setLocalSubgraph(machine.graphModel),
                SpawnFlags.DEFAULT);
        machineNode.defineNode();
        wire(model, machineNode, "pose", require(model, OutputPoseEditorNode.class), "result");

        var sm = (AnimStateMachineGraphModel) machine.graphModel;
        NodeModel ground = blendSpaceState(sm, GROUND, locomotionRef, twoDimensional, -120, 0);
        NodeModel crouch = blendSpaceState(sm, CROUCH, crouchRef, false, -120, 260);
        NodeModel jumpStart = clipState(sm, JUMP_START, clips.or(clips.set.jumpStart(),
                clips.set.idle()), false, 240, -220);
        NodeModel inAir = clipState(sm, IN_AIR, clips.or(clips.set.jumpLoop(), clips.set.idle()),
                true, 520, -60);
        // Only when there is something to play. A landing state fed the idle clip is a fifth of a
        // second where the character visibly does nothing on touching down, which reads as the
        // transition being broken rather than as a missing animation.
        NodeModel land = clips.set.hasLanding() && clips.has(clips.set.jumpLand())
                ? clipState(sm, LAND, clips.or(clips.set.jumpLand(), clips.set.idle()), false, 240, 160)
                : null;
        NodeModel swim = swimRef == null ? null
                : blendSpaceState(sm, SWIM, swimRef, false, -460, 260);

        wire(sm, require(sm, EntryEditorNode.class), "out", ground, "in");

        // ⚠️ ORDER IS PRIORITY. Everything below leaves Ground, and on the tick a jump starts both
        // "we left the ground" and "we left the ground going up" are true. Declared the other way
        // round, the take-off clip is simply never reached and nothing reports it.
        boolBranch(sm, ground, jumpStart, GROUNDED, false, VERTICAL_SPEED, 0.1f, 0.05f);
        boolBranch(sm, crouch, jumpStart, GROUNDED, false, VERTICAL_SPEED, 0.1f, 0.05f);
        boolRule(sm, ground, inAir, GROUNDED, false, 0.15f);
        boolRule(sm, crouch, inAir, GROUNDED, false, 0.15f);

        boolRule(sm, ground, crouch, CROUCHING, true, 0.15f);
        boolRule(sm, crouch, ground, CROUCHING, false, 0.15f);

        // the take-off clip plays out and hands over; exit time rather than a timer, so re-timing
        // the animation does not need this number changed to match
        exitTimeRule(sm, jumpStart, inAir, 0.85f, 0.1f);
        if (land != null) {
            boolRule(sm, inAir, land, GROUNDED, true, 0.1f);
            exitTimeRule(sm, land, ground, 0.7f, 0.15f);
        } else {
            // straight back, and with a longer blend than a landing would need: the cross-fade is
            // the only thing softening the touchdown, so it is doing the landing's job
            boolRule(sm, inAir, ground, GROUNDED, true, 0.2f);
        }

        if (swim != null) {
            boolRule(sm, ground, swim, SWIMMING, true, 0.2f);
            boolRule(sm, crouch, swim, SWIMMING, true, 0.2f);
            boolRule(sm, inAir, swim, SWIMMING, true, 0.2f);
            boolRule(sm, swim, ground, SWIMMING, false, 0.2f);
        }
    }

    /** A state whose body plays a blend space driven by {@code Speed} (and {@code Direction}). */
    private static NodeModel blendSpaceState(AnimStateMachineGraphModel sm, String name, String ref,
                                             boolean twoDimensional, float x, float y) {
        AnimGraph body = new AnimGraph(true);
        sm.addLocalSubgraph(body.graphModel);
        NodeModel state = sm.createNodeWithType(StateNodeModel.class, name, new Vector2f(x, y), null,
                node -> node.setLocalSubgraph(body.graphModel), SpawnFlags.DEFAULT);
        state.defineNode();

        CustomGraphModelImpl inner = body.graphModel;
        NodeModel player = addNode(inner, BlendSpacePlayerEditorNode.class, new Vector2f(-260, 0));
        setOption(player, "blendSpace", ref);
        NodeModel speed = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, -40));
        setOption(speed, "var", SPEED);
        wire(inner, speed, "out", player, "x");
        if (twoDimensional) {
            NodeModel direction = addNode(inner, GetVariableEditorNodes.GetFloat.class,
                    new Vector2f(-560, 60));
            setOption(direction, "var", DIRECTION);
            wire(inner, direction, "out", player, "y");
        }
        wire(inner, player, "pose", require(inner, OutputPoseEditorNode.class), "result");
        return state;
    }

    /** A state whose body plays one clip. */
    private static NodeModel clipState(AnimStateMachineGraphModel sm, String name, String clipRef,
                                       boolean loop, float x, float y) {
        AnimGraph body = new AnimGraph(true);
        sm.addLocalSubgraph(body.graphModel);
        NodeModel state = sm.createNodeWithType(StateNodeModel.class, name, new Vector2f(x, y), null,
                node -> node.setLocalSubgraph(body.graphModel), SpawnFlags.DEFAULT);
        state.defineNode();

        CustomGraphModelImpl inner = body.graphModel;
        NodeModel player = addNode(inner, SequencePlayerEditorNode.class, new Vector2f(-260, 0));
        setOption(player, "clip", clipRef);
        // Stated rather than left at "UseClip": whether a jump loop is flagged looping in the source
        // file is the exporter's business, and a take-off that loops is a character that never lands.
        setOption(player, "loop", loop ? "Loop" : "Once");
        wire(inner, player, "pose", require(inner, OutputPoseEditorNode.class), "result");
        return state;
    }

    // ---- transitions ----

    /** {@code from → to} when {@code variable} is {@code wanted}. */
    private static void boolRule(AnimStateMachineGraphModel sm, NodeModel from, NodeModel to,
                                 String variable, boolean wanted, float duration) {
        CustomGraphModelImpl rule = ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        wire(rule, readBool(rule, variable, wanted, -260, 0), "out", result, "in");
        setOption(result, "duration", duration);
    }

    /** {@code from → to} when {@code variable} is {@code wanted} <b>and</b> {@code number > above}. */
    private static void boolBranch(AnimStateMachineGraphModel sm, NodeModel from, NodeModel to,
                                   String variable, boolean wanted, String number, float above,
                                   float duration) {
        CustomGraphModelImpl rule = ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        NodeModel value = addNode(rule, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 120));
        setOption(value, "var", number);
        NodeModel gt = addNode(rule, ExprEditorNodes.Gt.class, new Vector2f(-360, 120));
        wire(rule, value, "out", gt, "a");
        setInputConstant(gt, "b", above);
        NodeModel and = addNode(rule, ExprEditorNodes.And.class, new Vector2f(-160, 40));
        wire(rule, readBool(rule, variable, wanted, -360, -40), "out", and, "a");
        wire(rule, gt, "out", and, "b");
        wire(rule, and, "out", result, "in");
        setOption(result, "duration", duration);
    }

    /**
     * {@code from → to} once the clip has played {@code fraction} of the way through.
     *
     * <p>The rule itself is a constant true; what gates it is {@code hasExitTime}, which is the
     * mechanism Unreal uses for the same thing. A timer compared against {@code state_time} would
     * have to be re-tuned every time the clip's length changes, and would be silently wrong until
     * somebody noticed the take-off pose cutting off.
     */
    private static void exitTimeRule(AnimStateMachineGraphModel sm, NodeModel from, NodeModel to,
                                     float fraction, float duration) {
        CustomGraphModelImpl rule = ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        setInputConstant(result, "in", true);
        setOption(result, "hasExitTime", true);
        setOption(result, "exitTime", fraction);
        setOption(result, "duration", duration);
    }

    private static NodeModel readBool(CustomGraphModelImpl rule, String variable, boolean wanted,
                                      float x, float y) {
        NodeModel get = addNode(rule, GetVariableEditorNodes.GetBool.class, new Vector2f(x, y));
        setOption(get, "var", variable);
        if (wanted) {
            return get;
        }
        NodeModel not = addNode(rule, ExprEditorNodes.Not.class, new Vector2f(x + 180, y));
        wire(rule, get, "out", not, "in");
        return not;
    }

    /** Creates the transition and hands back its rule graph, which the wire creates eagerly. */
    private static CustomGraphModelImpl ruleFor(AnimStateMachineGraphModel sm, NodeModel from,
                                                NodeModel to) {
        var wire = connect(sm, from, "out", to, "in");
        var rule = sm.ruleGraphFor(wire.getUid());
        if (rule == null) {
            throw new IllegalStateException("a transition was created without its rule graph");
        }
        return (CustomGraphModelImpl) rule;
    }

    // ---- the prefab ----

    /**
     * The imported model, with the four components that make it a playable character.
     *
     * <p>An {@code animation} component is what an import writes — one clip, no graph — so it is
     * swapped for an {@code animation_blueprint} carrying the same rig. One pose source per object
     * (doc 17), so leaving both on would be an ambiguity rather than a layering.
     */
    private static ESObject buildPrefab(String name, SourceModel source, String blueprintRef,
                                        float bodyLookLeash) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the importer produced nothing for " + source.fileName());
        }
        root.setParent(null, false);

        AnimationComponent imported = root.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent graph = new AnimationBlueprintComponent();
        if (imported != null) {
            graph.setSkeletonRef(imported.skeletonRef());
            graph.copyRigFrom(imported);
            root.removeComponent(imported);
        }
        graph.setBlueprintRef(blueprintRef);
        root.addComponent(graph);

        // and what makes it move, and what makes a person able to move it. Both are components on
        // the prefab because that is the only way anything gets either — there is no field on an
        // entity meaning "can walk" and none meaning "is a player".
        CharacterMovementComponent mover = new CharacterMovementComponent();
        // The one setting that decides third-person feel — see leashFor, which is where the choice
        // and its reasoning live. It is inert on a copy of this prefab that nobody is steering, so
        // the same file spawned as an NPC faces where it walks whatever this says.
        mover.settings().bodyLookLeash = bodyLookLeash;
        root.addComponent(mover);
        root.addComponent(new PlayerInputComponent());
        return root;
    }

    // ---- writing into the project ----

    private static SourceModel findSource(String name) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            if (entry.getValue().equalsIgnoreCase(name)) {
                SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
                if (found != null) {
                    return found;
                }
            }
        }
        throw new IllegalStateException("no source model called '" + name + "' — import one first");
    }

    private static String refOf(Resource<?> resource, String name) {
        for (var entry : AssetLookup.listRefs(resource)) {
            if (entry.getValue().equalsIgnoreCase(name)) {
                return entry.getKey();
            }
        }
        return "";
    }

    private static String writeBlendSpace(BlendSpace space, String name) {
        return writeAsset(BlendSpaceResource.INSTANCE, name, space);
    }

    private static <T> String writeAsset(Resource<T> resource, String name, T value) {
        IResourceProvider<T> provider = fileProvider(resource);
        if (provider == null) {
            throw new IllegalStateException("no writable provider for " + resource.getName());
        }
        IResourcePath path = provider.createSubPath(name);
        provider.addResource(path, value);
        return path.getPathWithType();
    }

    /**
     * Writes a prefab through EntityStudio's own provider — the one the editor's {@code +} button
     * uses — rather than the first writable one.
     *
     * <p>LDLib2's generic file provider does not store a resource at the path that names it: it
     * writes a small compound holding the real path and follows that on read, which the client
     * resolves and the server does not. A reference produced that way points at a pointer, and the
     * failure is "the server cannot read prefabs".
     */
    @SuppressWarnings("unchecked")
    private static String writePrefab(String name, ESObject root) {
        IResourceProvider<PrefabFile> provider = null;
        var instance = PrefabResource.INSTANCE.getResourceInstance();
        for (var byType : List.of(instance.getCustomProviders(), instance.getBuiltinProviders())) {
            for (var providers : byType.values()) {
                for (var candidate : providers) {
                    if (candidate instanceof PrefabProvider) {
                        provider = (IResourceProvider<PrefabFile>) candidate;
                    }
                }
            }
        }
        if (provider == null) {
            throw new IllegalStateException("EntityStudio's prefab provider is not registered");
        }
        IResourcePath path = provider.createSubPath(name);
        provider.addResource(path, new PrefabFile(
                new File(PrefabProvider.prefabsDir(), name + PrefabFile.EXTENSION)));
        PrefabFile written = provider.getResource(path);
        if (written == null || !written.write(root)) {
            throw new IllegalStateException("could not write the prefab " + name);
        }
        return path.getPathWithType();
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> IResourceProvider<T> fileProvider(Resource<T> resource) {
        var instance = resource.getResourceInstance();
        for (var byType : List.of(instance.getCustomProviders(), instance.getBuiltinProviders())) {
            for (var providers : byType.values()) {
                for (var candidate : providers) {
                    if (candidate instanceof FileResourceProvider<?>) {
                        return (IResourceProvider<T>) candidate;
                    }
                }
            }
        }
        return null;
    }
}
