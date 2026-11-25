package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigBindings;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.RigLocomotor;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.WalkingRig;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ControlRigEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigs;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

/**
 * The spider again, with no walk animation: its six walking legs are stepped by a Control Rig, which is what this
 * example is here to show running. {@link SpiderExample} is the same animal on an authored walk; install both and
 * wear them in turn.
 *
 * <p>The blueprint is the idle clip, a Control Rig node and the output, with the rig's two variables as pins on the
 * node: the step height typed on its pin, the body's height wired to a variable of the blueprint
 * ({@link #BODY_HEIGHT}). The rig is written in Java
 * ({@link WalkingRig}, told which bones are legs by {@link #config}) and registered under {@link #RIG}, which is the
 * name the node holds.
 *
 * <p>What it can do that the animated one cannot: the feet are put down where the ground is and stay there until
 * they lift, at any speed and turning any way, because nothing is played back. So it is driven faster than the walk
 * clip covers ground ({@link #MAX_SPEED}) with no stride to warp.
 */
public final class SpiderRigExample {

    /** The rig's id. Registered by {@link #register}; a Control Rig node names it. */
    public static final ResourceLocation RIG =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "example/spider_walk");

    /**
     * What the rig asset {@link #installGraph} writes is called, after the prefab's name: the same rig with its
     * logic a graph of nodes rather than a Java class ({@code WalkingRig.graphAsset}), a file in the library to be
     * opened and changed where the other is a name a class is registered under.
     */
    public static final String RIG_ASSET_SUFFIX = "Walk";

    private static final String IDLE = "idle";
    private static final String BODY_BONE = "Root";
    /** The blueprint's variable wired into the rig's body height pin. */
    public static final String BODY_HEIGHT = "BodyHeight";

    /** Blocks a second: under a player's 4.317, and well over the 1.786 the authored walk is held to. */
    static final float MAX_SPEED = 3f;

    /**
     * Degrees a second it turns to face the way it is driven: a third of what a person's character turns at. Its legs
     * step after a turning body only so fast, and turning faster leaves its feet so far round that a step swings a
     * foot from one side of its hip to the other, under it, in a frame or two. Measured turning on the spot and
     * starting off the other way: 180 keeps every leg arched, 250 does not.
     */
    static final float TURNING_RATE = 180f;

    private SpiderRigExample() {}

    /**
     * Registers the rig. Separate from {@link #install} for the same reason {@code JavaGasExample.register} is: a
     * mod would call this from its own initialisation and never build the example's prefab. Called so when the
     * client sets up, which is why a Control Rig row has this rig to offer before the example was ever built.
     */
    public static void register() {
        ControlRigs.register(RIG, WalkingRig.definition(config()));
    }

    /**
     * Which of the spider's bones are legs, and how it steps.
     *
     * <p>Three pairs walk ({@code leg_1} are its arms, carried off the ground, and stay the idle clip's). The middle
     * pair steps half a stride behind the other two and the two feet of a pair alternate, which makes the two
     * tripods an insect walks on: front and back of one side with the middle of the other.
     *
     * <p>The numbers are this animal's size: legs spanning six blocks, a body a third of a block off the ground. The
     * top speed is over what a person can drive it at ({@link #MAX_SPEED}) so that feet left behind by a turn catch
     * up; the stride at that speed is a block and a half.
     */
    static WalkingRig.Config config() {
        WalkingRig.Config config = new WalkingRig.Config();
        config.pelvisBone = BODY_BONE;
        for (String side : List.of("L", "R")) {
            config.legs.add(new WalkingRig.Leg("leg_2_1_" + side, "leg_2_3_" + side, "leg_2_ik_" + side, 0));
            config.legs.add(new WalkingRig.Leg("leg_3_1_" + side, "leg_3_3_" + side, "leg_3_ik_" + side, 1));
            config.legs.add(new WalkingRig.Leg("leg_4_1_" + side, "leg_4_4_" + side, "leg_4_ik_" + side, 2));
        }
        config.footSetPhaseOffsets = new float[] {0f, 0.5f, 0f};
        config.footRadius = 0.1f;
        // a leg that ends in a point, in a rest pose whose points are not all on the ground
        config.markerFootHeight = false;
        config.footHeight = 0f;

        RigLocomotor.MovementSettings movement = config.settings.movement;
        movement.minimumStepLength = 0.35f;
        movement.speedMin = 0.6f;
        movement.speedMax = 4.5f;
        movement.phaseSpeedMin = 1.6f;
        movement.phaseSpeedMax = 3f;
        movement.acceleration = 14f;
        movement.deceleration = 7f;

        RigLocomotor.StepSettings stepping = config.settings.stepping;
        stepping.percentOfStrideInAir = 0.4f;
        stepping.airExtensionAtMaxSpeed = 0.15f;
        stepping.stepHeight = 0.55f;
        // Two blocks and a bit up or down under each foot: its legs are long enough to stand with some feet in a
        // ditch two deep, or on a wall two high, beside it, and a foot looks for ground no further than this.
        stepping.maxCollisionHeight = 2.5f;

        RigLocomotor.PelvisSettings pelvis = config.settings.pelvis;
        pelvis.bobOffset = -0.06f;
        return config;
    }

    /** Finds the {@code spider} source in the library and builds from it, walked by the rig written in Java. */
    public static ResourceLocation install(String name) {
        return install(
                name,
                CharacterExample.findSource("spider"),
                CharacterExample.refOf(SourceModelResource.INSTANCE, "spider"));
    }

    /** Registers the rig, writes the blueprint and the prefab, and hands back the prefab's id. */
    public static ResourceLocation install(String name, SourceModel source, String sourceRef) {
        register();
        return install(name, source, sourceRef, RIG.toString());
    }

    /**
     * The same spider walked by the same rig as a graph of nodes, written into the library as a rig asset
     * ({@code <name>} and {@link #RIG_ASSET_SUFFIX}) which the blueprint's node names: nothing of it is registered
     * in Java, so it is still there after a restart.
     */
    public static ResourceLocation installGraph(String name) {
        return installGraph(
                name,
                CharacterExample.findSource("spider"),
                CharacterExample.refOf(SourceModelResource.INSTANCE, "spider"));
    }

    public static ResourceLocation installGraph(String name, SourceModel source, String sourceRef) {
        // Through the editor's own document, as a rig saved from the editor is: the file then holds the graph as
        // it is drawn beside the graph the game runs, and the model the editor's viewport tries the rig on. The
        // rig itself is still the one made in Java.
        ControlRigDocument document =
                ControlRigDocument.fromPayload(ControlRigCodec.write(WalkingRig.graphAsset(config())), true);
        document.setPreviewSubject(PreviewSubject.source(sourceRef));
        // and its idle clip under the rig there, as the blueprint has it: the legs bent as they stand, not the
        // model's reference pose, and with the viewport walking the body, the same walk the game shows
        document.setPreviewAnimation(CharacterExample.clipIn(source.uuid(), IDLE));
        String rigRef =
                CharacterExample.writeAsset(ControlRigResource.INSTANCE, name + RIG_ASSET_SUFFIX, document.toPayload());
        return install(name, source, sourceRef, rigRef);
    }

    private static ResourceLocation install(String name, SourceModel source, String sourceRef, String rig) {
        // as in SpiderExample: this model is authored facing the way it walks, and is built from as such
        source = CharacterExample.authoredFacingForward(source);
        String idle = CharacterExample.clipIn(source.uuid(), IDLE);
        if (idle == null) {
            throw new IllegalStateException("the spider import has no clip called '" + IDLE + "'");
        }
        String blueprintRef = CharacterExample.writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Rig",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint(sourceRef, idle, rig)));
        return SpiderExample.assemble(name, source, blueprintRef, MAX_SPEED, TURNING_RATE);
    }

    private static AnimationBlueprint blueprint(String sourceRef, String idleRef, String rigRef) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);
        CharacterExample.declare(blueprint, VarType.FLOAT, BODY_HEIGHT, 0f);

        CustomGraphModelImpl model = main.graphModel;
        // the idle clip under everything: the body breathes and the arms move, and the legs' pose in it is where
        // each leg starts bending from every frame
        NodeModel idle = addNode(model, SequencePlayerEditorNode.class, new Vector2f(-460, 0));
        setOption(idle, "clip", idleRef);
        setOption(idle, "loop", "Loop");
        NodeModel rig = addNode(model, ControlRigEditorNode.class, new Vector2f(-160, 0));
        setOption(rig, ControlRigEditorNode.OPTION_RIG, rigRef);
        // the rig's two variables as pins: the step height typed on its pin, the body's height wired to a variable
        // of the blueprint, which is where a script or the Event Graph would set it from
        var stepHeight =
                new ControlRigBindings.PinSpec(ControlRigBindings.Target.VARIABLE, false, WalkingRig.STEP_HEIGHT);
        var bodyHeight =
                new ControlRigBindings.PinSpec(ControlRigBindings.Target.VARIABLE, false, WalkingRig.BODY_HEIGHT);
        setOption(rig, ControlRigBindings.OPTION_PINS, ControlRigBindings.writePins(List.of(stepHeight, bodyHeight)));
        setInputConstant(rig, ControlRigBindings.pinPort(stepHeight), config().settings.stepping.stepHeight);
        NodeModel height = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-420, 160));
        setOption(height, "var", BODY_HEIGHT);
        wire(model, height, "out", rig, ControlRigBindings.pinPort(bodyHeight));
        wire(model, idle, "pose", rig, "source");
        wire(model, rig, "pose", require(model, OutputPoseEditorNode.class), "result");
        return blueprint;
    }
}
