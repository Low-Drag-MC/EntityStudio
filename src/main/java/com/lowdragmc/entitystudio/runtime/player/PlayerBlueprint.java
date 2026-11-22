package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.BlendListChildUpdateMode;
import com.lowdragmc.entitystudio.core.animgraph.BlendListSettings;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileSlot;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneModificationMode;
import com.lowdragmc.entitystudio.core.animgraph.control.ModifyBoneSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendPosesByIntNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendSpaceNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LayeredBlendPerBoneNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LoopMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ModifyBoneNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SkeletalControlNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SlotNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.animgraph.nodes.VectorPin;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's Animation Blueprint, in Java: a pose graph, and an Event Graph ({@link PlayerAnimState}) that
 * reads the vanilla player each update and picks what it plays.
 *
 * <p>The graph, back to front:
 * <ol>
 *   <li>The body: one Blend Poses by Int over everything the player can be doing with its legs — standing and moving,
 *       sneaking, the three parts of a jump, water, the one-block gap, a ladder, creative flight, the elytra, the
 *       riptide spin, riding, rowing, sleeping and dying. Each is a clip or a blend space ({@link BaseState}).</li>
 *   <li>A montage slot, {@value #SLOT}, so a mod's montage plays over all of it as it would on any character.</li>
 *   <li>The hands: three Layered Blend per Bone layers — the right arm, the left arm and the whole upper body — each a
 *       Blend Poses by Int over what that part does with an item ({@link ArmAction}, {@link UpperAction}).</li>
 *   <li>The head: a Modify Bone that turns it after the view, as vanilla's does.</li>
 * </ol>
 *
 * <p>Java rather than an asset: a blueprint asset is made in the editor, and the code that writes one is editor code,
 * which the runtime may not call. The cost is that this graph cannot be opened in the editor; a copy made there would
 * be an asset like any other.
 */
public final class PlayerBlueprint implements AnimBlueprintSource {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "player");
    public static final PlayerBlueprint INSTANCE = new PlayerBlueprint();

    /** The montage slot between the body and the hands. */
    public static final String SLOT = "DefaultSlot";

    static final String BASE = "Base";
    static final String SPEED = "Speed";
    static final String DIRECTION = "Direction";
    static final String RATE = "Rate";
    static final String RIGHT = "RightAction";
    static final String RIGHT_WEIGHT = "RightWeight";
    static final String LEFT = "LeftAction";
    static final String LEFT_WEIGHT = "LeftWeight";
    static final String UPPER = "UpperAction";
    static final String UPPER_WEIGHT = "UpperWeight";
    static final String AIM_PITCH = "AimPitch";
    static final String ACTION_RATE = "ActionRate";
    static final String HEAD_PITCH = "HeadPitch";
    static final String HEAD_YAW = "HeadYaw";
    static final String HEAD_WEIGHT = "HeadWeight";
    static final String BODY_TILT = "BodyTilt";

    /** What the legs are doing, in the order of the body's Blend Poses by Int. */
    enum BaseState {
        LOCOMOTION(0.2f),
        SNEAK(0.15f),
        JUMP_START(0.08f),
        JUMP_AIR(0.2f),
        JUMP_LAND(0.06f),
        SWIM_IDLE(0.3f),
        SWIM(0.3f),
        CRAWL(0.25f),
        CLIMB_UP(0.15f),
        CLIMB_DOWN(0.15f),
        CLIMB_IDLE(0.2f),
        FLY(0.3f),
        GLIDE(0.25f),
        RIPTIDE(0.1f),
        RIDE(0.2f),
        ROW(0.2f),
        SLEEP(0.1f),
        DEATH(0.15f),
        DEATH_FORWARD(0.15f);

        /** Seconds to fade into this state. */
        final float blendIn;

        BaseState(float blendIn) {
            this.blendIn = blendIn;
        }
    }

    /** What one arm is doing with what it holds, in the order of each arm layer's Blend Poses by Int. */
    enum ArmAction {
        HOLD("hold", true),
        SWING("swing", true),
        EAT("eat", true),
        DRINK("drink", true),
        BLOCK("shield_block", true),
        SPYGLASS("spyglass", true),
        HORN("horn", true),
        BRUSH("brush", true),
        SPEAR("trident_aim", true),
        FISHING("fish_idle", true),
        CAST("fish_cast", false),
        REEL("fish_reel", false);

        final String clip;
        final boolean loop;

        ArmAction(String clip, boolean loop) {
            this.clip = clip;
            this.loop = loop;
        }
    }

    /** What both arms and the chest do together, in the order of the upper layer's Blend Poses by Int. */
    enum UpperAction {
        BOW_AIM_RIGHT(null, true),
        BOW_SHOOT_RIGHT("bow_shoot_right", false),
        CROSSBOW_CHARGE_RIGHT("crossbow_charge_right", false),
        CROSSBOW_HOLD_RIGHT("crossbow_hold_right", true),
        THROW_RIGHT("trident_throw_right", false),
        BOW_AIM_LEFT(null, true),
        BOW_SHOOT_LEFT("bow_shoot_left", false),
        CROSSBOW_CHARGE_LEFT("crossbow_charge_left", false),
        CROSSBOW_HOLD_LEFT("crossbow_hold_left", true),
        THROW_LEFT("trident_throw_left", false),
        HURT("hurt", false);

        /** The clip, or null for one of the bow's aim blend spaces. */
        @Nullable
        final String clip;

        final boolean loop;

        UpperAction(@Nullable String clip, boolean loop) {
            this.clip = clip;
            this.loop = loop;
        }
    }

    private PlayerBlueprint() {}

    @Override
    public CompiledAnimGraph compile(@Nullable RootMotionMode rootMotionOverride) {
        AnimGraphBuilder b = new AnimGraphBuilder();
        b.rootMotionMode(
                rootMotionOverride != null ? rootMotionOverride : RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        int base = b.declareVariable(BASE, VarType.INT);
        int speed = b.declareVariable(SPEED, VarType.FLOAT);
        int direction = b.declareVariable(DIRECTION, VarType.FLOAT);
        int rate = b.declareVariable(RATE, VarType.FLOAT);
        int right = b.declareVariable(RIGHT, VarType.INT);
        int rightWeight = b.declareVariable(RIGHT_WEIGHT, VarType.FLOAT);
        int left = b.declareVariable(LEFT, VarType.INT);
        int leftWeight = b.declareVariable(LEFT_WEIGHT, VarType.FLOAT);
        int upper = b.declareVariable(UPPER, VarType.INT);
        int upperWeight = b.declareVariable(UPPER_WEIGHT, VarType.FLOAT);
        int aimPitch = b.declareVariable(AIM_PITCH, VarType.FLOAT);
        int actionRate = b.declareVariable(ACTION_RATE, VarType.FLOAT);
        int headPitch = b.declareVariable(HEAD_PITCH, VarType.VECTOR);
        int headYaw = b.declareVariable(HEAD_YAW, VarType.VECTOR);
        int headWeight = b.declareVariable(HEAD_WEIGHT, VarType.FLOAT);
        int bodyTilt = b.declareVariable(BODY_TILT, VarType.VECTOR);

        AnimNode body =
                body(b, ValuePin.param(base), ValuePin.param(speed), ValuePin.param(direction), ValuePin.param(rate));
        AnimNode slotted = new SlotNode(SLOT, body, b.nextStateSlot());

        AnimNode rightArm = arm(b, "right", ValuePin.param(right), ValuePin.param(actionRate));
        AnimNode leftArm = arm(b, "left", ValuePin.param(left), ValuePin.param(actionRate));
        AnimNode upperBody = upper(b, ValuePin.param(upper), ValuePin.param(aimPitch), ValuePin.param(actionRate));
        AnimNode hands = new LayeredBlendPerBoneNode(
                slotted,
                new AnimNode[] {upperBody, rightArm, leftArm},
                new ValuePin[] {ValuePin.param(upperWeight), ValuePin.param(rightWeight), ValuePin.param(leftWeight)},
                new int[] {mask(b, "spine"), mask(b, "shoulder_r"), mask(b, "shoulder_l")},
                b.nextStateSlot());

        // the whole body tipped with the view where vanilla's renderer tips it (swimming, the elytra, the riptide),
        // about
        // the hips, in the middle of a lying body
        AnimNode tilted = turn(b, hands, "hips", bodyTilt, ValuePin.constant(1f));
        // A Modify Bone turns by X, then Y, then Z about the body's axes, which would tip a head turned to the side
        // about the body's side axis — a roll for it. So two: the pitch first, then the yaw over it, as vanilla's head
        // turns (yaw, then pitch about its own side).
        AnimNode nodding = turn(b, tilted, "head", headPitch, ValuePin.param(headWeight));
        AnimNode looking = turn(b, nodding, "head", headYaw, ValuePin.param(headWeight));

        b.mainRoot(new OutputPoseNode(looking, b.nextStateSlot()));
        return b.build();
    }

    /** An additive turn of one bone in the body's space, by the angles in a vector variable. */
    private static AnimNode turn(AnimGraphBuilder b, AnimNode input, String bone, int angles, ValuePin alpha) {
        ExprProgram read = vector(angles);
        b.noteExprRegisters(read.regCount());
        var settings = new ModifyBoneSettings();
        settings.rotationMode = BoneModificationMode.Additive;
        settings.rotationSpace = BoneControlSpace.ComponentSpace;
        return new ModifyBoneNode(
                new SkeletalControlNode.Links(input, new SkeletalControlAlpha(), alpha, ValuePin.constant(1f)),
                bone,
                settings,
                VectorPin.constant(0f, 0f, 0f),
                new VectorPin(read, 0f, 0f, 0f),
                VectorPin.constant(1f, 1f, 1f),
                b.nextStateSlot());
    }

    @Override
    public EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
        return new PlayerAnimState();
    }

    private static AnimNode body(
            AnimGraphBuilder b, ValuePin index, ValuePin speed, ValuePin direction, ValuePin rate) {
        List<AnimNode> poses = new ArrayList<>();
        List<ValuePin> times = new ArrayList<>();
        for (BaseState state : BaseState.values()) {
            poses.add(
                    switch (state) {
                        case LOCOMOTION -> space(b, PlayerBlendSpaces.LOCOMOTION, speed, direction, rate);
                        case SNEAK -> space(b, PlayerBlendSpaces.SNEAK, speed, direction, rate);
                        case CRAWL -> space(b, PlayerBlendSpaces.CRAWL, speed, direction, rate);
                        case FLY -> space(b, PlayerBlendSpaces.FLY, speed, direction, ValuePin.constant(1f));
                        case JUMP_START -> clip(b, "jump_start", false, ValuePin.constant(1f));
                        case JUMP_AIR -> clip(b, "jump_air", true, ValuePin.constant(1f));
                        case JUMP_LAND -> clip(b, "jump_land", false, ValuePin.constant(1.4f));
                        case SWIM_IDLE -> clip(b, "swim_idle", true, ValuePin.constant(1f));
                        case SWIM -> clip(b, "swim_forward", true, rate);
                        case CLIMB_UP -> clip(b, "climb_up", true, rate);
                        case CLIMB_DOWN -> clip(b, "climb_down", true, rate);
                        case CLIMB_IDLE -> clip(b, "climb_idle", true, ValuePin.constant(1f));
                        case GLIDE -> clip(b, "glide", true, ValuePin.constant(1f));
                        case RIPTIDE -> clip(b, "riptide", true, ValuePin.constant(1f));
                        case RIDE -> clip(b, "ride", true, ValuePin.constant(1f));
                        case ROW -> clip(b, "row", true, rate);
                        case SLEEP -> clip(b, "sleep", true, ValuePin.constant(1f));
                        case DEATH -> clip(b, "death", false, ValuePin.constant(1f));
                        case DEATH_FORWARD -> clip(b, "death_forward", false, ValuePin.constant(1f));
                    });
            times.add(ValuePin.constant(state.blendIn));
        }
        return list(b, poses, times, index);
    }

    private static AnimNode arm(AnimGraphBuilder b, String side, ValuePin index, ValuePin rate) {
        List<AnimNode> poses = new ArrayList<>();
        List<ValuePin> times = new ArrayList<>();
        for (ArmAction action : ArmAction.values()) {
            poses.add(clip(
                    b,
                    action.clip + "_" + side,
                    action.loop,
                    action == ArmAction.SWING ? rate : ValuePin.constant(1f)));
            times.add(ValuePin.constant(action == ArmAction.SWING ? 0.05f : 0.12f));
        }
        return list(b, poses, times, index);
    }

    private static AnimNode upper(AnimGraphBuilder b, ValuePin index, ValuePin aimPitch, ValuePin rate) {
        List<AnimNode> poses = new ArrayList<>();
        List<ValuePin> times = new ArrayList<>();
        for (UpperAction action : UpperAction.values()) {
            if (action.clip == null) {
                String space =
                        action == UpperAction.BOW_AIM_RIGHT ? PlayerBlendSpaces.BOW_RIGHT : PlayerBlendSpaces.BOW_LEFT;
                poses.add(space(b, space, aimPitch, ValuePin.constant(0f), ValuePin.constant(1f)));
            } else {
                boolean charge =
                        action == UpperAction.CROSSBOW_CHARGE_RIGHT || action == UpperAction.CROSSBOW_CHARGE_LEFT;
                poses.add(clip(b, action.clip, action.loop, charge ? rate : ValuePin.constant(1f)));
            }
            times.add(ValuePin.constant(0.12f));
        }
        return list(b, poses, times, index);
    }

    /** A Blend Poses by Int that starts a pose again whenever it comes back, so a one-shot plays from its start. */
    private static AnimNode list(AnimGraphBuilder b, List<AnimNode> poses, List<ValuePin> times, ValuePin index) {
        var settings = new BlendListSettings();
        settings.childUpdateMode = BlendListChildUpdateMode.ResetChildOnActivate;
        return new BlendPosesByIntNode(
                poses.toArray(AnimNode[]::new), index, times.toArray(ValuePin[]::new), settings, -1, b.nextStateSlot());
    }

    private static AnimNode clip(AnimGraphBuilder b, String name, boolean loop, ValuePin rate) {
        return new SequencePlayerNode(
                b.clipSlot(PlayerModelAssets.clipRef(name)),
                rate,
                loop ? LoopMode.LOOP : LoopMode.ONCE,
                0f,
                b.nextStateSlot());
    }

    private static AnimNode space(AnimGraphBuilder b, String name, ValuePin x, ValuePin y, ValuePin rate) {
        return new BlendSpaceNode(
                PlayerBlendSpaces.ref(name),
                x,
                y,
                rate,
                -1,
                com.lowdragmc.entitystudio.core.animgraph.nodes.SyncRole.DEFAULT,
                b.nextStateSlot());
    }

    /** A branch filter: {@code bone} and everything under it. */
    private static int mask(AnimGraphBuilder b, String bone) {
        return b.profileSlot(BlendProfileSlot.inline(new String[] {bone}, new int[] {0}, BlendProfileSlot.Usage.MASK));
    }

    /** A vector read straight from a vector variable's three slots. */
    private static ExprProgram vector(int slot) {
        short[] ops = {
            ExprProgram.OP_LOAD_PARAM, (short) slot, 0, 0,
            ExprProgram.OP_LOAD_PARAM, (short) (slot + 1), 0, 1,
            ExprProgram.OP_LOAD_PARAM, (short) (slot + 2), 0, 2
        };
        return new ExprProgram(ops, new float[0], 3, 0, 3);
    }
}
