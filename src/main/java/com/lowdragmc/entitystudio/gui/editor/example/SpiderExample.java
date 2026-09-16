package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpingEvaluationMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>A spider — eight legs on the ground.</b> Idle and walk, and the whole point of it: Foot
 * Placement and Leg IK on <b>eight</b> legs of <b>three and four</b> bones each, which is the shape
 * neither of them had ever been run on. Every other character in this project is a biped whose legs
 * are two bones.
 *
 * <p>What the rig gives us, and why it fits: the eight {@code leg_N_ik_L/R} markers sit beside
 * {@code Root} under the armature rather than under it, so their translation keys already are the
 * feet's path in model space — the same shape hf_man has (doc 36 §9.6), and the reason a foot
 * placement can read them as the animation's foot and write them as the goal. ⚠️ Unlike hf_man's,
 * they are <b>not</b> buried: measured straight out of the file they run from −0.035 to 0.43, which
 * is where a spider's feet belong.
 *
 * <p>⚠️ Three settings differ from a biped's on purpose:
 * <ul>
 *   <li><b>No separating distance.</b> Unreal's is a plane through the midpoint of all the feet with
 *       each foot on its own side of it — a two-legged idea. With eight feet around a body the
 *       midpoint is the body's centre and "its own side" means nothing, so it stays 0.</li>
 *   <li><b>A smaller pelvis MaxOffset.</b> A spider's body rides about a third of a block up; the
 *       half-block a biped is allowed would drop it through its own legs.</li>
 *   <li><b>Each leg says how many bones it has.</b> The front and back pairs are four, the middle
 *       two pairs are three, and Leg IK solves whatever it is told — which is the difference
 *       between it and Two Bone IK.</li>
 * </ul>
 */
public final class SpiderExample {

    private static final String IDLE = "idle";
    private static final String WALK = "walk";
    private static final String SPEED = "Speed";
    private static final String BODY_BONE = "Root";

    /**
     * Where the walk sample sits on the speed axis, in blocks a second.
     *
     * <p>⚠️ <b>Measured, not declared</b>:
     * {@code python tools/glb_stride.py spider.glb --clip walk --joint leg_2_ik_L,leg_3_ik_L}
     * reads the middle legs' own translation keys and reports the backward plateau — the speed the
     * animation walks the ground at. Laying the sample anywhere else is the mismatch that made
     * hf_man's feet slide (doc 36 §9.9); measured, the blend space asks for the play rate the clip
     * was authored for and the feet keep up on their own, with no stride warping needed.
     */
    private static final float WALK_SPEED = 1.786f;

    /** Each leg: the marker at its tip, the last real bone of the chain, and how many bones it has. */
    private record Leg(String marker, String lowerBone, int bones) {
    }

    /**
     * The eight legs, front pair to back. ⚠️ The pairs differ in length — {@code leg_1} and
     * {@code leg_4} are four bones, {@code leg_2} and {@code leg_3} are three — and a number that
     * said otherwise would have Leg IK solving a chain that stops short of the hip.
     */
    private static List<Leg> legs() {
        List<Leg> legs = new ArrayList<>();
        for (String side : List.of("L", "R")) {
            legs.add(new Leg("leg_1_ik_" + side, "leg_1_4_" + side, 4));
            legs.add(new Leg("leg_2_ik_" + side, "leg_2_3_" + side, 3));
            legs.add(new Leg("leg_3_ik_" + side, "leg_3_3_" + side, 3));
            legs.add(new Leg("leg_4_ik_" + side, "leg_4_4_" + side, 4));
        }
        return legs;
    }

    private SpiderExample() {
    }

    /**
     * The whole example from the library: finds the {@code spider} source, and builds from it.
     * Throws with the source's name in the message when the project has not imported it.
     */
    public static ResourceLocation install(String name) {
        return install(name, CharacterExample.findSource("spider"),
                CharacterExample.refOf(
                        com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource.INSTANCE, "spider"));
    }

