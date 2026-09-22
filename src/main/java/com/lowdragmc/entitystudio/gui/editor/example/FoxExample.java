package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The fox: the smallest character there is, and a tail that swings.</b>
 *
 * <p>{@link CharacterExample} is the whole thing — crouch, swim, flight, montages, a state machine
 * with nine states. This is the other end of the range on purpose: three clips, one blend space, one
 * physics chain, and nothing else. What it is for is <i>looking at</i> an Anim Dynamics chain — mount it on
 * yourself, walk, and the tail lags behind you — and being the smallest complete example of the
 * shape a blueprint has.
 *
 * <pre>
 * Blend space   FoxLocomotion   speed → Survey / Walk / Run
 * Event Graph   mover → Speed
 * Anim Graph    [Blend Space Player] → [Anim Dynamics: b_Tail01_012] → Output Pose
 * </pre>
 *
 * <p>⚠️ The chain is a <b>node in the graph</b>, which is Unreal's shape for AnimDynamics and the
 * reason it can be blended: its Alpha is a pin. Wired between the locomotion and the output, so what
 * it lags behind is the walk cycle rather than the bind pose.
 */
public final class FoxExample {

    /** The source the fox comes from, and the three clips it ships with. */
    public static final String SOURCE = "fox";
    public static final String IDLE = "Survey";
    public static final String WALK = "Walk";
    public static final String RUN = "Run";

    /** The tail, bottom to top — a real three-bone chain in a real imported rig. */
    public static final String TAIL_ROOT = "b_Tail01_012";
    public static final String TAIL_TIP = "b_Tail03_014";
    /** A bone the tail should not swing through — the fox's own hip, right in front of it. */
    public static final String TAIL_BLOCKER = "b_Hip_01";

    public static final String SPEED = "Speed";
    /** How much of the chain's own answer is used — 0 is the animation untouched, 1 is all of it. */
    public static final String TAIL_ALPHA = "TailAlpha";

    /**
     * Two of the tail's authored numbers, named so the scenario can assert they arrived.
     *
     * <p>⚠️ Not decoration. Every option on this node reached the solver as {@code ""} for a while —
     * the export copied them through a String reader — so the tail ran on the solver's defaults no
     * matter what this file said. Motion-only assertions cannot see that: the tail still swings.
     */
    public static final float TAIL_CONE_ANGLE = 30f;
    /**
     * ⚠️ Measured, not picked: {@code AnimDynamicsChainTest.moreStiffnessSagsLess} sweeps a
     * three-bone chain and this is the step where the tip settles within a tenth of the chain's own
     * length of the pose. At 40 it was a seventh — the tail read as hanging off the animal rather
     * than following it, which is exactly the complaint.
     */
    public static final float TAIL_ANGULAR_SPRING = 120f;
    /** Half the thickness of a tail link, in blocks — a fox's tail is a fat brush, not a wire. */
    public static final float TAIL_SPHERE_RADIUS = 0.05f;

    /** Where the samples sit on the speed axis, in blocks per second. */
    private static final float WALK_SPEED = 2f;
    private static final float RUN_SPEED = 5.6f;

    private FoxExample() {
    }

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

        String blendSpaceRef = CharacterExample.writeBlendSpace(
                locomotion(name, source.uuid()), name + "Locomotion");
        AnimationBlueprint blueprint = blueprint(sourceRef, blendSpaceRef);
        String blueprintRef = CharacterExample.writeAsset(AnimationBlueprintResource.INSTANCE,
                name + "Locomotion", AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // ⚠️ The import already put an AnimationComponent on the root, playing the first clip it
        // found. It has to go — two pose sources on one rig is two things writing one pose — but its
        // RIG comes across first: the skeleton it resolved and the bone objects it bound. Without
        // them the blueprint has nothing to pose and produces no chain, no pose and no error.
        var clipPlayer = root.getComponent(
                com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent.class);
        var graph = new AnimationBlueprintComponent();
        if (clipPlayer != null) {
            graph.setSkeletonRef(clipPlayer.skeletonRef());
            graph.copyRigFrom(clipPlayer);
            root.removeComponent(clipPlayer);
        }
        graph.setBlueprintRef(blueprintRef);
        root.addComponent(graph);
        // the mover is what the Event Graph reads Speed off. Without CONTROL on the mount it never
        // pushes the body — it watches whatever is carrying the prefab and fills in its state, which
        // is exactly what a blueprint blending on a host's real speed needs (see ESMountFlags).
        root.addComponent(new CharacterMovementComponent());
        // …and something to drive it, so `/es walk 3` moves this fox. It is the stand-in for an AI
        // and it is what makes the demo a demo: a tail that swings is a tail on a body that is going
        // somewhere, and a fox standing still only sags under its own gravity.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());

        hurtVolumes(root);
        return CharacterExample.writePrefab(name, root);
    }

    /** Idle, walk, run over one axis — the honest shape for a set with no strafes. */
    private static BlendSpace locomotion(String name, String sourceUuid) {
        var speed = new BlendSpace.Axis(SPEED, 0f, RUN_SPEED, 0.15f);
        return new BlendSpace(name + "Locomotion", speed, null, List.of(
                new BlendSpace.Sample(clip(sourceUuid, IDLE), 0f, 0f),
                new BlendSpace.Sample(clip(sourceUuid, WALK), WALK_SPEED, 0f),
                new BlendSpace.Sample(clip(sourceUuid, RUN), RUN_SPEED, 0f)));
    }

