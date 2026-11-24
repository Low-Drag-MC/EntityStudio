package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkBoneSetting;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkEffector;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkRootBehavior;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkSettings;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.RigMapping;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * A mechanical arm of blocks whose elbow only bends one way, reaching for a target with a Full Body IK node: no model,
 * no animation, nothing imported. Its rig is a graph written into the library, to be opened in the rig editor, where
 * selecting the Full Body IK node draws how far each limited joint may turn, and the numbers that say so are in the
 * node's Details.
 *
 * <p>Four bones up from a plinth ({@code base}, {@code upper}, {@code lower}, {@code hand}), standing a little bent as
 * made: a reference pose with the elbow straight leaves a tightly limited solve no way to tell which way to bend it
 * once the target comes in close. The elbow ({@code lower}) turns only about its own X axis, from straight to well
 * bent, and is locked about the other two; it prefers to bend forwards when the arm is squashed. The shoulder is free.
 *
 * <p>The target is a control the rig reaches the hand for. While the rig's {@link #SWEEP} variable is on, the rig moves
 * the target itself every frame, by its own clock, along a path that comes close in over the shoulder and swings
 * round behind it: places an elbow with no limit folds backwards to reach. Off, as it is in the editor, the target
 * stays where it is put, and is dragged about in the rig editor's preview. In the world the prefab's script turns it
 * on, so the target sweeps as smoothly as frames are drawn: nothing waits on the game's ticks.
 *
 * <p>In the world the prefab is the skeleton the rig poses, one object a bone with a block on it, and the gold block
 * an output of the target control. The skeleton is generated, so the rig editor has something to preview the rig on:
 * the prefab itself is its preview.
 */
public final class FullBodyIkArmExample {

    /** The rig's bones, root first: also the skeleton's joints, which the rig's bones pose by name. */
    public static final String BASE = "base";

    public static final String UPPER = "upper";
    public static final String LOWER = "lower";
    public static final String HAND = "hand";

    /** The control the hand reaches for. */
    public static final String TARGET = "Target";

    /** The gold block's object, which an output puts where the target control is. */
    public static final String TARGET_OBJECT = "Target";

    /** The input variable that has the rig sweep the target round by itself. */
    public static final String SWEEP = "Sweep";

    /** What the rig asset is called, after the prefab's name. */
    public static final String RIG_SUFFIX = "Rig";

    static final float PLINTH = 0.25f;
    static final float SHOULDER = 0.35f;
    static final float UPPER_LENGTH = 1.3f;
    static final float LOWER_LENGTH = 1.1f;

    /** How the arm stands as made, in degrees about X: the shoulder leaning forwards, the elbow bent on from it. */
    static final float SHOULDER_LEAN = 20f;

    static final float ELBOW_BEND = 30f;

    /** How far the elbow may turn from how it is made: back to straight, and on to bent double less a little. */
    static final float ELBOW_MIN = -ELBOW_BEND;

    static final float ELBOW_MAX = 110f;

    /** Where the target starts: out in front, a little to the side, where the arm reaches without much bending. */
    static final Vector3f TARGET_START = new Vector3f(0.6f, 1.6f, 1.4f);

    private FullBodyIkArmExample() {}

    // ---------------------------------------------------------------------------------------------- the rig

    /** The rig as it is saved: bones, target, variable and graph. */
    public static ControlRigAsset rigAsset() {
        ControlRigAsset asset = ControlRigAsset.of(definition());
        if (asset == null) {
            throw new IllegalStateException("the arm's rig has no graph");
        }
        return asset;
    }

    /** The rig, ready to run. */
    public static ControlRigDefinition definition() {
        return definition(boneSettings());
    }

