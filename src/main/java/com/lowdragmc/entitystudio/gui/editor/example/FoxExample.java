package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The fox: the smallest character there is, and a tail that swings.
 *
 * <p>The other end of the range from {@link CharacterExample}, on purpose: three clips, one blend space, one physics
 * chain. It is for looking at an Anim Dynamics chain (mount it on yourself, walk, and the tail lags behind you) and
 * for being the smallest complete example of a blueprint's shape.
 *
 * <pre>
 * Blend space   FoxLocomotion   speed → Survey / Walk / Run
 * Event Graph   mover → Speed
 * Anim Graph    [Blend Space Player] → [Anim Dynamics: b_Tail01_012] → Output Pose
 * </pre>
 *
 * <p>The chain is a node in the graph, Unreal's shape for AnimDynamics and the reason it can be blended: its Alpha is
 * a pin. Wired between the locomotion and the output, so it lags behind the walk cycle rather than the bind pose.
 */
public final class FoxExample {

    /** The source the fox comes from, and the three clips it ships with. */
    public static final String SOURCE = "fox";

    public static final String IDLE = "Survey";
    public static final String WALK = "Walk";
    public static final String RUN = "Run";

    /** The tail, bottom to top: a real three-bone chain in a real imported rig. */
    public static final String TAIL_ROOT = "b_Tail01_012";

    public static final String TAIL_TIP = "b_Tail03_014";
    /** A bone the tail should not swing through: the fox's own hip, right in front of it. */
    public static final String TAIL_BLOCKER = "b_Hip_01";

    public static final String SPEED = "Speed";
    /** How much of the chain's own answer is used: 0 is the animation untouched, 1 is all of it. */
    public static final String TAIL_ALPHA = "TailAlpha";

    /**
     * Two of the tail's authored numbers, named so the scenario can assert they arrived: every option on this node
     * once reached the solver as {@code ""} (the export copied them through a String reader), so the tail ran on the
     * solver's defaults, and motion-only assertions cannot see that because the tail still swings.
     */
    public static final float TAIL_CONE_ANGLE = 30f;
    /**
     * Measured, not picked: {@code AnimDynamicsChainTest.moreStiffnessSagsLess} sweeps a three-bone chain, and this is
     * the step where the tip settles within a tenth of the chain's length of the pose. At 40 it was a seventh, and the
     * tail read as hanging off the animal rather than following it.
     */
    public static final float TAIL_ANGULAR_SPRING = 120f;
    /** Half the thickness of a tail link, in blocks: a fox's tail is a fat brush, not a wire. */
    public static final float TAIL_SPHERE_RADIUS = 0.05f;

    /** Where the samples sit on the speed axis, in blocks per second. */
    private static final float WALK_SPEED = 2f;

    private static final float RUN_SPEED = 5.6f;

    private FoxExample() {}

