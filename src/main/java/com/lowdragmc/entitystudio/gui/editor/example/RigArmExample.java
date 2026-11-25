package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.units.RigIk;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigs;
import com.lowdragmc.entitystudio.runtime.controlrig.RigMapping;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * A mechanical arm with no model and no animation, put together from blocks, run by a Control Rig component: a rig
 * written in Java turns its base to face a target and bends its two segments to reach for it, as far as its Reach
 * control says. Needs no imported source.
 *
 * <p>What the component does is all in it once: it runs the rig with no Animation Blueprint; four output
 * mappings put the base, the two segments and the hand where the rig's bones are; an input mapping hands the rig where
 * the gold target is; and the prefab's script moves the target round in a circle and sets the Reach control every
 * tick, so the arm reaches out to it and draws back.
 */
public final class RigArmExample {

    /** The rig's id. Registered by {@link #register}; the component names it. */
    public static final ResourceLocation RIG =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "example/rig_arm");

    /** The position control the rig reaches for: where the target object is, by the input mapping. */
    public static final String TARGET = "Target";

    /** How far towards the target the hand goes, 0 (arm up) to 1 (at it): what the script sets. */
    public static final String REACH = "Reach";

    /** The target object's name, which the script finds it by. */
    public static final String TARGET_OBJECT = "Target";

    static final float SHOULDER = 0.35f;
    static final float UPPER = 1.3f;
    static final float LOWER = 1.1f;

    private RigArmExample() {}

    /** Registers the rig, as a mod registers its own: from its own setup, with no prefab built. */
    public static void register() {
        ControlRigs.register(RIG, definition());
    }

    /**
     * Four bones in a column (the base, the shoulder, the elbow and the hand), the position control it reaches for,
     * and the Reach control.
     */
    public static ControlRigDefinition definition() {
        return ControlRigDefinition.builder()
                .hierarchy(controller -> {
                    RigBoneElement base = controller.addBone("base", null, at(0f, 0.25f, 0f));
                    RigBoneElement upper = controller.addBone("upper", base, at(0f, SHOULDER, 0f));
                    RigBoneElement lower = controller.addBone("lower", upper, at(0f, UPPER, 0f));
                    controller.addBone("hand", lower, at(0f, LOWER, 0f));
                    controller.addControl(
                            TARGET,
                            null,
                            target(),
                            new RigControlValue()
                                    .setIdentity(RigControlType.POSITION)
                                    .setVector(1.6f, 1.2f, 0f),
                            null,
                            null);
                    controller.addControl(
                            REACH,
                            null,
                            new RigControlSettings(RigControlType.FLOAT),
                            new RigControlValue()
                                    .setIdentity(RigControlType.FLOAT)
                                    .setFloat(1f),
                            null,
                            null);
                })
                .logic(Arm::new)
                .build();
    }

    /** A gold diamond, a control a hand reaches for: where something hands the rig it, or a sequence keys it. */
    private static RigControlSettings target() {
        RigControlSettings settings = new RigControlSettings(RigControlType.POSITION);
        settings.shapeName = "Diamond";
        settings.shapeColor = 0xFFE0B040;
        return settings;
    }

    private static Trs at(float x, float y, float z) {
        Trs trs = new Trs();
        trs.translation.set(x, y, z);
        return trs;
    }

    /**
     * The base turned about its upright to face the target; the hand's goal from where it rests (the arm straight
     * up) towards the target by Reach; the two segments bent to put the hand there, the elbow up and back.
     */
    private static final class Arm implements RigLogic {
        private final Trs base = new Trs();
        private final Trs upper = new Trs();
        private final Trs lower = new Trs();
        private final Trs hand = new Trs();
        private final Trs target = new Trs();
        private final Vector3f pole = new Vector3f();
        private final Vector3f toward = new Vector3f();
        private final RigControlValue value = new RigControlValue();
        private final RigIk.TwoBoneWork work = new RigIk.TwoBoneWork();
        private static final Vector3f ALONG = new Vector3f(0f, 1f, 0f);
        /**
         * The bones' own axis that faces the way the arm bends: back, away from the target the base faces with its +Z.
         * Facing it the other way asks every segment to turn half round about an axis that is not along it, and the
         * blocks hung off the bones point backwards.
         */
        private static final Vector3f SIDE = new Vector3f(0f, 0f, -1f);

        @Override
        public void forwardsSolve(RigContext context) {
            RigHierarchy hierarchy = context.hierarchy();
            RigBoneElement baseBone = hierarchy.findBone("base");
            RigBoneElement upperBone = hierarchy.findBone("upper");
            RigBoneElement lowerBone = hierarchy.findBone("lower");
            RigBoneElement handBone = hierarchy.findBone("hand");
            float reach = Math.max(
                    0f,
                    Math.min(
                            1f,
                            hierarchy
                                    .getControlValue(hierarchy.findControl(REACH), RigControlValueType.CURRENT, value)
                                    .getFloat()));
            hierarchy.getGlobalTransform(hierarchy.findControl(TARGET), target);

            hierarchy.getGlobalTransform(baseBone, base);
            toward.set(target.translation).sub(base.translation);
            base.rotation.rotationY((float) Math.atan2(toward.x, toward.z));
            hierarchy.setGlobalTransform(baseBone, base, true);

            hierarchy.getGlobalTransform(upperBone, upper);
            hierarchy.getGlobalTransform(lowerBone, lower);
            hierarchy.getGlobalTransform(handBone, hand);
            hand.translation.lerp(target.translation, reach);
            toward.y = 0f;
            if (toward.lengthSquared() > 1e-8f) {
                toward.normalize();
            }
            pole.set(upper.translation).add(0f, 2f, 0f).sub(toward);
            RigIk.basicTwoBoneIk(upper, lower, hand, pole, ALONG, SIDE, 1f, UPPER, LOWER, false, 1f, 1f, work);
            hierarchy.setGlobalTransform(upperBone, upper, false);
            hierarchy.setGlobalTransform(lowerBone, lower, false);
            hand.rotation.set(lower.rotation);
            hierarchy.setGlobalTransform(handBone, hand, false);
        }
    }

    /** Registers the rig, writes the script and the prefab, and hands back the prefab's id. */
    public static ResourceLocation install(String name) {
        register();
        String script = CharacterExample.writeAsset(ScriptResource.INSTANCE, name + "Script", script());
        ESObject root = arm(name, RigMapping.Direction.INPUT);
        ScriptComponent scripted = new ScriptComponent();
        scripted.setScriptRef(script);
        root.addComponent(scripted);
        return CharacterExample.writePrefab(name, root);
    }

    /**
     * The arm's tree, not yet written: its blocks, and the component with a mapping each, the gold target's {@code
     * target} way: handed to the rig's Target ({@code INPUT}, where something moves the block), or put where the rig's
     * Target is ({@code OUTPUT}, where something keys the control).
     */
    static ESObject arm(String name, RigMapping.Direction target) {
        ESObject root = new ESObject();
        root.setName(name);

        ESObject base = part(root, "Base", Blocks.POLISHED_DEEPSLATE, 0.9f, 0.5f, 0.9f, 0f);
        ESObject upper = part(root, "Upper", Blocks.IRON_BLOCK, 0.22f, UPPER, 0.22f, UPPER / 2f);
        ESObject lower = part(root, "Lower", Blocks.IRON_BLOCK, 0.18f, LOWER, 0.18f, LOWER / 2f);
        ESObject hand = part(root, "Hand", Blocks.COPPER_BLOCK, 0.3f, 0.3f, 0.3f, 0f);
        ESObject gold = part(root, TARGET_OBJECT, Blocks.GOLD_BLOCK, 0.35f, 0.35f, 0.35f, 0f);
        gold.transform().localPosition(1.6f, 1.2f, 0f);

        ControlRigComponent rig = new ControlRigComponent();
        rig.setControlRigRef(AssetRef.of(RIG.toString()));
        root.addComponent(rig);
        rig.addMapping(new RigMapping(base, RigElementKey.bone("base"), RigMapping.Direction.OUTPUT));
        rig.addMapping(new RigMapping(upper, RigElementKey.bone("upper"), RigMapping.Direction.OUTPUT));
        rig.addMapping(new RigMapping(lower, RigElementKey.bone("lower"), RigMapping.Direction.OUTPUT));
        rig.addMapping(new RigMapping(hand, RigElementKey.bone("hand"), RigMapping.Direction.OUTPUT));
        rig.addMapping(new RigMapping(gold, RigElementKey.control(TARGET), target));
        return root;
    }

    /**
     * An object the rig places, with a block under it stretched to {@code sx × sy × sz} and lifted by {@code lift}:
     * a segment's block starts at its bone and runs up it.
     */
    private static ESObject part(ESObject root, String name, Block block, float sx, float sy, float sz, float lift) {
        ESObject part = new ESObject();
        part.setName(name);
        root.addChild(part);
        ESObject shown = new ESObject();
        shown.setName(name + "Block");
        part.addChild(shown);
        shown.transform().localPosition(0f, lift, 0f);
        shown.transform().localScale(sx, sy, sz);
        BlockRendererComponent drawn = new BlockRendererComponent();
        drawn.setBlockState(block.defaultBlockState());
        shown.addComponent(drawn);
        return part;
    }

    /**
     * {@code Tick → Time = Time + delta → (Find Object "Target").Set Local Position(cos(Time·40°)·1.8, 1.3 +
     * sin(Time·95°)·0.5, sin(Time·40°)·1.8) → Set Control Float("Reach", 0.5 + sin(Time·25°)·0.5)}.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var time = (VariableDeclarationModelBase) model.createVariable("Time", float.class, 0f, VariableKind.LOCAL);

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel addTime = addNode(model, AddNode.class, new Vector2f(200, 150));
        read(model, time, addTime, PortIds.in(1), 50, 150);
        wire(model, tick, "deltaSeconds", addTime, PortIds.in(2));
        NodeModel setTime = addNode(model, SetVarNode.class, new Vector2f(400, 0));
        setOption(setTime, "varName", "Time");
        wire(model, tick, "next", setTime, "trigger");
        wire(model, addTime, "out", setTime, "value");

        NodeModel circle = wave(model, time, MathLibrary.class, "degCos", 40f, 1.8f, 0f, 600, 200);
        NodeModel round = wave(model, time, MathLibrary.class, "degSin", 40f, 1.8f, 0f, 600, 400);
        NodeModel bob = wave(model, time, MathLibrary.class, "degSin", 95f, 0.5f, 1.3f, 600, 600);
        NodeModel where = addNode(model, VectorNodes.Make.class, new Vector2f(1300, 300));
        wire(model, circle, "out", where, "x");
        wire(model, bob, "out", where, "y");
        wire(model, round, "out", where, "z");
        NodeModel find = addFunction(model, ESObject.class, "findObject", new Vector2f(1300, 100));
        setInputConstant(find, "path", TARGET_OBJECT);
        NodeModel move = addFunction(model, ESTransform.class, "setLocalPosition", new Vector2f(1600, 0));
        wire(model, find, MemberNodes.RESULT, move, ScriptTargets.PORT);
        wire(model, where, "out", move, "position");
        wire(model, setTime, "next", move, "trigger");

        NodeModel reach = wave(model, time, MathLibrary.class, "degSin", 25f, 0.5f, 0.5f, 1300, 600);
        NodeModel setReach = addFunction(model, ControlRigComponent.class, "setControlFloat", new Vector2f(1900, 0));
        setInputConstant(setReach, "controlName", REACH);
        wire(model, reach, "out", setReach, "value");
        wire(model, move, "next", setReach, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code offset + function(Time · rate) · size}: the node whose {@code out} it is. */
    private static NodeModel wave(
            CustomGraphModelImpl model,
            VariableDeclarationModelBase time,
            Class<?> library,
            String function,
            float rate,
            float size,
            float offset,
            float x,
            float y) {
        NodeModel angle = addNode(model, MultiplyNode.class, new Vector2f(x, y));
        read(model, time, angle, PortIds.in(1), x - 150, y);
        setInputConstant(angle, PortIds.in(2), rate);
        NodeModel turned = addFunction(model, library, function, new Vector2f(x + 150, y));
        wire(model, angle, "out", turned, "degrees");
        NodeModel scaled = addNode(model, MultiplyNode.class, new Vector2f(x + 300, y));
        wire(model, turned, MemberNodes.RESULT, scaled, PortIds.in(1));
        setInputConstant(scaled, PortIds.in(2), size);
        NodeModel shifted = addNode(model, AddNode.class, new Vector2f(x + 450, y));
        wire(model, scaled, "out", shifted, PortIds.in(1));
        setInputConstant(shifted, PortIds.in(2), offset);
        return shifted;
    }

    /** The variable read into a port of a node, through a getter of its own. */
    private static void read(
            CustomGraphModelImpl model,
            VariableDeclarationModelBase variable,
            NodeModel into,
            String port,
            float x,
            float y) {
        PortModel input = GraphAuthoring.port(into, port, true);
        model.createWire(
                input,
                model.createVariableNode(variable, new Vector2f(x, y), null, null)
                        .getOutputPort());
    }
}
