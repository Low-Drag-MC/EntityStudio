package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode;
import com.lowdragmc.entitystudio.runtime.entity.ItemArmPose;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseAnimation;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseLibrary;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.AndNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.EqualsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.OrNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Arms posed from what Minecraft says the body is doing with its items (doc 67 §6.5), for a character with no clips for
 * any of it: the Event Graph reads the item functions and compares their answers with Enum Constants, and a Modify Bone
 * per pose turns an arm while its variable is on.
 *
 * <pre>
 * Event Graph   Is Using Item, Get Item Use Animation == Eat | Drink, Get Item Use Arm == Right  → EatRight …
 *               Get Arm Pose(Right) == Bow And Arrow | Crossbow …                                  → Aim, BlockRight …
 * Anim Graph    … → Modify Bone(Arm_R, enabled: EatRight) → … → Output Pose
 * </pre>
 *
 * <p>Minecraft's own third-person poses where it has them (the bow held out, the shield across, the spear raised), and a
 * hand to the mouth for eating and drinking, which Minecraft shows only in first person. Turned from wherever the clip
 * has the arm, so the walk still swings under them.
 */
final class ItemUsePoses implements CharacterExample.PoseTail {

    static final String ARM_R = "Arm_R";
    static final String ARM_L = "Arm_L";

    static final String EAT_RIGHT = "EatRight";
    static final String EAT_LEFT = "EatLeft";
    static final String AIM = "Aim";
    static final String BLOCK_RIGHT = "BlockRight";
    static final String BLOCK_LEFT = "BlockLeft";
    static final String SPEAR_RIGHT = "SpearRight";
    static final String SPEAR_LEFT = "SpearLeft";

    /**
     * Degrees about the rig's side axis that swing a hanging arm forward and up: positive, as the rig faces −Z
     * (checked on screen, the bow held out toward a camera in front).
     */
    static final float FORWARD = 1f;

    /**
     * Degrees about the rig's forward axis that swing the right arm in across the chest; the left arm's is the
     * opposite. The rig faces −Z with +Y up, so its right arm is on +X and in is toward −X.
     *
     * <p>About the forward axis, not the up one: Modify Bone turns by {@code rotationXYZ}, Z first, so the swing in
     * happens while the arm still hangs and the raise forward carries it round. About Y a hanging arm only twists.
     */
    static final float INWARD_RIGHT = -1f;

    /** One arm turned while one variable is on, about the rig's own axes, from where the clip has it. */
    record Pose(String variable, String bone, float forward, float inward) {}

    static final List<Pose> POSES = List.of(
            // a hand to the mouth
            new Pose(EAT_RIGHT, ARM_R, 100f, 35f),
            new Pose(EAT_LEFT, ARM_L, 100f, 35f),
            // Minecraft's bow: both arms out level, the left one in to the string (HumanoidModel.poseRightArm)
            new Pose(AIM, ARM_R, 90f, 6f),
            new Pose(AIM, ARM_L, 90f, 28f),
            // its block: half up and across the chest
            new Pose(BLOCK_RIGHT, ARM_R, 54f, 30f),
            new Pose(BLOCK_LEFT, ARM_L, 54f, 30f),
            // its spear: raised over the head
            new Pose(SPEAR_RIGHT, ARM_R, 170f, 0f),
            new Pose(SPEAR_LEFT, ARM_L, 170f, 0f));

    @Override
    public NodeModel appendEvents(AnimationBlueprint blueprint, CustomGraphModelImpl event, NodeModel last) {
        for (String variable : List.of(EAT_RIGHT, EAT_LEFT, AIM, BLOCK_RIGHT, BLOCK_LEFT, SPEAR_RIGHT, SPEAR_LEFT)) {
            CharacterExample.declare(blueprint, VarType.BOOL, variable);
        }
        blueprint.refreshVariableTypedNodes();

        float x = 400f;
        float y = 1100f;
        NodeModel using = addFunction(event, ItemUseLibrary.class, "isUsingItem", new Vector2f(x, y));
        NodeModel use = addFunction(event, ItemUseLibrary.class, "getItemUseAnimation", new Vector2f(x, y + 80));
        NodeModel useArm = addFunction(event, ItemUseLibrary.class, "getItemUseArm", new Vector2f(x, y + 160));
        NodeModel rightPose = armPose(event, HumanoidArm.RIGHT, x, y + 240);
        NodeModel leftPose = armPose(event, HumanoidArm.LEFT, x, y + 320);

        // eating or drinking, Minecraft's first-person-only motion, here with the arm the item is used in
        NodeModel mouth = or(
                event,
                x + 500,
                y + 80,
                equal(event, use, ItemUseAnimation.EAT, x + 300, y + 60),
                equal(event, use, ItemUseAnimation.DRINK, x + 300, y + 120));
        NodeModel eating = and(event, x + 700, y, result(using), port(mouth));
        NodeModel eatRight =
                and(event, x + 900, y, port(eating), equal(event, useArm, HumanoidArm.RIGHT, x + 700, y + 160));
        NodeModel eatLeft =
                and(event, x + 900, y + 80, port(eating), equal(event, useArm, HumanoidArm.LEFT, x + 700, y + 220));

        // the arm poses, Minecraft's own: whichever arm draws a bow or a crossbow puts both out
        NodeModel aim = or(
                event,
                x + 900,
                y + 240,
                aiming(event, rightPose, x + 300, y + 240),
                aiming(event, leftPose, x + 300, y + 420));

        NodeModel previous = last;
        String previousPort = "next";
        float setX = x + 1200;
        previous = set(event, previous, previousPort, EAT_RIGHT, eatRight, "out", setX, y);
        previous = set(event, previous, "next", EAT_LEFT, eatLeft, "out", setX, y + 80);
        previous = set(event, previous, "next", AIM, aim, "out", setX, y + 160);
        previous = set(
                event,
                previous,
                "next",
                BLOCK_RIGHT,
                poseIs(event, rightPose, ItemArmPose.BLOCK, x + 300, y + 600),
                setX,
                y + 240);
        previous = set(
                event,
                previous,
                "next",
                BLOCK_LEFT,
                poseIs(event, leftPose, ItemArmPose.BLOCK, x + 300, y + 660),
                setX,
                y + 320);
        previous = set(
                event,
                previous,
                "next",
                SPEAR_RIGHT,
                poseIs(event, rightPose, ItemArmPose.THROW_SPEAR, x + 300, y + 720),
                setX,
                y + 400);
        return set(
                event,
                previous,
                "next",
                SPEAR_LEFT,
                poseIs(event, leftPose, ItemArmPose.THROW_SPEAR, x + 300, y + 780),
                setX,
                y + 480);
    }