    /** Writes the blend space, the blueprint and the prefab, and hands back the prefab's id. */
    public static ResourceLocation install(String name, SourceModel source, String sourceRef) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the spider source produced no tree");
        }
        root.setParent(null, false);

        String blendSpaceRef = CharacterExample.writeBlendSpace(
                locomotion(name, source.uuid()), name + "Locomotion");
        AnimationBlueprint blueprint = blueprint(sourceRef, blendSpaceRef);
        String blueprintRef = CharacterExample.writeAsset(AnimationBlueprintResource.INSTANCE,
                name + "Locomotion", AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // the import's own clip player has to go — two pose sources on one rig is two writers — but
        // its rig comes across first, or the blueprint has nothing to pose (FoxExample says more)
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
        root.addComponent(new CharacterMovementComponent());
        // …and something to drive it, so `/es walk 3` sends this spider somewhere: eight feet
        // standing still say nothing about foot placement
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        return CharacterExample.writePrefab(name, root);
    }

    /** Idle and walk over one axis — the two clips this demo needs. */
    private static BlendSpace locomotion(String name, String sourceUuid) {
        var speed = new BlendSpace.Axis(SPEED, 0f, WALK_SPEED, 0.15f);
        return new BlendSpace(name + "Locomotion", speed, null, List.of(
                new BlendSpace.Sample(clip(sourceUuid, IDLE), 0f, 0f),
                new BlendSpace.Sample(clip(sourceUuid, WALK), WALK_SPEED, 0f)));
    }

    /**
     * Whether the library can see both clips this example needs yet.
     *
     * <p>⚠️ Parsing a source and the library <b>seeing</b> its clips are two moments, not one: the
     * cache providers pick up what a parse wrote on their own next rescan. A build that runs between
     * the two fails with "has no clip called 'idle'", which is what a freshly adopted glb looks like
     * on a machine that has never parsed it before.
     */
    public static boolean clipsReady() {
        try {
            SourceModel source = CharacterExample.findSource("spider");
            clip(source.uuid(), IDLE);
            clip(source.uuid(), WALK);
            return true;
        } catch (RuntimeException notYet) {
            return false;
        }
    }

    /** A clip of this source's import, scoped to its own cache folder — names collide across models. */
    private static String clip(String sourceUuid, String name) {
        String marker = "/" + sourceUuid + "/";
        for (var entry : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.listRefs(
                com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE)) {
            if (entry.getKey().contains(marker) && entry.getValue().equals(name)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("the spider import has no clip called '" + name + "'");
    }

    private static AnimationBlueprint blueprint(String sourceRef, String blendSpaceRef) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);
        blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(blueprint.variables().getLast(), SPEED);
        blueprint.refreshVariableTypedNodes();

        // ---- the Event Graph: the body's speed, guarded the way every template guards it ----
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = addNode(event, EsMovementNodes.GetOwningMovement.class, new Vector2f(-900, 0));
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-700, -200));
        wire(event, mover, "found", guard, "cond");
        wire(event, entry, "next", guard, "in");
        NodeModel speed = CharacterExample.read(event, mover, EsMovementNodes.GetSpeed.class, -460, -120);
        CharacterExample.set(event, guard, "trueExec", SPEED, speed, "out", -240, -200);

        // ---- the Anim Graph: locomotion, then the feet ----
        CustomGraphModelImpl model = main.graphModel;
        NodeModel player = addNode(model, BlendSpacePlayerEditorNode.class, new Vector2f(-460, 0));
        setOption(player, "blendSpace", blendSpaceRef);
        NodeModel speedIn = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-720, -40));
        setOption(speedIn, "var", SPEED);
        wire(model, speedIn, "out", player, "x");

        NodeModel feet = addNode(model, FootPlacementEditorNode.class, new Vector2f(-160, 0));
        setOption(feet, "pelvisBone", BoneName.of(BODY_BONE));
        setOption(feet, "plantSpeedMode", WarpingEvaluationMode.Graph.name());
        // a third of a block of body over the ground, so half a block of pelvis travel is too much
        setOption(feet, "pelvisSettings/maxOffset", 0.2f);
        // ⚠️ A longer probe than a biped's, because these legs lift further: measured, a walking
        // spider carries a foot two thirds of a block up at the top of its swing, and a probe that
        // starts only 0.75 above the foot finds nothing there — the foot is then the animation's for
        // those frames, which reads as one leg of eight not knowing where the ground is.
        setOption(feet, "traceSettings/startOffset", -2f);
        StringBuilder placed = new StringBuilder();
        StringBuilder bent = new StringBuilder();
        for (Leg leg : legs()) {
            var placement = new FootPlacementLegDefinition();
            // the marker is both, as on every rig whose legs end in one: read for where the
            // animation put this foot, written as the goal the Leg IK below bends onto
            placement.fkFootBone = BoneName.of(leg.marker());
            placement.ikFootBone = BoneName.of(leg.marker());
            placement.lowerBone = BoneName.of(leg.lowerBone());
            placement.numBonesInLimb = leg.bones();
            var ik = new LegIKDefinition();
            ik.ikFootBone = BoneName.of(leg.marker());
            ik.fkFootBone = BoneName.of(leg.marker());
            ik.lowerBone = BoneName.of(leg.lowerBone());
            ik.numBonesInLimb = leg.bones();
            if (!placed.isEmpty()) {
                placed.append(FootPlacementEditorNode.ROW_SEPARATOR);
                bent.append(LegIKEditorNode.ROW_SEPARATOR);
            }
            placed.append(FootPlacementLegDefinition.write(placement));
            bent.append(LegIKDefinition.write(ik));
        }
        setOption(feet, "legs", placed.toString());
        wire(model, player, "pose", feet, "source");

        NodeModel bend = addNode(model, LegIKEditorNode.class, new Vector2f(80, 0));
        setOption(bend, "legs", bent.toString());
        wire(model, feet, "pose", bend, "source");
        wire(model, bend, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    /** The node type this example is here to exercise, for a test that wants to find it. */
    public static String footPlacementTypeId() {
        return NodeTypeIds.FOOT_PLACEMENT;
    }
}