    /** The same rig with other bone settings on its Full Body IK node: for comparing an elbow with no limit. */
    static ControlRigDefinition definition(RigArray boneSettings) {
        return ControlRigDefinition.builder()
                .hierarchy(h -> {
                    RigBoneElement base = h.addBone(BASE, null, at(0f, PLINTH, 0f, 0f));
                    RigBoneElement upper = h.addBone(UPPER, base, at(0f, SHOULDER, 0f, SHOULDER_LEAN));
                    RigBoneElement lower = h.addBone(LOWER, upper, at(0f, UPPER_LENGTH, 0f, ELBOW_BEND));
                    h.addBone(HAND, lower, at(0f, LOWER_LENGTH, 0f, 0f));
                    h.addControl(
                            TARGET,
                            null,
                            target(),
                            new RigControlValue()
                                    .setIdentity(RigControlType.POSITION)
                                    .setVector(TARGET_START.x, TARGET_START.y, TARGET_START.z),
                            null,
                            halfSize());
                })
                .variables(v -> v.input(SWEEP, RigType.BOOL, false))
                .graph(graph(boneSettings))
                .build();
    }

    /** The bone settings typed on the Full Body IK node: the elbow's hinge. */
    public static RigArray boneSettings() {
        RigArray settings = new RigArray(FullBodyIkBoneSetting.TYPE);
        settings.add(new FullBodyIkBoneSetting()
                .bone(RigElementKey.bone(LOWER))
                .limit(RigAxis.X, ELBOW_MIN, ELBOW_MAX)
                .lock(RigAxis.Y)
                .lock(RigAxis.Z)
                .preferredAngles(30f, 0f, 0f));
        return settings;
    }

    /** The solve's settings typed on the node: the plinth stays where it stands. */
    public static FullBodyIkSettings solveSettings() {
        return new FullBodyIkSettings().iterations(30).rootBehavior(FullBodyIkRootBehavior.PIN_TO_INPUT);
    }

    /**
     * Forwards Solve: with {@link #SWEEP} on, the target put on its path for the time the rig has run; then the hand
     * reached for wherever the target is, its elbow within its limits.
     *
     * <p>The path, in blocks: {@code x = 1.5 sin(0.55 t)}, {@code z = 0.3 + 1.1 cos(0.55 t)},
     * {@code y = 1.4 + 0.9 sin(1.3 t)}: side to side in front, round behind the shoulder, up over it and down low,
     * close in where it passes over the shoulder.
     */
    public static RigGraph graph() {
        return graph(boneSettings());
    }

    private static RigGraph graph(RigArray boneSettings) {
        RigGraphBuilder g = new RigGraphBuilder();
        var time = g.unit("time.absolute_time").out("result");
        var x = wave(g, time, 0.55f, "math.float.sin", 1.5f, 0f);
        var z = wave(g, time, 0.55f, "math.float.cos", 1.1f, 0.3f);
        var y = wave(g, time, 1.3f, "math.float.sin", 0.9f, 1.4f);
        var path = g.unit("math.vector.make").in("x", x).in("y", y).in("z", z);
        var sweep = g.branch().in("condition", g.getVariable(SWEEP).out("value"));
        g.event(RigEvents.FORWARDS_SOLVE).then(sweep);
        sweep.on(
                "true",
                g.unit("control.set_vector")
                        .set("control", TARGET)
                        .in("value", path.out("result"))
                        .set("space", RigSpace.GLOBAL));

        var target = g.unit("hierarchy.get_transform")
                .set("item", RigElementKey.control(TARGET))
                .set("space", RigSpace.GLOBAL);
        var goal = g.unit("ik.full_body_effector")
                .set("bone", RigElementKey.bone(HAND))
                .in("transform", target.out("transform"))
                .set("rotationAlpha", 0f)
                .set("pullChainAlpha", 0f)
                .set("pinRotation", 0f);
        sweep.on(
                "completed",
                g.unit("ik.full_body")
                        .set("root", RigElementKey.bone(BASE))
                        .in(
                                "effectors",
                                g.makeArray(FullBodyIkEffector.TYPE, 1)
                                        .in("0", goal.out("effector"))
                                        .out("array"))
                        .set("boneSettings", boneSettings)
                        .set("settings", solveSettings()));
        return g.build();
    }