    /**
     * Writes the blend space, the blueprint and the prefab, and hands back the prefab's id.
     *
     * @param name the prefab's name; the assets are named after it
     */
    public static ResourceLocation install(String name, SourceModel source, String sourceRef) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the fox source produced no tree");
        }
        // the model root IS the prefab root, exactly as an import writes it
        root.setParent(null, false);

        String blendSpaceRef = CharacterExample.writeBlendSpace(locomotion(name, source.uuid()), name + "Locomotion");
        AnimationBlueprint blueprint = blueprint(sourceRef, blendSpaceRef);
        String blueprintRef = CharacterExample.writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Locomotion",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // The import put an AnimationComponent on the root, playing the first clip it found. It has to go (two pose
        // sources on one rig write one pose), but its rig comes across first: the skeleton it resolved and the bone
        // objects it bound. Without them the blueprint has nothing to pose and produces no chain, no pose, no error.
        var clipPlayer = root.getComponent(AnimationComponent.class);
        var graph = new AnimationBlueprintComponent();
        if (clipPlayer != null) {
            graph.setSkeletonRef(clipPlayer.skeletonRef());
            graph.copyRigFrom(clipPlayer);
            root.removeComponent(clipPlayer);
        }
        graph.setBlueprintRef(blueprintRef);
        root.addComponent(graph);
        // the mover is what the Event Graph reads Speed off. Without CONTROL on the mount it never pushes the body:
        // it watches whatever carries the prefab and fills in its state, which is what a blueprint blending on a
        // host's real speed needs (see ESMountFlags).
        root.addComponent(new CharacterMovementComponent());
        // and something to drive it, so `/es walk 3` moves this fox: a stand-in for an AI, because a tail swings on
        // a body going somewhere, and a fox standing still only sags under its own gravity
        root.addComponent(new WalkForwardComponent());

        hurtVolumes(root);
        return CharacterExample.writePrefab(name, root);
    }

    /** Idle, walk, run over one axis: the honest shape for a set with no strafes. */
    private static BlendSpace locomotion(String name, String sourceUuid) {
        var speed = new BlendSpace.Axis(SPEED, 0f, RUN_SPEED, CharacterExample.AXIS_SMOOTHING);
        return new BlendSpace(
                name + "Locomotion",
                speed,
                null,
                List.of(
                        new BlendSpace.Sample(clip(sourceUuid, IDLE), 0f, 0f),
                        new BlendSpace.Sample(clip(sourceUuid, WALK), WALK_SPEED, 0f),
                        new BlendSpace.Sample(clip(sourceUuid, RUN), RUN_SPEED, 0f)));
    }

    /**
     * A clip of this source's import, by the name the importer gave it: scoped to this source's cache folder and
     * matched on the name in the path, for the reasons in {@link CharacterExample#clipIn}.
     */
    private static String clip(String sourceUuid, String name) {
        String ref = CharacterExample.clipIn(sourceUuid, name);
        if (ref == null) {
            throw new IllegalStateException("the fox import has no clip called '" + name + "'");
        }
        return ref;
    }

    private static AnimationBlueprint blueprint(String sourceRef, String blendSpaceRef) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);
        blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(blueprint.variables().getLast(), SPEED);
        // The tail's Alpha as a variable rather than a number on the node, the reason a physics chain is a graph
        // node at all: "go rigid while this is happening" is something the graph knows, and wired to a pin it can
        // be answered by a state, a curve or a script. The fox demonstrates and tests that.
        EsVariableDefaults.set(blueprint.addVariable(VarType.FLOAT), 1f);
        blueprint.renameVariable(blueprint.variables().getLast(), TAIL_ALPHA);
        blueprint.refreshVariableTypedNodes();

        // ---- the Event Graph: one value, guarded ----
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = CharacterExample.owningMovement(event, -1100, 0);
        NodeModel found = CharacterExample.found(event, mover, -900, 0);
        // The guard every Unreal template opens with (Cast to Character, return if invalid), for the same reason:
        // the editor preview runs the Event Graph with no entity behind it, and without this a zero is written over
        // Speed every frame and the preview can never be walked.
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-700, -200));
        wire(event, found, "out", guard, "cond");
        wire(event, entry, "next", guard, "in");
        // "trueExec", not "next": the first write after the guard hangs off the branch's true side; anything after
        // it would chain from "next"
        NodeModel speed = CharacterExample.read(event, mover, MovementComponent.class, "getGroundSpeed", -460, -120);
        CharacterExample.set(event, guard, "trueExec", SPEED, speed, MemberNodes.RESULT, -240, -200);

        // ---- the Anim Graph: locomotion, then the tail ----
        CustomGraphModelImpl model = main.graphModel;
        NodeModel player = addNode(model, BlendSpacePlayerEditorNode.class, new Vector2f(-460, 0));
        setOption(player, "blendSpace", blendSpaceRef);
        NodeModel speedIn = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-720, -40));
        setOption(speedIn, "var", SPEED);
        wire(model, speedIn, "out", player, "x");

        NodeModel tail = addNode(model, AnimDynamicsEditorNode.class, new Vector2f(-160, 0));
        setOption(tail, "rootBone", BoneName.of(TAIL_ROOT));
        setOption(tail, "tipBone", BoneName.of(TAIL_TIP));
        // Numbers that look right, not numbers that make a test's signal big. They were once 75° and double gravity
        // for the signal, and 75° per link over a three-link tail is 225° of fold: the tail knotted and wandered. The
        // cone is what keeps a chain looking like a tail, and 30 is the solver's own default. The cone and the radius
        // are per body (Unreal's PhysicsBodyDefinitions); one row authored for the root is the prototype the rest of
        // the chain is copied from, as Unreal's UpdateChainPhysicsBodyDefinitions does.
        var tailBody = new AnimPhysBodyDefinition();
        tailBody.boundBone = BoneName.of(TAIL_ROOT);
        tailBody.coneAngle = TAIL_CONE_ANGLE;
        tailBody.sphereCollisionRadius = TAIL_SPHERE_RADIUS;
        setOption(tail, "bodies", AnimPhysBodyDefinition.write(tailBody));
        setOption(tail, "gravityScale", 1f);
        // and a spring back to the pose, which makes it a tail rather than a rope: at stiffness 0 (Unreal's default)
        // gravity always wins, and the tail sags until the cone stops it and hangs there
        setOption(tail, "angularSpringConstant", TAIL_ANGULAR_SPRING);
        // a ball on the hip, so the tail cannot swing through the animal it belongs to
        setOption(
                tail,
                "sphericalLimits",
                AnimPhysSphericalLimit.write(new AnimPhysSphericalLimit(TAIL_BLOCKER, 0f, 0f, 0f, 0.22f, false)));
        NodeModel alpha = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-420, 120));
        setOption(alpha, "var", TAIL_ALPHA);
        wire(model, alpha, "out", tail, "alpha");
        wire(model, player, "pose", tail, "source");
        wire(model, tail, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    /**
     * Three hurt volumes on real bones.
     *
     * <p>Radius and offset are in blocks (a collider is placed at its object's position and heading with the rig's
     * scale left out), so these are the sizes they say in the editor, under F3+B, and to a sword swing's query.
     */
    private static void hurtVolumes(ESObject root) {
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(root, byName);
        hurtVolume(byName.get("b_Head_05"), 0.22f);
        hurtVolume(byName.get("b_Spine01_02"), 0.30f);
        hurtVolume(byName.get(TAIL_TIP), 0.16f);
    }

    private static void hurtVolume(@Nullable ESObject bone, float radius) {
        if (bone == null) {
            return;
        }
        bone.addComponent(ColliderComponent.hurtBox(EsShape.sphere(radius)));
    }
}