    /**
     * A clip of this source's import, by the name the importer gave it.
     *
     * <p>⚠️ Scoped to the source's own cache directory, like {@code CharacterExample.Clips}: clip
     * names are an exporter's and collide across models, so a bare name lookup would happily hand
     * back another character's "Walk".
     */
    private static String clip(String sourceUuid, String name) {
        String marker = "/" + sourceUuid + "/";
        for (var entry : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.listRefs(
                com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE)) {
            if (entry.getKey().contains(marker) && entry.getValue().equals(name)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("the fox import has no clip called '" + name + "'");
    }

    private static AnimationBlueprint blueprint(String sourceRef, String blendSpaceRef) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);
        blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(blueprint.variables().getLast(), SPEED);
        // ⚠️ The tail's Alpha, as a variable rather than a number typed on the node — which is the
        // whole reason a physics chain is a graph node at all. "Go rigid while this is happening" is
        // something the graph knows; wired to a pin it can be answered by a state, a curve or a
        // script, and the fox is where that is demonstrated as well as tested.
        com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults
                .set(blueprint.addVariable(VarType.FLOAT), 1f);
        blueprint.renameVariable(blueprint.variables().getLast(), TAIL_ALPHA);
        blueprint.refreshVariableTypedNodes();

        // ---- the Event Graph: one value, guarded ----
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = addNode(event, EsMovementNodes.GetOwningMovement.class,
                new Vector2f(-900, 0));
        // ⚠️ The guard every Unreal template opens with (Cast to Character → return if invalid), and
        // for the same reason: the editor preview runs the Event Graph with no entity behind it, so
        // without this a zero is written over Speed every frame and the preview can never be walked.
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-700, -200));
        wire(event, mover, "found", guard, "cond");
        wire(event, entry, "next", guard, "in");
        // ⚠️ "trueExec", not "next": this is the first write after the guard, so it hangs off the
        // branch's true side. Everything after it would chain from "next".
        NodeModel speed = CharacterExample.read(event, mover, EsMovementNodes.GetSpeed.class,
                -460, -120);
        CharacterExample.set(event, guard, "trueExec", SPEED, speed, "out", -240, -200);

        // ---- the Anim Graph: locomotion, then the tail ----
        CustomGraphModelImpl model = main.graphModel;
        NodeModel player = addNode(model, BlendSpacePlayerEditorNode.class, new Vector2f(-460, 0));
        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.PinnableOptions
                .write(player, "blendSpace", blendSpaceRef);
        NodeModel speedIn = addNode(model, GetVariableEditorNodes.GetFloat.class,
                new Vector2f(-720, -40));
        setOption(speedIn, "var", SPEED);
        wire(model, speedIn, "out", player, "x");

        NodeModel tail = addNode(model, AnimDynamicsEditorNode.class, new Vector2f(-160, 0));
        setOption(tail, "rootBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of(TAIL_ROOT));
        setOption(tail, "tipBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of(TAIL_TIP));
        // ⚠️ Numbers that look right, not numbers that make a test's signal big. They were 75° and
        // double gravity for exactly that reason, and 75° per link over a three-link tail is 225° of
        // fold: the tail knotted and then wandered. A cone is the whole of what keeps a chain looking
        // like a tail, and 30 is the solver's own default. The cone and the radius are per BODY —
        // Unreal's PhysicsBodyDefinitions — and one row authored for the root is the prototype the
        // rest of the chain is copied from, exactly as Unreal's UpdateChainPhysicsBodyDefinitions does.
        var tailBody = new AnimPhysBodyDefinition();
        tailBody.boundBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(TAIL_ROOT);
        tailBody.coneAngle = TAIL_CONE_ANGLE;
        tailBody.sphereCollisionRadius = TAIL_SPHERE_RADIUS;
        setOption(tail, "bodies", AnimPhysBodyDefinition.write(tailBody));
        setOption(tail, "gravityScale", 1f);
        // ⚠️ …and a spring back to the pose, which is what makes it look like a tail rather than a
        // rope. With stiffness at 0 — Unreal's default, and what this demo shipped with first —
        // gravity always wins: the tail sags until the cone stops it and hangs there.
        setOption(tail, "angularSpringConstant", TAIL_ANGULAR_SPRING);
        // a ball on the hip, so the tail cannot swing through the animal it belongs to
        setOption(tail, "sphericalLimits",
                AnimPhysSphericalLimit.write(new AnimPhysSphericalLimit(TAIL_BLOCKER, 0f, 0f, 0f, 0.22f, false)));
        NodeModel alpha = addNode(model, GetVariableEditorNodes.GetFloat.class,
                new Vector2f(-420, 120));
        setOption(alpha, "var", TAIL_ALPHA);
        wire(model, alpha, "out", tail, "alpha");
        wire(model, player, "pose", tail, "source");
        wire(model, tail, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    /**
     * Three hurt volumes on real bones.
     *
     * <p>Both the radius and the offset are in blocks — a collider is placed at its object's position
     * and heading with the rig's scale left out — so these are the sizes they say they are, in the
     * editor, under F3+B, and in whatever a sword swing asks the collision world.
     */
    private static void hurtVolumes(ESObject root) {
        Map<String, ESObject> byName = new java.util.HashMap<>();
        ESObject.collectByName(root, byName);
        hurtVolume(byName.get("b_Head_05"), 0.22f);
        hurtVolume(byName.get("b_Spine01_02"), 0.30f);
        hurtVolume(byName.get(TAIL_TIP), 0.16f);
    }

    private static void hurtVolume(@Nullable ESObject bone, float radius) {
        if (bone == null) {
            return;
        }
        var collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.SPHERE;
        collider.shape().radius = radius;
        bone.addComponent(collider);
    }
}