    @Override
    public NodeModel append(AnimationBlueprint blueprint, CustomGraphModelImpl model, NodeModel pose) {
        NodeModel previous = pose;
        for (int i = 0; i < POSES.size(); i++) {
            Pose each = POSES.get(i);
            float x = 60f + 220f * i;
            NodeModel modify = addNode(model, ModifyBoneEditorNode.class, new Vector2f(x, -300f));
            setOption(modify, "bone", BoneName.of(each.bone()));
            setOption(modify, "rotationMode", "Additive");
            setOption(modify, "rotationSpace", "ComponentSpace");
            setOption(modify, "alphaInputType", "Bool");
            float inward = each.bone().equals(ARM_R) ? INWARD_RIGHT : -INWARD_RIGHT;
            setInputConstant(modify, "rotation", new Vector3f(FORWARD * each.forward(), 0f, inward * each.inward()));
            NodeModel on = addNode(model, GetVariableEditorNodes.GetBool.class, new Vector2f(x - 40f, -160f));
            setOption(on, "var", each.variable());
            wire(model, on, "out", modify, "enabled");
            wire(model, previous, "pose", modify, "source");
            previous = modify;
        }
        return previous;
    }

    // ---- the Event Graph's pieces ----

    private static NodeModel armPose(CustomGraphModelImpl event, HumanoidArm arm, float x, float y) {
        NodeModel node = addFunction(event, ItemUseLibrary.class, "getArmPose", new Vector2f(x, y));
        setInputConstant(node, "arm", arm);
        return node;
    }

    /** Whether {@code pose}'s answer is a bow drawn or a crossbow charged or held: Minecraft's two-armed aim. */
    private static Port aiming(CustomGraphModelImpl event, NodeModel pose, float x, float y) {
        NodeModel any = or(
                event,
                x + 200,
                y,
                equal(event, pose, ItemArmPose.BOW_AND_ARROW, x, y),
                equal(event, pose, ItemArmPose.CROSSBOW_CHARGE, x, y + 60),
                equal(event, pose, ItemArmPose.CROSSBOW_HOLD, x, y + 120));
        return port(any);
    }

    private static Port poseIs(CustomGraphModelImpl event, NodeModel pose, ItemArmPose value, float x, float y) {
        return equal(event, pose, value, x, y);
    }

    /** {@code node}'s answer {@code ==} an Enum Constant of {@code value}. */
    private static Port equal(CustomGraphModelImpl event, NodeModel node, Enum<?> value, float x, float y) {
        NodeModel constant = addNode(event, EsScriptNodes.EnumConstant.class, new Vector2f(x, y + 30));
        setOption(constant, EsScriptNodes.ENUM_OPTION, value.getDeclaringClass().getName());
        setOption(constant, EsScriptNodes.ENUM_VALUE_OPTION, value.name());
        NodeModel equals = addNode(event, EqualsNode.class, new Vector2f(x + 160, y));
        wire(event, node, MemberNodes.RESULT, equals, "in1");
        wire(event, constant, "out", equals, "in2");
        return port(equals);
    }

    private static NodeModel or(CustomGraphModelImpl event, float x, float y, Port... ins) {
        return logic(event, OrNode.class, x, y, ins);
    }

    private static NodeModel and(CustomGraphModelImpl event, float x, float y, Port... ins) {
        return logic(event, AndNode.class, x, y, ins);
    }

    private static NodeModel logic(
            CustomGraphModelImpl event, Class<? extends Node> type, float x, float y, Port... ins) {
        NodeModel node = addNode(event, type, new Vector2f(x, y));
        setOption(node, "inputs", ins.length);
        for (int i = 0; i < ins.length; i++) {
            wire(event, ins[i].node(), ins[i].port(), node, "in" + (i + 1));
        }
        return node;
    }

    /** A node's answer: its {@code out}, or a member's result. */
    private record Port(NodeModel node, String port) {}

    private static Port port(NodeModel node) {
        return new Port(node, "out");
    }

    private static Port result(NodeModel member) {
        return new Port(member, MemberNodes.RESULT);
    }

    private static NodeModel set(
            CustomGraphModelImpl event,
            NodeModel previous,
            String previousPort,
            String variable,
            Port value,
            float x,
            float y) {
        NodeModel node = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(x, y));
        setOption(node, "var", variable);
        wire(event, value.node(), value.port(), node, "value");
        wire(event, previous, previousPort, node, "trigger");
        return node;
    }

    private static NodeModel set(
            CustomGraphModelImpl event,
            NodeModel previous,
            String previousPort,
            String variable,
            NodeModel value,
            String valuePort,
            float x,
            float y) {
        return set(event, previous, previousPort, variable, new Port(value, valuePort), x, y);
    }
}
