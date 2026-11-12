package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingFootDefinition;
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
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RowListOption;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.StrideWarpingEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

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

    /**
     * How fast a person may drive it — <b>the speed the walk was authored at</b>, and no faster.
     *
     * <p>A player walks at 4.317 and this is under half of that, which is the point: a body moving
     * faster than its one animation covers ground is the whole of foot sliding, and a spider this
     * size moving at a person's pace would be wrong anyway.
     *
     * <p>⚠️ <b>Measured, not assumed.</b> Twice this was tried first, with Stride Warping told to
     * stretch the stride by two to cover it. That is exactly what the sword character does and it
     * worked there; here it left the planted feet sliding at 0.6 to 1.4 blocks a second and not one
     * foot of eight ever locked. The reason is in the asset: these eight legs do <b>not</b> agree
     * on a stride — measured over a walk cycle the feet travel between roughly 1.4 and 2.5 blocks a
     * second — so a body at the authored speed already has each foot a little off, and one scale
     * over all of them multiplies that disagreement instead of removing it. Warping is for a body
     * outrunning its animation, not for an animation that disagrees with itself.
     */
    private static final float MAX_SPEED = WALK_SPEED;

    /** The variable the event graph writes and Stride Warping reads — how much wider to step. */
    private static final String STRIDE_SCALE = "StrideScale";

    /**
     * The box the world collides this animal with — <b>its body, not its legs</b>.
     *
     * <p>⚠️ Without one it is the host's own: a player wearing the spider is 0.6 blocks wide, so the
     * world lets it stand with its face against a wall and three blocks of spider are then inside
     * that wall. That is what "the legs are fused into the block" is — the <b>body</b> overlapping
     * geometry it was never stopped from entering. Foot placement cannot help: it decides where the
     * ends of the legs go, and it was putting them in the right place all along.
     *
     * <p>⚠️⚠️ Measured off the body and not off the whole animal. The legs reach 3.1 units out, and
     * a box that wide would stop the spider six blocks short of every wall — its feet could never
     * reach a step, which is the thing this example is for. A leg crossing the corner of a block is
     * what a real spider's legs do; a torso inside one is not.
     */
    /**
     * <p>⚠️⚠️⚠️ <b>Measured off the model, and off the torso's weights only.</b> The vertices whose
     * dominant joint is {@code body}/{@code Root}/{@code mouth} occupy 1.60 × 1.24 × 2.91 blocks;
     * the whole animal, legs included, is 6.20 × 1.75 × 5.02. Minecraft's box has a square footprint
     * and cannot be either of those exactly, so this is a little wider than the torso and much
     * narrower than the legs — close enough to keep the body out of a wall, loose enough that the
     * feet can still reach one.
     */
    private static final float BODY_WIDTH = 2f;

    private static final float BODY_HEIGHT = 1.4f;
    private static final float BODY_EYE = 1.1f;
    /** A block, because this animal is four of them across — it steps over what a player climbs. */
    private static final float STEP_HEIGHT = 1f;

    /** Far enough back to see all six feet at once: the legs alone span six blocks. */
    private static final float CAMERA_DISTANCE = 11f;
    /** …and above them, or the camera looks along the floor and the feet are edge-on. */
    private static final float CAMERA_HEIGHT = 2f;

    /**
     * Each leg: the marker at its tip, the bone at its hip, the last real bone of the chain, and
     * how many bones it has.
     */
    private record Leg(String marker, String thighBone, String lowerBone, int bones) {}

    /**
     * The six legs that walk on the ground, front pair to back.
     *
     * <p>⚠️ <b>{@code leg_1} is not a leg.</b> The front pair are the arms — measured in the file
     * they reach 3.1 units out in front of the body and the walk carries them a third of a block
     * above the floor all cycle — and a foot placement told to plant them would be reaching for
     * ground under a hand that is not meant to touch any. They stay the animation's.
     *
     * <p>⚠️⚠️ The remaining pairs differ in length — {@code leg_4} is four bones, {@code leg_2} and
     * {@code leg_3} are three — and a number that said otherwise would have Leg IK solving a chain
     * that stops short of the hip.
     */
    private static List<Leg> legs() {
        List<Leg> legs = new ArrayList<>();
        for (String side : List.of("L", "R")) {
            legs.add(new Leg("leg_2_ik_" + side, "leg_2_1_" + side, "leg_2_3_" + side, 3));
            legs.add(new Leg("leg_3_ik_" + side, "leg_3_1_" + side, "leg_3_3_" + side, 3));
            legs.add(new Leg("leg_4_ik_" + side, "leg_4_1_" + side, "leg_4_4_" + side, 4));
        }
        return legs;
    }

    private SpiderExample() {}

    /**
     * The whole example from the library: finds the {@code spider} source, and builds from it.
     * Throws with the source's name in the message when the project has not imported it.
     */
    public static ResourceLocation install(String name) {
        return install(
                name,
                CharacterExample.findSource("spider"),
                CharacterExample.refOf(SourceModelResource.INSTANCE, "spider"));
    }

    /** Writes the blend space, the blueprint and the prefab, and hands back the prefab's id. */
    public static ResourceLocation install(String name, SourceModel source, String sourceRef) {
        // ⚠️ First, because everything below is built from what this re-imports: this model is
        // authored facing −Z (its mouth bone sits there) and the importer's default flip turns it
        // round, so it walks backwards down its own path — see CharacterExample.authoredFacingForward
        source = CharacterExample.authoredFacingForward(source);
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the spider source produced no tree");
        }
        root.setParent(null, false);

        String blendSpaceRef = CharacterExample.writeBlendSpace(locomotion(name, source.uuid()), name + "Locomotion");
        AnimationBlueprint blueprint = blueprint(sourceRef, blendSpaceRef);
        String blueprintRef = CharacterExample.writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Locomotion",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // the import's own clip player has to go — two pose sources on one rig is two writers — but
        // its rig comes across first, or the blueprint has nothing to pose (FoxExample says more)
        var clipPlayer = root.getComponent(AnimationComponent.class);
        var graph = new AnimationBlueprintComponent();
        if (clipPlayer != null) {
            graph.setSkeletonRef(clipPlayer.skeletonRef());
            graph.copyRigFrom(clipPlayer);
            root.removeComponent(clipPlayer);
        }
        graph.setBlueprintRef(blueprintRef);
        root.addComponent(graph);

        CharacterMovementComponent mover = new CharacterMovementComponent();
        // as fast as the feet can be made to cover ground, and no faster — see MAX_SPEED
        mover.settings().characterMovement().maxSpeed = MAX_SPEED;
        // ⚠️ Nothing to say about which way the body faces: that is a producer's flag now
        // (PlayerInputComponent.orientRotationToMovement), this body has no player input, and the
        // walk below pushes along its own facing — so nothing pulls it towards where a camera looks
        root.addComponent(mover);
        // …and something to drive it, so `/es walk 3` sends this spider somewhere: eight feet
        // standing still say nothing about foot placement
        root.addComponent(new WalkForwardComponent());
        // …and the other way to drive it, which is the one worth looking at: WASD. The same three
        // components every playable character has — the bindings, the script that says what the
        // keys mean, and the declaration that they are live while this is worn. ⚠️ It sits happily
        // beside the walk-forward producer above: a mover being driven by a player runs that
        // player's recorded moves and never gathers anything else, so only one of the two is ever
        // heard (WalkForwardComponent says why).
        InputExample.Built input = InputExample.build(name);
        root.addComponent(new PlayerInputComponent());
        // the controller the Look action turns — Unreal's AController, as every playable character carries one
        root.addComponent(new ControllerComponent());
        var script = new ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        var controls = new InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);
        // …and something to see it with. The default third-person camera sits 4 blocks back, which
        // is INSIDE this animal: measured in the file its legs reach 3.1 units from the body, so a
        // person wearing it sees a wall of leg and none of the feet the example is about.
        // …a body the world can collide with, or three blocks of spider sit inside the wall it is
        // standing against (BODY_WIDTH says why it is the torso's size and not the whole animal's)
        var body = new BodyShapeComponent().standing(BODY_WIDTH, BODY_HEIGHT, BODY_EYE);
        // no other box: a spider has no crouch and no swimming pose, and a player's row left in would snap the box back
        // to
        // a player's 0.6 the moment its tag was held
        body.shapes().clear();
        body.setStepHeight(STEP_HEIGHT, true);
        root.addComponent(body);
        // a boom of its own and the lens on its end — the third-person template's two parts
        var boom = new ESObject("CameraBoom");
        var arm = new SpringArmComponent();
        arm.targetArmLength = CAMERA_DISTANCE;
        arm.socketOffset.set(0f, CAMERA_HEIGHT, 0f);
        boom.addComponent(arm);
        var lens = new ESObject("FollowCamera");
        lens.addComponent(new CameraComponent());
        boom.addChild(lens);
        root.addChild(boom);
        return CharacterExample.writePrefab(name, root);
    }

    /** Idle and walk over one axis — the two clips this demo needs. */
    private static BlendSpace locomotion(String name, String sourceUuid) {
        var speed = new BlendSpace.Axis(SPEED, 0f, WALK_SPEED, CharacterExample.AXIS_SMOOTHING);
        return new BlendSpace(
                name + "Locomotion",
                speed,
                null,
                List.of(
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

    /** A clip of this source's import — see {@link CharacterExample#clipIn} for both of its rules. */
    private static String clip(String sourceUuid, String name) {
        String ref = CharacterExample.clipIn(sourceUuid, name);
        if (ref == null) {
            throw new IllegalStateException("the spider import has no clip called '" + name + "'");
        }
        return ref;
    }

    private static AnimationBlueprint blueprint(String sourceRef, String blendSpaceRef) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);
        CharacterExample.declare(blueprint, VarType.FLOAT, SPEED);
        CharacterExample.declare(blueprint, VarType.FLOAT, STRIDE_SCALE, 1f);

        // ---- the Event Graph: the body's speed, guarded the way every template guards it ----
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = CharacterExample.owningMovement(event, -1100, 0);
        NodeModel found = CharacterExample.found(event, mover, -900, 0);
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-700, -200));
        wire(event, found, "out", guard, "cond");
        wire(event, entry, "next", guard, "in");
        NodeModel speed = CharacterExample.read(event, mover, MovementComponent.class, "getGroundSpeed", -460, -120);
        NodeModel last = CharacterExample.set(event, guard, "trueExec", SPEED, speed, MemberNodes.RESULT, -240, -200);

        // How much wider than authored the feet have to step. The blend space's walk sample is laid
        // out at the speed the clip actually covers (WALK_SPEED), so at that speed the ratio is 1
        // and nothing is warped; above it the clip has run out of sample to interpolate towards and
        // its play rate stops rising, so everything past WALK_SPEED would otherwise appear as the
        // planted feet sliding. The node's own clamp keeps it in [1, 2] — never narrower than
        // authored (a standing spider would pull its feet in under itself), never wider than the
        // legs can reach, which is also where MAX_SPEED comes from.
        NodeModel stride = addNode(event, DivideNode.class, new Vector2f(-460, 40));
        wire(event, speed, MemberNodes.RESULT, stride, "a");
        setInputConstant(stride, "b", WALK_SPEED);
        CharacterExample.set(event, last, "next", STRIDE_SCALE, stride, "out", -240, 40);

        // ---- the Anim Graph: locomotion, then the feet ----
        CustomGraphModelImpl model = main.graphModel;
        NodeModel player = addNode(model, BlendSpacePlayerEditorNode.class, new Vector2f(-460, 0));
        setOption(player, "blendSpace", blendSpaceRef);
        NodeModel speedIn = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-720, -40));
        setOption(speedIn, "var", SPEED);
        wire(model, speedIn, "out", player, "x");

        NodeModel warp = addStrideWarping(model, player);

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
        // ⚠️ And further DOWN than a biped's too, which the first version left at the default 1.
        // A body this wide straddles terrain a biped never stands on: with one block of reach below
        // the foot, a leg swung out over a two-deep hole finds nothing, and that leg is handed back
        // to the animation — hanging in the air over the hole while the other five are on rock.
        setOption(feet, "traceSettings/endOffset", 2f);
        // ⚠️⚠️⚠️ The plant window, and the reason the feet were seen to drift forward. Measured over
        // 360 frames of walking: each foot is NEAR the ground for ~75% of them and judged SLOW
        // enough to lock for only ~11% (39/360). The binding constraint is the speed, not the
        // distance — for the other 89% the foot is handed back to the animation, which slides it.
        // 0.6 blocks/s is a biped's number; this walk carries its feet faster than that for most of
        // the stride. ⚠️ Not raised further than this on purpose: the threshold is what separates a
        // stance foot from a swinging one, and a swinging foot that gets locked is a leg stretched
        // backwards from the body.
        setOption(feet, "plantSettings/speedThreshold", 1.2f);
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
                placed.append(RowListOption.SEPARATOR);
                bent.append(RowListOption.SEPARATOR);
            }
            placed.append(FootPlacementLegDefinition.write(placement));
            bent.append(LegIKDefinition.write(ik));
        }
        setOption(feet, "legs", placed.toString());
        wire(model, warp, "pose", feet, "source");

        NodeModel bend = addNode(model, LegIKEditorNode.class, new Vector2f(80, 0));
        setOption(bend, "legs", bent.toString());
        wire(model, feet, "pose", bend, "source");
        wire(model, bend, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    /**
     * Stride Warping on all eight legs, driven by {@link #STRIDE_SCALE}.
     *
     * <p>It is here because the example became drivable: walked by {@code /es walk} the spider goes
     * exactly the speed the blend space asks for and nothing needs warping, but a person holding W
     * goes as fast as the mover allows, and the two feet on the ground would slide the difference.
     * The stride is widened instead, which is what the legs of a real spider do.
     *
     * <p>⚠️ <b>Manual mode</b>, like the sword example's: Graph mode divides by the animation's own
     * root motion speed and this walk is authored in place, so that ratio is zero over zero for
     * ever. The event graph divides by the measured {@link #WALK_SPEED} instead.
     *
     * <p>⚠️⚠️ Eight legs of three and four bones is the shape this node had never run on either. It
     * needs the hip of each chain — the bone the whole leg pivots on — which is {@code leg_N_1_*}
     * here; naming the wrong one warps around a joint halfway down the leg.
     */
    private static NodeModel addStrideWarping(CustomGraphModelImpl model, NodeModel source) {
        NodeModel warp = addNode(model, StrideWarpingEditorNode.class, new Vector2f(-310, 0));
        setOption(warp, "pelvisBone", BoneName.of(BODY_BONE));
        setOption(warp, "strideScaleModifier/clampResult", true);
        // never narrower than authored: SPEED is 0 while it stands, and a ratio of 0 would pull all
        // eight feet in under the body — a spider standing on a pinhead
        setOption(warp, "strideScaleModifier/clampMin", 1f);
        // and never wider than the legs reach; MAX_SPEED is this number times WALK_SPEED, so a
        // player at full speed is exactly at the top of the range rather than sliding past it
        setOption(warp, "strideScaleModifier/clampMax", 2f);
        StringBuilder feet = new StringBuilder();
        for (Leg leg : legs()) {
            var foot = new StrideWarpingFootDefinition();
            // the marker is both, as in the foot placement below: read for where the animation put
            // this foot, written as the goal
            foot.ikFootBone = BoneName.of(leg.marker());
            foot.fkFootBone = BoneName.of(leg.marker());
            foot.thighBone = BoneName.of(leg.thighBone());
            if (!feet.isEmpty()) {
                feet.append(RowListOption.SEPARATOR);
            }
            feet.append(StrideWarpingFootDefinition.write(foot));
        }
        setOption(warp, "feet", feet.toString());
        NodeModel scale = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-500, 80));
        setOption(scale, "var", STRIDE_SCALE);
        wire(model, scale, "out", warp, "strideScale");
        wire(model, source, "pose", warp, "source");
        return warp;
    }
}