    /** {@code offset + size · wave(time · rate)}: the pin it comes out of. */
    private static RigGraphBuilder.Pin wave(
            RigGraphBuilder g, RigGraphBuilder.Pin time, float rate, String wave, float size, float offset) {
        var angle = g.unit("math.float.multiply").in("a", time).set("b", rate);
        var turned = g.unit(wave).in("value", angle.out("result"));
        var scaled = g.unit("math.float.multiply").in("a", turned.out("result")).set("b", size);
        return g.unit("math.float.add")
                .in("a", scaled.out("result"))
                .set("b", offset)
                .out("result");
    }

    /** A gold diamond: the control a hand reaches for. */
    private static RigControlSettings target() {
        RigControlSettings settings = new RigControlSettings(RigControlType.POSITION);
        settings.shapeName = "Diamond";
        settings.shapeColor = 0xFFE0B040;
        return settings;
    }

    /** The diamond drawn half its size: about the gold block's, and not hiding the elbow's range behind it. */
    private static Trs halfSize() {
        Trs trs = new Trs();
        trs.scale.set(0.5f, 0.5f, 0.5f);
        return trs;
    }

    private static Trs at(float x, float y, float z, float turnX) {
        Trs trs = new Trs();
        trs.translation.set(x, y, z);
        trs.rotation.rotationX((float) Math.toRadians(turnX));
        return trs;
    }

    // ---------------------------------------------------------------------------------------------- the skeleton

    /** The rig's four bones as a skeleton, standing as the rig's bones are made: what the rig poses, by name. */
    public static Skeleton skeleton() {
        String[] names = {BASE, UPPER, LOWER, HAND};
        Joint[] joints = new Joint[names.length];
        for (int i = 0; i < names.length; i++) {
            joints[i] = new Joint(names[i], i - 1);
        }
        Trs[] rest = {
            at(0f, PLINTH, 0f, 0f),
            at(0f, SHOULDER, 0f, SHOULDER_LEAN),
            at(0f, UPPER_LENGTH, 0f, ELBOW_BEND),
            at(0f, LOWER_LENGTH, 0f, 0f)
        };
        LocalPose bind = new LocalPose(joints.length);
        for (int i = 0; i < joints.length; i++) {
            Trs t = rest[i];
            bind.setTranslation(i, t.translation.x, t.translation.y, t.translation.z);
            bind.setRotation(i, t.rotation.x, t.rotation.y, t.rotation.z, t.rotation.w);
            bind.setScale(i, 1f, 1f, 1f);
        }
        return new Skeleton(joints, bind);
    }

    // ---------------------------------------------------------------------------------------------- the prefab

    /**
     * Writes the skeleton, the rig, the script and the prefab, and hands back the prefab's id. The rig's preview in
     * its editor is the prefab: the arm's own skeleton.
     */
    public static ResourceLocation install(String name) {
        String skeletonRef = CharacterExample.writeAsset(SkeletonResource.INSTANCE, name, skeleton());
        String path = PrefabLoader.nameFrom(name);
        if (path == null) {
            throw new IllegalStateException("'" + name + "' cannot name a prefab — " + PrefabLoader.NAMING_RULE);
        }
        ResourceLocation prefabId = PrefabLoader.defaultId(path);
        // through the editor's own document, as a rig saved from its editor is: the graph drawn beside the graph the
        // game runs, and what its viewport shows it on
        ControlRigDocument document = ControlRigDocument.fromPayload(ControlRigCodec.write(rigAsset()), true);
        document.setPreviewSubject(PreviewSubject.prefab(prefabId.toString()));
        String rigRef =
                CharacterExample.writeAsset(ControlRigResource.INSTANCE, name + RIG_SUFFIX, document.toPayload());
        String script = CharacterExample.writeAsset(ScriptResource.INSTANCE, name + "Script", script());
        ESObject root = arm(name, skeletonRef, rigRef);
        ScriptComponent scripted = new ScriptComponent();
        scripted.setScriptRef(script);
        root.addComponent(scripted);
        return CharacterExample.writePrefab(name, root);
    }

    /**
     * The arm's tree: an object a bone, each with its block, posed by a Control Rig component running {@code rigRef};
     * and the gold block, put where the rig's target is.
     */
    static ESObject arm(String name, String skeletonRef, String rigRef) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), "", skeletonRef);
        if (root == null) {
            throw new IllegalStateException("the arm's skeleton " + skeletonRef + " could not be read");
        }
        // the model root is the prefab's root, as an import writes it
        root.setParent(null, false);
        root.setName(name);

        // the component in the clip player's place: the pose source of the bones, which it takes over
        AnimationComponent clipPlayer = root.getComponent(AnimationComponent.class);
        ControlRigComponent rig = new ControlRigComponent();
        rig.setSkeletonRef(skeletonRef);
        if (clipPlayer != null) {
            rig.copyRigFrom(clipPlayer);
            root.removeComponent(clipPlayer);
        }
        rig.setControlRigRef(AssetRef.of(rigRef));
        root.addComponent(rig);

        Map<String, ESObject> bones = new HashMap<>();
        ESObject.collectByName(root, bones);
        // a block is drawn about its object: a segment's is lifted half its length, to run up its bone
        block(bone(bones, BASE), "BaseBlock", Blocks.POLISHED_DEEPSLATE, 0.9f, 2f * PLINTH, 0.9f, 0f);
        block(bone(bones, UPPER), "UpperBlock", Blocks.IRON_BLOCK, 0.24f, UPPER_LENGTH, 0.24f, UPPER_LENGTH / 2f);
        block(bone(bones, LOWER), "LowerBlock", Blocks.IRON_BLOCK, 0.2f, LOWER_LENGTH, 0.2f, LOWER_LENGTH / 2f);
        // the elbow, so a bend reads as a joint and not a crease
        block(bone(bones, LOWER), "ElbowBlock", Blocks.POLISHED_ANDESITE, 0.32f, 0.32f, 0.32f, 0f);
        block(bone(bones, HAND), "HandBlock", Blocks.COPPER_BLOCK, 0.3f, 0.3f, 0.3f, 0f);

        ESObject gold = new ESObject(TARGET_OBJECT);
        root.addChild(gold);
        gold.transform().localPosition(TARGET_START.x, TARGET_START.y, TARGET_START.z);
        block(gold, "TargetBlock", Blocks.GOLD_BLOCK, 0.3f, 0.3f, 0.3f, 0f);
        rig.addMapping(new RigMapping(gold, RigElementKey.control(TARGET), RigMapping.Direction.OUTPUT));
        return root;
    }

    private static ESObject bone(Map<String, ESObject> bones, String name) {
        ESObject found = bones.get(name);
        if (found == null) {
            throw new IllegalStateException("the arm has no bone object " + name);
        }
        return found;
    }

    /** A block stretched to {@code sx × sy × sz} on an object, lifted by {@code lift} along it. */
    private static void block(ESObject on, String name, Block block, float sx, float sy, float sz, float lift) {
        ESObject shown = new ESObject(name);
        on.addChild(shown);
        shown.transform().localPosition(0f, lift, 0f);
        shown.transform().localScale(sx, sy, sz);
        BlockRendererComponent drawn = new BlockRendererComponent();
        drawn.setBlockState(block.defaultBlockState());
        shown.addComponent(drawn);
    }

    /**
     * {@code On Post Initialize → Set Variable Bool(Sweep, true)}, and the same on {@code Begin Play}: the rig starts
     * over with its variables as authored whenever it is made again (its asset saved, say), and the sweep is turned
     * back on each time.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel made = addEvent(model, ControlRigComponent.ON_POST_INITIALIZE, new Vector2f(0, 0));
        NodeModel sweep = addFunction(model, ControlRigComponent.class, "setVariableBool", new Vector2f(320, 0));
        setInputConstant(sweep, "variableName", SWEEP);
        setInputConstant(sweep, "value", true);
        wire(model, made, "next", sweep, "trigger");
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 200));
        NodeModel sweepNow = addFunction(model, ControlRigComponent.class, "setVariableBool", new Vector2f(320, 200));
        setInputConstant(sweepNow, "variableName", SWEEP);
        setInputConstant(sweepNow, "value", true);
        wire(model, begin, "next", sweepNow, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
