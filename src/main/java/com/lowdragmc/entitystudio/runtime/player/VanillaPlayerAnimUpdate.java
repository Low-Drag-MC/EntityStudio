package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.entity.ItemArmPose;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseAnimation;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseLibrary;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates.Variable;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The Java update {@value #ID_STRING} ({@link BlueprintJavaUpdates}): reads the vanilla living entity a blueprint is on
 * and writes what its pose graph should play. The built-in player's blueprint ({@code es_player}) runs it; any
 * blueprint declaring the same variables ({@link #VARIABLES}) can, a mob's included. Nothing here moves the entity;
 * vanilla does, and this watches. The one thing drawn otherwise than vanilla has it is which way a player's body faces
 * ({@link #facing}).
 *
 * <p>The integer variables pick a pose out of an ordered list: {@link #BASE} out of {@link BaseState}, the arms' out of
 * {@link ArmAction}, the upper body's out of {@link UpperAction}, in declaration order — the order of a Blend Poses by
 * Int's pins. The weights fade a layer in and out; {@link #HEAD_PITCH}, {@link #HEAD_YAW}, {@link #BODY_TILT} and
 * {@link #BODY_TURN} are turns in degrees for a Modify Bone (additive, in the body's space).
 *
 * <p>Everything is read from state vanilla already sends every client (pose, shared flags, position, the hurt timer,
 * the item in use, the swing), so a player seen from another machine plays what the player sees. Speed comes from the
 * change of position over the last tick rather than the velocity, which vanilla does not send for players. The one
 * thing not sent is creative flight, which for other players is read from how they move ({@link #flying}).
 *
 * <p>One per animated body: it keeps the few things that need memory (how long it has been in the air, a landing, a
 * shot just released, the smoothed head). A variable the blueprint lacks, or declares with another width, is skipped.
 */
public final class VanillaPlayerAnimUpdate implements EventGraphRunner {

    public static final String ID_STRING = "es:vanilla_player";
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "vanilla_player");

    /** What the legs are doing: a {@link BaseState} ordinal. */
    public static final String BASE = "Base";
    /** Blocks per second over the ground. */
    public static final String SPEED = "Speed";
    /** Degrees from where the body faces to where it moves, positive to its right. */
    public static final String DIRECTION = "Direction";
    /** How fast the body's clip plays, for the states whose clip follows the speed. */
    public static final String RATE = "Rate";

    public static final String RIGHT = "RightAction";
    public static final String RIGHT_WEIGHT = "RightWeight";
    public static final String LEFT = "LeftAction";
    public static final String LEFT_WEIGHT = "LeftWeight";
    public static final String UPPER = "UpperAction";
    public static final String UPPER_WEIGHT = "UpperWeight";
    /** The view's pitch, degrees, down positive, clamped to ±60: the bow's aim. */
    public static final String AIM_PITCH = "AimPitch";
    /** The play rate of an action whose clip follows the item (a crossbow's charge time). */
    public static final String ACTION_RATE = "ActionRate";

    public static final String HEAD_PITCH = "HeadPitch";
    public static final String HEAD_YAW = "HeadYaw";
    /** 1 where the head follows the view, 0 where the state's clip has it (lying down). */
    public static final String HEAD_WEIGHT = "HeadWeight";

    public static final String BODY_TILT = "BodyTilt";
    /**
     * The turn from where vanilla faces a player's body to where it is drawn, degrees about the vertical, for a Modify
     * Bone on the root after everything else ({@link #facing}).
     */
    public static final String BODY_TURN = "BodyTurn";
    /**
     * How far the turn on the spot being played turns the body, degrees, to the right positive: where the turns' blend
     * space is read ({@link BaseState#TURN}).
     */
    public static final String TURN_ANGLE = "TurnAngle";
    /**
     * Where an upper arm lies while it uses an item vanilla draws by an arm pose of its own (a shield raised, a trident
     * drawn back, a horn): that pose, with the view and a crouch as vanilla adds them, as the angles a Modify Bone sets
     * the bone to in the body's space ({@link #armAim}); and how much of it is on, which is all of it while the arm
     * does one of those and none otherwise. Not a spyglass: vanilla draws one in use at the head, and its arm pose
     * alone holds the spyglass out upright at arm's length, so the spyglass is the clip's, folded to the eye.
     */
    public static final String RIGHT_ARM_AIM = "RightArmAim";

    public static final String RIGHT_ARM_AIM_WEIGHT = "RightArmAimWeight";
    public static final String LEFT_ARM_AIM = "LeftArmAim";
    public static final String LEFT_ARM_AIM_WEIGHT = "LeftArmAimWeight";
    /**
     * The cape and the elytra's wings, turned as vanilla turns them ({@link #back}): angles a Modify Bone sets each bone
     * to against the chest it hangs from, and the cape's move back off a chestplate, in blocks.
     */
    public static final String CAPE_TURN = "CapeTurn";

    public static final String CAPE_OFFSET = "CapeOffset";
    public static final String LEFT_WING_TURN = "LeftWingTurn";
    public static final String RIGHT_WING_TURN = "RightWingTurn";

    /**
     * The curves a clip that turns on the spot carries, for the body to be turned under it as it steps
     * ({@link #onTheSpot}): how far it has turned (degrees, to the right positive), how far through its turn it is (0
     * at its start to 1, where it stays until the clip comes round), and 1 all along. Read off the graph, so they are
     * the blend's (a turn blended with standing to turn less says it has turned less), and the first two are read over
     * the third: a pose fading in says less of all three.
     */
    public static final String TURN_YAW_CURVE = "TurnYaw";

    public static final String TURN_PHASE_CURVE = "TurnPhase";
    public static final String TURN_WEIGHT_CURVE = "TurnYawWeight";

    /**
     * Everything it writes, in the order a blueprint picking it declares them. The rates and the head's weight start at
     * 1: what the editor's preview, which has no body to read, plays at — clips at their own speed, not frozen.
     */
    public static final List<Variable> VARIABLES = List.of(
            new Variable(BASE, VarType.INT),
            new Variable(SPEED, VarType.FLOAT),
            new Variable(DIRECTION, VarType.FLOAT),
            new Variable(RATE, VarType.FLOAT, 1f),
            new Variable(RIGHT, VarType.INT),
            new Variable(RIGHT_WEIGHT, VarType.FLOAT),
            new Variable(LEFT, VarType.INT),
            new Variable(LEFT_WEIGHT, VarType.FLOAT),
            new Variable(UPPER, VarType.INT),
            new Variable(UPPER_WEIGHT, VarType.FLOAT),
            new Variable(AIM_PITCH, VarType.FLOAT),
            new Variable(ACTION_RATE, VarType.FLOAT, 1f),
            new Variable(HEAD_PITCH, VarType.VECTOR),
            new Variable(HEAD_YAW, VarType.VECTOR),
            new Variable(HEAD_WEIGHT, VarType.FLOAT, 1f),
            new Variable(BODY_TILT, VarType.VECTOR),
            new Variable(BODY_TURN, VarType.VECTOR),
            new Variable(TURN_ANGLE, VarType.FLOAT),
            new Variable(RIGHT_ARM_AIM, VarType.VECTOR),
            new Variable(RIGHT_ARM_AIM_WEIGHT, VarType.FLOAT),
            new Variable(LEFT_ARM_AIM, VarType.VECTOR),
            new Variable(LEFT_ARM_AIM_WEIGHT, VarType.FLOAT),
            new Variable(CAPE_TURN, VarType.VECTOR),
            new Variable(CAPE_OFFSET, VarType.VECTOR),
            new Variable(LEFT_WING_TURN, VarType.VECTOR),
            new Variable(RIGHT_WING_TURN, VarType.VECTOR));

    /**
     * What the legs are doing, in the order of {@link #BASE}'s poses. Standing is a state of its own, not the slow end
     * of moving: a blend space plays all its clips at one phase, which from standing is anywhere in the stride, and
     * blended in from standing that is a leg jumping to wherever it was ({@link #STILL_HOLD}). {@link #TURN} and
     * {@link #SNEAK_TURN} are standing and crouching still while the body steps round after the view
     * ({@link #onTheSpot}).
     */
    public enum BaseState {
        STAND,
        LOCOMOTION,
        SNEAK_STAND,
        SNEAK,
        JUMP_START,
        JUMP_AIR,
        JUMP_LAND,
        SWIM_IDLE,
        SWIM,
        CRAWL,
        CLIMB_UP,
        CLIMB_DOWN,
        CLIMB_IDLE,
        FLY,
        GLIDE,
        RIPTIDE,
        RIDE,
        ROW,
        SLEEP,
        DEATH,
        DEATH_FORWARD,
        TURN,
        SNEAK_TURN
    }

    /** What one arm is doing with what it holds, in the order of {@link #RIGHT}'s and {@link #LEFT}'s poses. */
    public enum ArmAction {
        HOLD,
        SWING,
        EAT,
        DRINK,
        BLOCK,
        SPYGLASS,
        HORN,
        BRUSH,
        SPEAR,
        FISHING,
        CAST,
        REEL
    }

    private static final ArmAction[] ARM_ACTIONS = ArmAction.values();

    /** What both arms and the chest do together, in the order of {@link #UPPER}'s poses. */
    public enum UpperAction {
        BOW_AIM_RIGHT,
        BOW_SHOOT_RIGHT,
        CROSSBOW_CHARGE_RIGHT,
        CROSSBOW_HOLD_RIGHT,
        THROW_RIGHT,
        BOW_AIM_LEFT,
        BOW_SHOOT_LEFT,
        CROSSBOW_CHARGE_LEFT,
        CROSSBOW_HOLD_LEFT,
        THROW_LEFT,
        HURT
    }

    private static final float TICKS_PER_SECOND = 20f;
    /** Upward speed, blocks per second, that only a jump gives a body leaving the ground (a jump starts at 8.4). */
    private static final float JUMP_SPEED = 2f;
    /** In the air this long without jumping (a ledge, a step down) before the body shows it, seconds. */
    private static final float FALL_DELAY = 0.15f;
    /** Below this vertical speed (blocks a second) another player is hovering, as far as flight goes. */
    private static final float HOVER_SPEED = 2f;
    /** How long another player has to hover to be taken as flying: a jump's top is over in a tenth of this. */
    private static final float HOVER_TIME = 0.4f;
    /** Creative flight goes down at 7.5 blocks a second at most; a body dropping faster is falling. */
    private static final float FLIGHT_FALL_LIMIT = 9f;

    private static final float JUMP_START_TIME = 0.35f;
    /** A fall must last this long for its landing to show, and is shown for {@link #LAND_TIME}, seconds. */
    private static final float LAND_AFTER = 0.4f;

    private static final float LAND_TIME = 0.22f;
    /** Climbing speed vanilla gives a ladder: up 2.35, down 3 (0.15 a tick), blocks per second. */
    private static final float CLIMB_UP_SPEED = 2.35f;

    private static final float CLIMB_DOWN_SPEED = 3f;
    /** Seconds for an arm or the upper body to take a pose or let it go. */
    private static final float LAYER_FADE = 0.12f;
    /**
     * Under this speed (blocks a second) the body is still; still this long (seconds) and it stands. The hold keeps a
     * turn from one side to the other, which passes through a tick or two of next to no speed, on the move.
     */
    private static final float STILL_SPEED = 0.25f;

    static final float STILL_HOLD = 0.1f;
    /** How far vanilla lets the head turn from the body, degrees. */
    private static final float HEAD_YAW_LIMIT = 75f;
    /**
     * Vanilla's body turns its back to the way it moves when that is more than 95 degrees from the view; these are
     * where ours turns its back and where it turns round again ({@link #facing}).
     */
    private static final float BACK_ON = 115f;

    private static final float BACK_OFF = 65f;
    /** More ticks than this since the body was last drawn and its facing starts over from vanilla's. */
    private static final int FACING_GAP = 10;
    /** Degrees vanilla's body angle may be off what its turn makes it before it is taken as set by something else. */
    private static final float SET_ELSEWHERE = 20f;
    /**
     * The speed (blocks a second) over which vanilla turns the body to the move ({@code LivingEntity.tick}'s 0.05 a
     * tick), and ticks after the last move that fast that the legs are still measured from where the body turns to
     * ({@link #aim}): a sneak turning round spends about three under it with its body not yet turned. Slower than that
     * all along (an item in use, sneaking with one), the body does not turn, and the legs are measured from it.
     */
    private static final float TURNING_SPEED = 1f;

    private static final int AIM_GRACE = 4;
    /**
     * Standing, the view this far from the body starts a step round to it, and the body is never left further behind
     * than the second (it is carried round with the view from there, as vanilla carries it): a little past vanilla's
     * 50 degrees, which a body stopped from a sideways step stands at, and the furthest the head turns.
     */
    private static final float TURN_START = 55f;

    private static final float TURN_LIMIT = HEAD_YAW_LIMIT;
    /**
     * With an item in use the body steps from this, and is left no further behind than vanilla leaves it: a bow drawn
     * points where the body faces.
     */
    private static final float TURN_START_USING = 20f;
    /**
     * Seconds a step waits for its pose's curves. They are missing while something plays over the body (a montage at
     * full weight leaves the poses under it out), and for {@link #TURN_RETRY} seconds after that the body is carried
     * round as vanilla carries it, before a step is tried again.
     */
    private static final float TURN_WAIT = 0.3f;

    private static final float TURN_RETRY = 1f;
    /** A step sets off while its clip, which plays round and round, is this near its start ({@link #TURN_PHASE_CURVE}). */
    private static final float TURN_ARMED = 0.15f;

    /** Vanilla's resting wing ({@code ElytraModel.setupAnim}): 15 degrees back, 15 out, radians. */
    private static final float WING_X = Mth.PI / 12f;

    private static final float WING_Z = -Mth.PI / 12f;
    /**
     * How far vanilla leans a crouching body forward ({@code HumanoidModel}'s {@code body.xRot}), radians. Vanilla's
     * cape and wings hang from the model, not the body, and turn this much further when crouching to follow it; ours
     * hang from the chest, which leans already.
     */
    private static final float CROUCH_LEAN = 0.5f;

    private static final float SHOOT_TIME = 0.45f;
    private static final float THROW_TIME = 0.6f;
    private static final float CAST_TIME = 0.9f;
    private static final float HURT_TIME = 0.35f;

    /** Whether the slots below have been looked up; each is -1 for a variable the blueprint lacks. */
    private boolean resolved;

    private int base;
    private int speed;
    private int direction;
    private int rate;
    private int right;
    private int rightWeight;
    private int left;
    private int leftWeight;
    private int upper;
    private int upperWeight;
    private int aimPitch;
    private int actionRate;
    private int headPitchSlot;
    private int headYawSlot;
    private int headWeight;
    private int bodyTilt;
    private int bodyTurn;
    private int turnAngle;
    private int rightArmAim;
    private int rightArmAimWeight;
    private int leftArmAim;
    private int leftArmAimWeight;
    private int capeTurn;
    private int capeOffset;
    private int leftWingTurn;
    private int rightWingTurn;
    private int turnWeightCurve = -1;
    private int turnYawCurve = -1;
    private int turnPhaseCurve = -1;

    /** The tick the update last ran on; {@link Integer#MIN_VALUE} before it has. */
    private int lastRunTick = Integer.MIN_VALUE;

    private boolean wasGrounded = true;
    /** Seconds under {@link #STILL_SPEED}; past {@link #STILL_HOLD} the body stands. Starts standing. */
    private float stillTime = Float.MAX_VALUE;

    private float airTime;
    private float jumpTimer;
    private float landTimer;
    private float lastDirection;
    private float hovering;
    private boolean seenFlying;

    private float rightNow;
    private float leftNow;
    private float upperNow;
    /** The action each arm's vanilla pose is for ({@link #RIGHT_ARM_AIM}), kept while it fades out, and how far in. */
    private ArmAction rightAimed = ArmAction.HOLD;

    private ArmAction leftAimed = ArmAction.HOLD;
    private float rightAimNow;
    private float leftAimNow;
    /** Each arm's {action ordinal, weight} this frame ({@link #arm}). */
    private final float[] rightTarget = new float[2];

    private final float[] leftTarget = new float[2];
    private final Quaternionf armTurn = new Quaternionf();
    private final Vector3f armAngles = new Vector3f();
    /** The elytra's wing, as vanilla keeps it eased on the player ({@code elytraRotX}...), radians. */
    private float wingX = WING_X;

    private float wingY;
    private float wingZ = WING_Z;
    /** The crouch's lean taken off the wings, eased as they are. */
    private float wingLean;

    private int rightPose;
    private int leftPose;
    private int upperPose;
    private float headNow = 1f;
    private float tip;
    private float bankNow;
    /** The flat move over the tick the elytra's bank last saw, and over the one before it, blocks a second. */
    private float flightX;

    private float flightZ;
    private float flightOX;
    private float flightOZ;
    private int flightTick = Integer.MIN_VALUE;

    /** The body's facing as this draws it, as vanilla keeps {@code yBodyRot}: this tick's, the last tick's. */
    private float facing;

    private float facingO;
    /** The tick {@link #facing} was last moved on; {@link Integer#MIN_VALUE} before it has been set. */
    private int facingTick = Integer.MIN_VALUE;
    /** Vanilla's body angle when {@link #facing} last moved on: where the next tick should find it. */
    private float seenBody;
    /** Whether the body has its back to the way it moves (stepping backward). */
    private boolean back;
    /** How much of {@link #facing} is drawn over vanilla's: none in the states vanilla faces some other way. */
    private float facingNow;
    /** Whether {@link #facing} is turning the body this frame (the state is one vanilla turns it by moving in). */
    private boolean facingOurs;
    /** The last tick the body moved over {@link #TURNING_SPEED}. */
    private int lastTurningTick = Integer.MIN_VALUE / 2;

    /** Whether the body stood on the spot the frame before ({@link #onTheSpot}). */
    private boolean wasOnTheSpot;
    /** The step's pose is being played: the legs' state says so. */
    private boolean turning;
    /** Its clip has come to its start and been given its angle: the body turns under it. */
    private boolean stepping;
    /** Whether the body was crouched as the step began: its pose is that posture's. */
    private boolean turnCrouched;
    /** Seconds the step's curves have been missing. */
    private float turnTime;
    /** What the clip last said of how far it has turned, and how far through it is. */
    private float turnYaw;

    private float turnPhase;
    /** Seconds until a step is tried again ({@link #TURN_RETRY}). */
    private float turnBlocked;
    /** The blueprint has no turn to play (no variable, or none of its clips carries the curves): vanilla's rule. */
    private boolean noTurns;

    private ItemUseAnimation lastUse = ItemUseAnimation.NONE;
    private HumanoidArm lastUseArm = HumanoidArm.RIGHT;
    private float shootTimer;
    private float throwTimer;
    private HumanoidArm releasedArm = HumanoidArm.RIGHT;
    private boolean wasSwinging;
    private float castTimer;
    private ArmAction castAction = ArmAction.CAST;
    private HumanoidArm castArm = HumanoidArm.RIGHT;
    private int lastHurtTime;
    private float hurtTimer;

    /** Declares the update; from {@link PlayerPrefab#register}, on both sides. */
    public static void register() {
        BlueprintJavaUpdates.register(ID, VanillaPlayerAnimUpdate::new, VARIABLES);
    }

    @Override
    public void run(AnimGraphInstance instance, float dt) {
        LivingEntity body = host(instance);
        if (body == null) {
            return;
        }
        if (!resolved) {
            resolve(instance);
        }
        dt = Math.max(0f, Math.min(dt, 0.25f));
        int tick = body.tickCount;
        if (lastRunTick == Integer.MIN_VALUE || tick < lastRunTick || tick - lastRunTick > FACING_GAP) {
            forgetTheGap(body);
        }
        lastRunTick = tick;

        float vx = (float) (body.getX() - body.xo) * TICKS_PER_SECOND;
        float vy = (float) (body.getY() - body.yo) * TICKS_PER_SECOND;
        float vz = (float) (body.getZ() - body.zo) * TICKS_PER_SECOND;
        float horizontal = Mth.sqrt(vx * vx + vz * vz);
        BaseState state = baseState(body, dt, vy, horizontal);
        float pt = FrameTime.partialTicks();
        // the body as drawn, between ticks for the head, which turns with the camera
        float bodyRot = facing(instance, body, state, dt, pt);
        if (horizontal > TURNING_SPEED) {
            lastTurningTick = body.tickCount;
        }
        if (horizontal > 0.1f) {
            // this tick's move, from where the body is turning to (aim) while it turns with the move, else from where
            // the body faces this tick
            boolean withTheMove = facingOurs && body.tickCount - lastTurningTick <= AIM_GRACE;
            float from = withTheMove
                    ? aim(body, vx, vz)
                    : body.yBodyRot + facingNow * Mth.wrapDegrees(this.facing - body.yBodyRot);
            float yaw = from * Mth.DEG_TO_RAD;
            float forward = -Mth.sin(yaw) * vx + Mth.cos(yaw) * vz;
            float rightward = -Mth.cos(yaw) * vx - Mth.sin(yaw) * vz;
            lastDirection = (float) Math.toDegrees(Math.atan2(rightward, forward));
        }

        // a step round to the view is the legs' pose while it lasts; everything else goes by the state it is taken in
        BaseState legs = !turning ? state : state == BaseState.SNEAK_STAND ? BaseState.SNEAK_TURN : BaseState.TURN;
        put(instance, base, legs.ordinal());
        put(instance, speed, horizontal);
        put(instance, direction, lastDirection);
        put(instance, rate, rate(state, horizontal, vy));

        hands(instance, body, dt, pt);
        head(instance, body, state, dt, pt, bodyRot);
        tilt(instance, body, state, dt, vx, vz);
        back(instance, body, dt, pt, bodyRot, vx, vy, vz);
    }

    /**
     * An update runs only for a body that is drawn: back in view after a while, what was last seen of the body (in the
     * air, drawing a bow, swinging, hurt, hovering) is not what it is doing now, and would play a landing, a release or
     * a flight it never made.
     */
    private void forgetTheGap(LivingEntity body) {
        wasGrounded = body.onGround();
        airTime = 0f;
        jumpTimer = 0f;
        landTimer = 0f;
        hovering = 0f;
        seenFlying = false;
        lastUse = ItemUseAnimation.NONE;
        shootTimer = 0f;
        throwTimer = 0f;
        castTimer = 0f;
        hurtTimer = 0f;
        wasSwinging = ItemUseLibrary.isSwinging(body);
        lastHurtTime = body.hurtTime;
    }

    @Nullable
    private static LivingEntity host(AnimGraphInstance instance) {
        Entity entity = instance.host() instanceof ESObject owner ? owner.hostEntity() : null;
        return entity instanceof LivingEntity living ? living : null;
    }

    private void resolve(AnimGraphInstance instance) {
        resolved = true;
        base = slot(instance, BASE);
        speed = slot(instance, SPEED);
        direction = slot(instance, DIRECTION);
        rate = slot(instance, RATE);
        right = slot(instance, RIGHT);
        rightWeight = slot(instance, RIGHT_WEIGHT);
        left = slot(instance, LEFT);
        leftWeight = slot(instance, LEFT_WEIGHT);
        upper = slot(instance, UPPER);
        upperWeight = slot(instance, UPPER_WEIGHT);
        aimPitch = slot(instance, AIM_PITCH);
        actionRate = slot(instance, ACTION_RATE);
        headPitchSlot = slot(instance, HEAD_PITCH);
        headYawSlot = slot(instance, HEAD_YAW);
        headWeight = slot(instance, HEAD_WEIGHT);
        bodyTilt = slot(instance, BODY_TILT);
        bodyTurn = slot(instance, BODY_TURN);
        turnAngle = slot(instance, TURN_ANGLE);
        rightArmAim = slot(instance, RIGHT_ARM_AIM);
        rightArmAimWeight = slot(instance, RIGHT_ARM_AIM_WEIGHT);
        leftArmAim = slot(instance, LEFT_ARM_AIM);
        leftArmAimWeight = slot(instance, LEFT_ARM_AIM_WEIGHT);
        capeTurn = slot(instance, CAPE_TURN);
        capeOffset = slot(instance, CAPE_OFFSET);
        leftWingTurn = slot(instance, LEFT_WING_TURN);
        rightWingTurn = slot(instance, RIGHT_WING_TURN);
        // known to the graph only if a clip it plays carries them: a blueprint with no turn in it has none
        turnWeightCurve = instance.curveIndex(TURN_WEIGHT_CURVE);
        turnYawCurve = instance.curveIndex(TURN_YAW_CURVE);
        turnPhaseCurve = instance.curveIndex(TURN_PHASE_CURVE);
        noTurns = turnAngle < 0 || bodyTurn < 0 || turnWeightCurve < 0 || turnYawCurve < 0 || turnPhaseCurve < 0;
    }

    private static int slot(AnimGraphInstance instance, String name) {
        for (Variable variable : VARIABLES) {
            if (variable.name().equals(name)) {
                return BlueprintJavaUpdates.slot(instance, name, variable.type());
            }
        }
        throw new IllegalArgumentException(name);
    }

    private static void put(AnimGraphInstance instance, int slot, float value) {
        if (slot >= 0) {
            instance.setParamRaw(slot, value);
        }
    }

    private static void put(AnimGraphInstance instance, int slot, float x, float y, float z) {
        if (slot >= 0) {
            instance.setParamRaw(slot, x);
            instance.setParamRaw(slot + 1, y);
            instance.setParamRaw(slot + 2, z);
        }
    }

    // ---- the body ----

    /**
     * Whether a player is flying (creative or spectator flight). Their own client and the server know
     * ({@code Abilities.flying}); nobody else is told, as abilities go only to their own player
     * ({@code ClientboundPlayerAbilitiesPacket}). For another player on this client it is read from what is sent: one who
     * may fly, off the ground and out of water, that has hung in the air without falling for a moment, flies until it
     * lands — a jump's top lasts a fraction of that, a fall is fast.
     */
    private boolean flying(Player player, boolean grounded, float vy, float dt) {
        if (!player.level().isClientSide() || player.isLocalPlayer()) {
            return player.getAbilities().flying;
        }
        boolean mayFly = player.isCreative() || player.isSpectator();
        if (!mayFly || grounded || player.isInWater() || player.onClimbable() || player.isFallFlying()) {
            hovering = 0f;
            seenFlying = false;
            return false;
        }
        if (vy < -FLIGHT_FALL_LIMIT) {
            // faster than flight goes down: the flight was turned off, or it never was one
            seenFlying = false;
        }
        hovering = Math.abs(vy) < HOVER_SPEED ? hovering + dt : 0f;
        if (hovering > HOVER_TIME) {
            seenFlying = true;
        }
        return seenFlying;
    }

    private BaseState baseState(LivingEntity body, float dt, float vy, float horizontal) {
        // kept in every state, so the state after a landing, a ladder, a boat or water knows whether the body is still
        stillTime = horizontal >= STILL_SPEED ? 0f : stillTime + dt;
        boolean grounded = body.onGround();
        if (grounded) {
            if (!wasGrounded && airTime > LAND_AFTER && horizontal < 3f && !body.isCrouching()) {
                landTimer = LAND_TIME;
            }
            airTime = 0f;
            jumpTimer = 0f;
        } else {
            if (wasGrounded && vy > JUMP_SPEED) {
                jumpTimer = JUMP_START_TIME;
            }
            airTime += dt;
        }
        wasGrounded = grounded;
        jumpTimer = Math.max(0f, jumpTimer - dt);
        landTimer = Math.max(0f, landTimer - dt);

        if (body.isDeadOrDying()) {
            return (body.getUUID().getLeastSignificantBits() & 1) == 0 ? BaseState.DEATH : BaseState.DEATH_FORWARD;
        }
        if (body.isSleeping()) {
            return BaseState.SLEEP;
        }
        if (body.isPassenger()) {
            return rowing(body) ? BaseState.ROW : BaseState.RIDE;
        }
        if (body.isAutoSpinAttack()) {
            return BaseState.RIPTIDE;
        }
        if (body.isFallFlying()) {
            return BaseState.GLIDE;
        }
        if (body instanceof Player player && flying(player, grounded, vy, dt)) {
            return BaseState.FLY;
        }
        if (body.isVisuallySwimming()) {
            return body.isInWater() ? BaseState.SWIM : BaseState.CRAWL;
        }
        if (body.isInWater() && !grounded) {
            return BaseState.SWIM_IDLE;
        }
        if (body.onClimbable() && !grounded) {
            if (vy > 0.3f) {
                return BaseState.CLIMB_UP;
            }
            return vy < -0.3f ? BaseState.CLIMB_DOWN : BaseState.CLIMB_IDLE;
        }
        if (!grounded && (jumpTimer > 0f || airTime > FALL_DELAY)) {
            return jumpTimer > 0f ? BaseState.JUMP_START : BaseState.JUMP_AIR;
        }
        if (landTimer > 0f) {
            return BaseState.JUMP_LAND;
        }
        boolean moving = stillTime <= STILL_HOLD;
        if (body.isCrouching()) {
            return moving ? BaseState.SNEAK : BaseState.SNEAK_STAND;
        }
        return moving ? BaseState.LOCOMOTION : BaseState.STAND;
    }

    private static boolean rowing(LivingEntity body) {
        return body.getVehicle() instanceof Boat boat
                && boat.getControllingPassenger() == body
                && (boat.getPaddleState(0) || boat.getPaddleState(1));
    }

    /**
     * How fast the state's clip plays. The moving clips cover their blend space row's speed at rate 1
     * ({@link PlayerBlendSpaces}), so between the rows it is 1, past the fastest the speed over that row's, and under
     * the slowest (the space holds its input at it) the speed over that row's: the feet keep to the ground, and a body
     * coming to a stop slows its stride before it stands. The crawl's and the swim's do not (a crawl's knees cover a
     * fifth of a crawling player's speed), and keep a cadence that reads as moving.
     */
    private static float rate(BaseState state, float horizontal, float vy) {
        return switch (state) {
            // standing too: the moving space fades out over standing, still reading the rate, and a stride that slowed
            // as the body stopped would otherwise pick up again as it fades (standing's clip does not read it)
            case STAND, LOCOMOTION -> locomotionRate(horizontal);
            // faster than a sneak only with Swift Sneak
            case SNEAK_STAND, SNEAK -> Math.min(horizontal / PlayerBlendSpaces.SNEAK_SPEED, 2.5f);
            case CRAWL ->
                horizontal < 0.2f ? 1f : 1.2f * Mth.clamp(horizontal / PlayerBlendSpaces.CRAWL_SPEED, 0.6f, 1.6f);
            case SWIM -> Mth.clamp(horizontal / 3f, 0.6f, 1.8f);
            case CLIMB_UP -> Mth.clamp(vy / CLIMB_UP_SPEED, 0.5f, 1.6f);
            case CLIMB_DOWN -> Mth.clamp(-vy / CLIMB_DOWN_SPEED, 0.5f, 1.6f);
            default -> 1f;
        };
    }

    /** The stroll slowed under a stroll, 1 up to a sprint, past it (Speed, a push) the sprint sped up, to 2. */
    static float locomotionRate(float speed) {
        if (speed < PlayerBlendSpaces.STROLL) {
            return speed / PlayerBlendSpaces.STROLL;
        }
        return Mth.clamp(speed / PlayerBlendSpaces.SPRINT, 1f, 2f);
    }

    // ---- the facing ----

    /**
     * Where the body faces, drawn: vanilla's {@code yBodyRot} but for one thing, written to {@link #BODY_TURN} as the
     * difference. Returns the facing drawn this frame, degrees.
     *
     * <p>Vanilla turns a moving body toward where it goes, or its back to it when that is past 95 degrees from the
     * view, and keeps it within 50 degrees of the view ({@code LivingEntity.tick}, {@code tickHeadTurn}). A step
     * straight sideways is 90 degrees from the view; turning the view during it carries the step past 95 and back as
     * the body's speed catches up with the keys, and vanilla turns the body half round and back within a few ticks,
     * which a pose blended by direction shows as the upper body swinging round. Here the back turns at
     * {@value #BACK_ON} and round again under {@value #BACK_OFF}, the rest as vanilla does it, tick by tick.
     *
     * <p>Standing still, vanilla carries the body round with the view once the two are 50 degrees apart, the legs as
     * they stood. Here the feet stay where they are and the body steps round ({@link #onTheSpot}).
     *
     * <p>Only where vanilla's angle is vanilla's turn: a player's, on its feet or in the air. A mob's body is faced by
     * its own rules ({@code BodyRotationControl}); a vehicle, a bed, a death or a mover driving the body sets it
     * otherwise. Anything else that sets it (a command, a mod) is seen when the angle is not what vanilla's turn would
     * have made it, and taken as it is.
     */
    private float facing(AnimGraphInstance instance, LivingEntity body, BaseState state, float dt, float pt) {
        boolean ours = body instanceof Player
                && DrivenEntities.drivingMover(body) == null
                && switch (state) {
                    case RIDE, ROW, SLEEP, DEATH, DEATH_FORWARD -> false;
                    default -> true;
                };
        facingOurs = ours;
        boolean spot = ours && !noTurns && (state == BaseState.STAND || state == BaseState.SNEAK_STAND);
        int tick = body.tickCount;
        int ticks = tick - facingTick;
        if (facingTick == Integer.MIN_VALUE || ticks < 0 || ticks > FACING_GAP || (!ours && facingNow == 0f)) {
            takeVanillas(body);
        } else if (ticks > 0) {
            facingTick = tick;
            if (ours) {
                // one tick to check against vanilla's; more (frames slower than ticks) have only the last one's move
                stepFacing(body, ticks, ticks == 1, spot);
            } else {
                facingO = facing;
            }
            seenBody = body.yBodyRot;
        }
        if (spot) {
            onTheSpot(instance, body, state == BaseState.SNEAK_STAND, dt, pt);
        } else {
            endTurn();
        }
        wasOnTheSpot = spot;
        facingNow = approach(facingNow, ours ? 1f : 0f, dt);
        float vanilla = Mth.rotLerp(pt, body.yBodyRotO, body.yBodyRot);
        float turn = facingNow * Mth.wrapDegrees(Mth.rotLerp(pt, facingO, facing) - vanilla);
        // turning right is a negative turn about +Y, as the head's
        put(instance, bodyTurn, 0f, -turn, 0f);
        return vanilla + turn;
    }

    /**
     * A body standing on the spot: its feet stay where they are while the view turns, the head turning to it, and once
     * the view is {@value #TURN_START} degrees round the body steps after it. The step is a clip that turns in place
     * ({@link BaseState#TURN}, blended with standing to turn by less than the clip does), and the body is turned under
     * it by what the clip's curves say it has turned ({@link #TURN_YAW_CURVE}), so the foot on the ground is not dragged
     * over it. A view that outruns the step carries the body with it from {@value #TURN_LIMIT} degrees, as vanilla does
     * from 50.
     *
     * <p>Behind a shield there are no steps: the shield has to be where the game blocks, and vanilla keeps the body
     * within 15 degrees of the view for it, closer than a step is worth.
     *
     * <p>Frame by frame, where the rest of {@link #facing} goes tick by tick: the curves are the pose graph's last
     * update's, a frame behind the legs.
     */
    private void onTheSpot(AnimGraphInstance instance, LivingEntity body, boolean crouched, float dt, float pt) {
        if (!wasOnTheSpot) {
            // where the body was drawn as it stopped: nothing turns it from here but its steps
            facing = Mth.rotLerp(pt, facingO, facing);
        }
        float view = Mth.rotLerp(pt, body.yHeadRotO, body.yHeadRot);
        turnBlocked = Math.max(0f, turnBlocked - dt);
        boolean using = ItemUseLibrary.isUsingItem(body);
        boolean steps = !body.isBlocking() && turnBlocked == 0f;
        float start = using ? TURN_START_USING : TURN_START;
        if (turning && (crouched != turnCrouched || !steps)) {
            // the step's pose is the other posture's now, and its clip not where a step of this one would be
            endTurn();
        }
        if (body.attackAnim > 0f) {
            // a swing turns the body to the view, as vanilla's does (three tenths of the way a tick)
            endTurn();
            facing += Mth.wrapDegrees(view - facing) * (1f - (float) Math.pow(0.7, dt * TICKS_PER_SECOND));
        } else if (steps) {
            if (!turning && Math.abs(Mth.wrapDegrees(view - facing)) > start) {
                turning = true;
                stepping = false;
                turnCrouched = crouched;
                turnTime = 0f;
                // standing, until the clip is at its start
                put(instance, turnAngle, 0f);
            }
            if (turning) {
                followTurn(instance, view, start, dt);
            }
        }
        float limit = !steps || using ? headReach(body) : TURN_LIMIT;
        float off = Mth.wrapDegrees(view - facing);
        if (Math.abs(off) > limit) {
            facing += off - Math.signum(off) * limit;
        }
        facingO = facing;
    }

    /**
     * One frame of a step. Its clip plays round and round, in whatever pose list or fade the blueprint has it, so
     * where it is comes from its curves and nothing is taken of how the graph got there: the step sets off as the
     * clip passes its start, which is when the blend is given the angle to turn; the body is turned by what the clip
     * has turned since the frame before; and when the clip has done turning the blend is stood again, so what is
     * left of the clip, or a fade out of it, is the body standing.
     */
    private void followTurn(AnimGraphInstance instance, float view, float start, float dt) {
        float weight = instance.curveValue(turnWeightCurve);
        if (weight <= 0.01f) {
            turnTime += dt;
            if (turnTime > TURN_WAIT) {
                endTurn();
                turnBlocked = TURN_RETRY;
            }
            return;
        }
        turnTime = 0f;
        float phase = instance.curveValue(turnPhaseCurve) / weight;
        if (!stepping) {
            if (phase < TURN_ARMED) {
                float off = Mth.wrapDegrees(view - facing);
                if (Math.abs(off) > start) {
                    stepping = true;
                    turnYaw = 0f;
                    turnPhase = phase;
                    put(instance, turnAngle, Mth.clamp(off, -TURN_LIMIT, TURN_LIMIT));
                } else {
                    endTurn();
                }
            }
            return;
        }
        // back at its start without having been seen done: a frame longer than the clip stands at its end
        boolean round = phase < turnPhase;
        if (!round) {
            float yaw = instance.curveValue(turnYawCurve) / weight;
            facing += yaw - turnYaw;
            turnYaw = yaw;
            turnPhase = phase;
        }
        if (round || phase >= 0.999f) {
            stepping = false;
            put(instance, turnAngle, 0f);
            if (Math.abs(Mth.wrapDegrees(view - facing)) <= start) {
                endTurn();
            }
            // else the pose stays, and the next step sets off as the clip comes round
        }
    }

    /** The step given up where it is; a pose still fading out goes on as it was. */
    private void endTurn() {
        turning = false;
        stepping = false;
    }

    /** How far vanilla lets the view turn from the body before the body goes with it: closer behind a shield. */
    private static float headReach(LivingEntity body) {
        return body.isBlocking() ? 15f : 50f;
    }

    /** Vanilla's angle as it is, and its back to the move if vanilla's is: what goes on from here goes on from that. */
    private void takeVanillas(LivingEntity body) {
        endTurn();
        facing = body.yBodyRot;
        facingO = body.yBodyRotO;
        seenBody = body.yBodyRot;
        facingTick = body.tickCount;
        double dx = body.getX() - body.xo;
        double dz = body.getZ() - body.zo;
        back = dx * dx + dz * dz > 0.0025f && Math.abs(Mth.wrapDegrees(body.yBodyRot - travel(dx, dz))) > 90f;
    }

    /** The yaw of a move, as vanilla measures it. */
    private static float travel(double dx, double dz) {
        return (float) Mth.atan2(dz, dx) * Mth.RAD_TO_DEG - 90f;
    }

    /**
     * Where {@link #facing} is turning the body to, for the move {@code (vx, vz)}: the move, or its back to it as the
     * back is turned now, as near the view as the body may face. The legs' {@link #DIRECTION} is measured from here,
     * not from where the body faces this tick: turning from one side to the other, the move goes round in a tick and
     * the body in four, and measured from the body the legs were asked to step back for those four ticks, through the
     * clips in between. Only while the body turns with the move ({@link #TURNING_SPEED}, {@link #AIM_GRACE}).
     */
    private float aim(LivingEntity body, float vx, float vz) {
        float view = tickView(body);
        if (body.attackAnim > 0f) {
            return view;
        }
        float travel = travel(vx, vz);
        float off = Math.abs(Mth.wrapDegrees(travel - view));
        boolean turned = back ? off > BACK_OFF : off > BACK_ON;
        float limit = headReach(body);
        return view + Mth.clamp(Mth.wrapDegrees((turned ? travel - 180f : travel) - view), -limit, limit);
    }

    /**
     * The view vanilla turned the body by in the last tick. A player's own view has moved with the mouse since
     * ({@code Entity.turn}, every frame); its head angle was set to the view in the tick ({@code Player.serverAiStep})
     * and the mouse leaves it alone. Anyone else's view only moves in the tick.
     */
    private static float tickView(LivingEntity body) {
        return body instanceof Player player && player.isLocalPlayer() ? player.yHeadRot : body.getYRot();
    }

    /**
     * {@code ticks} of the body's turn, with the back turned as {@link #facing} says. When {@code check}, first whether
     * vanilla's angle came from vanilla's turn: it was where the last tick left it, and is where that turn takes it (to
     * within {@value #SET_ELSEWHERE} degrees). A body on the {@code spot} is only checked: its steps turn it
     * ({@link #onTheSpot}).
     */
    private void stepFacing(LivingEntity body, int ticks, boolean check, boolean spot) {
        double dx = body.getX() - body.xo;
        double dz = body.getZ() - body.zo;
        boolean moving = dx * dx + dz * dz > 0.0025f;
        float view = tickView(body);
        float travel = moving ? travel(dx, dz) : 0f;
        float off = Math.abs(Mth.wrapDegrees(travel - view));
        if (check) {
            float vanillas = turned(body, body.yBodyRotO, moving, travel, off > 95f, view);
            if (Math.abs(Mth.wrapDegrees(body.yBodyRotO - seenBody)) > 0.5f
                    || Math.abs(Mth.wrapDegrees(body.yBodyRot - vanillas)) > SET_ELSEWHERE) {
                takeVanillas(body);
                return;
            }
        }
        if (spot) {
            return;
        }
        if (moving) {
            back = back ? off > BACK_OFF : off > BACK_ON;
        }
        for (int i = 0; i < ticks; i++) {
            facingO = facing;
            facing = turned(body, facing, moving, travel, back, view);
        }
    }

    /**
     * One tick of vanilla's body turn from {@code from} ({@code LivingEntity.tick} and {@code tickHeadTurn}): 30% of
     * the way to the move, or to its back when {@code backToIt}, or to the view during a swing; then no further from
     * the view than vanilla allows.
     */
    private static float turned(
            LivingEntity body, float from, boolean moving, float travel, boolean backToIt, float view) {
        float target = from;
        if (moving) {
            target = backToIt ? travel - 180f : travel;
        }
        if (body.attackAnim > 0f) {
            target = view;
        }
        float to = from + Mth.wrapDegrees(target - from) * 0.3f;
        float fromView = Mth.wrapDegrees(view - to);
        // LivingEntity.getMaxHeadRotationRelativeToBody, and Player's behind a shield
        float limit = headReach(body);
        if (Math.abs(fromView) > limit) {
            to += fromView - Math.signum(fromView) * limit;
        }
        return to;
    }

    // ---- the hands ----

    private void hands(AnimGraphInstance instance, LivingEntity body, float dt, float pt) {
        boolean using = ItemUseLibrary.isUsingItem(body);
        ItemUseAnimation use = using ? ItemUseLibrary.getItemUseAnimation(body) : ItemUseAnimation.NONE;
        HumanoidArm useArm = using ? ItemUseLibrary.getItemUseArm(body) : lastUseArm;
        if (!using && lastUse == ItemUseAnimation.BOW) {
            shootTimer = SHOOT_TIME;
            releasedArm = lastUseArm;
        }
        if (!using && lastUse == ItemUseAnimation.SPEAR) {
            throwTimer = THROW_TIME;
            releasedArm = lastUseArm;
        }
        lastUse = use;
        lastUseArm = useArm;
        shootTimer = Math.max(0f, shootTimer - dt);
        throwTimer = Math.max(0f, throwTimer - dt);

        boolean swinging = ItemUseLibrary.isSwinging(body);
        HumanoidArm swingArm = ItemUseLibrary.getSwingingArm(body);
        if (swinging && !wasSwinging && body instanceof Player player && holdsRod(body, swingArm)) {
            castAction = player.fishing != null ? ArmAction.REEL : ArmAction.CAST;
            castArm = swingArm;
            castTimer = CAST_TIME;
        }
        wasSwinging = swinging;
        castTimer = Math.max(0f, castTimer - dt);

        int hurt = body.hurtTime;
        if (hurt > lastHurtTime && hurt > 0) {
            hurtTimer = HURT_TIME;
        }
        lastHurtTime = hurt;
        hurtTimer = Math.max(0f, hurtTimer - dt);

        // the whole upper body first: when it has something to do, the arms are its
        UpperAction whole = null;
        float charge = 1f;
        if (use == ItemUseAnimation.BOW) {
            whole = useArm == HumanoidArm.RIGHT ? UpperAction.BOW_AIM_RIGHT : UpperAction.BOW_AIM_LEFT;
        } else if (use == ItemUseAnimation.CROSSBOW) {
            whole = useArm == HumanoidArm.RIGHT ? UpperAction.CROSSBOW_CHARGE_RIGHT : UpperAction.CROSSBOW_CHARGE_LEFT;
            // the clip is 1.7 s; a crossbow charges in 1.25 s, Quick Charge shortens it (the use lasts 3 ticks longer:
            // the arms follow the charge, AnimationUtils.animateCrossbowCharge)
            int total = CrossbowItem.getChargeDuration(body.getUseItem(), body);
            charge = total > 0 ? Mth.clamp(1.7f / (total / TICKS_PER_SECOND), 0.5f, 4f) : 1f;
        } else if (shootTimer > 0f) {
            whole = releasedArm == HumanoidArm.RIGHT ? UpperAction.BOW_SHOOT_RIGHT : UpperAction.BOW_SHOOT_LEFT;
        } else if (throwTimer > 0f) {
            whole = releasedArm == HumanoidArm.RIGHT ? UpperAction.THROW_RIGHT : UpperAction.THROW_LEFT;
        } else if (ItemUseLibrary.getArmPose(body, HumanoidArm.RIGHT) == ItemArmPose.CROSSBOW_HOLD) {
            whole = UpperAction.CROSSBOW_HOLD_RIGHT;
        } else if (ItemUseLibrary.getArmPose(body, HumanoidArm.LEFT) == ItemArmPose.CROSSBOW_HOLD) {
            whole = UpperAction.CROSSBOW_HOLD_LEFT;
        } else if (hurtTimer > 0f && !swinging && !using) {
            whole = UpperAction.HURT;
        }
        if (whole != null) {
            upperPose = whole.ordinal();
        }
        upperNow = approach(upperNow, whole != null ? 1f : 0f, dt);
        put(instance, upper, upperPose);
        put(instance, upperWeight, upperNow);
        put(instance, aimPitch, Mth.clamp(Mth.lerp(pt, body.xRotO, body.getXRot()), -60f, 60f));
        put(instance, actionRate, whole != null && charge != 1f ? charge : 1f);

        arm(rightTarget, body, HumanoidArm.RIGHT, whole != null, use, useArm, swinging, swingArm);
        arm(leftTarget, body, HumanoidArm.LEFT, whole != null, use, useArm, swinging, swingArm);
        if (rightTarget[1] > 0f) {
            rightPose = (int) rightTarget[0];
        }
        if (leftTarget[1] > 0f) {
            leftPose = (int) leftTarget[0];
        }
        // a swing is on from its first frame, as vanilla's is; anything else fades
        rightNow = snaps(rightTarget) ? rightTarget[1] : approach(rightNow, rightTarget[1], dt);
        leftNow = snaps(leftTarget) ? leftTarget[1] : approach(leftNow, leftTarget[1], dt);
        ArmAction rightAim = aimed(rightTarget);
        ArmAction leftAim = aimed(leftTarget);
        rightAimed = rightAim != null ? rightAim : rightAimed;
        leftAimed = leftAim != null ? leftAim : leftAimed;
        rightAimNow = approach(rightAimNow, rightAim != null ? 1f : 0f, dt);
        leftAimNow = approach(leftAimNow, leftAim != null ? 1f : 0f, dt);
        put(instance, right, rightPose);
        put(instance, rightWeight, rightNow);
        put(instance, left, leftPose);
        put(instance, leftWeight, leftNow);
    }

    /** Sets {@code out} to {action ordinal, weight} for one arm. */
    private void arm(
            float[] out,
            LivingEntity body,
            HumanoidArm arm,
            boolean upperBusy,
            ItemUseAnimation use,
            HumanoidArm useArm,
            boolean swinging,
            HumanoidArm swingArm) {
        ArmAction action = armAction(body, arm, upperBusy, use, useArm, swinging, swingArm);
        out[0] = action == null ? 0 : action.ordinal();
        if (action == null) {
            out[1] = 0f;
        } else if (action != ArmAction.HOLD) {
            out[1] = 1f;
        } else {
            // vanilla's "holding something" pose halves the arm's swing and brings it forward a little: half of the
            // held pose over the walking arm is the same
            out[1] = ItemUseLibrary.getArmPose(body, arm) == ItemArmPose.EMPTY ? 0f : 0.5f;
        }
    }

    @Nullable
    private ArmAction armAction(
            LivingEntity body,
            HumanoidArm arm,
            boolean upperBusy,
            ItemUseAnimation use,
            HumanoidArm useArm,
            boolean swinging,
            HumanoidArm swingArm) {
        if (upperBusy) {
            return null;
        }
        if (castTimer > 0f && castArm == arm) {
            return castAction;
        }
        if (swinging && swingArm == arm) {
            return ArmAction.SWING;
        }
        if (use != ItemUseAnimation.NONE && useArm == arm) {
            ArmAction action =
                    switch (use) {
                        case EAT -> ArmAction.EAT;
                        case DRINK -> ArmAction.DRINK;
                        case BLOCK -> ArmAction.BLOCK;
                        case SPEAR -> ArmAction.SPEAR;
                        case SPYGLASS -> ArmAction.SPYGLASS;
                        case TOOT_HORN -> ArmAction.HORN;
                        case BRUSH -> ArmAction.BRUSH;
                        default -> null;
                    };
            if (action != null) {
                return action;
            }
        }
        if (body instanceof Player player && player.fishing != null && holdsRod(body, arm)) {
            return ArmAction.FISHING;
        }
        return ArmAction.HOLD;
    }

    /** The action of an arm's target that vanilla poses the arm for ({@link #armAim}), or null. */
    @Nullable
    private static ArmAction aimed(float[] target) {
        if (target[1] <= 0f) {
            return null;
        }
        ArmAction action = ARM_ACTIONS[(int) target[0]];
        return switch (action) {
            case BLOCK, SPEAR, HORN -> action;
            default -> null;
        };
    }

    private static boolean snaps(float[] target) {
        int action = (int) target[0];
        return target[1] > 0f
                && (action == ArmAction.SWING.ordinal()
                        || action == ArmAction.CAST.ordinal()
                        || action == ArmAction.REEL.ordinal());
    }

    private static boolean holdsRod(LivingEntity body, HumanoidArm arm) {
        boolean main = body.getMainArm() == arm;
        return (main ? body.getMainHandItem() : body.getOffhandItem()).getItem() instanceof FishingRodItem;
    }

    private static float approach(float now, float target, float dt) {
        float step = dt / LAYER_FADE;
        return now < target ? Math.min(target, now + step) : Math.max(target, now - step);
    }

    // ---- the head ----

    /**
     * Vanilla's head: turned from the body by the head's yaw and tipped by the view's pitch, both limited as vanilla
     * limits them. Lying states (swimming, crawling, the elytra, the riptide, sleeping, dying) leave the head to their
     * clip.
     */
    private void head(
            AnimGraphInstance instance, LivingEntity body, BaseState state, float dt, float pt, float bodyRot) {
        boolean lying =
                switch (state) {
                    case SWIM, CRAWL, GLIDE, RIPTIDE, SLEEP, DEATH, DEATH_FORWARD -> true;
                    default -> false;
                };
        // between ticks as vanilla's renderer reads them, so the head turns as smoothly as the camera does
        float headRot = Mth.rotLerp(pt, body.yHeadRotO, body.yHeadRot);
        float headYaw = Mth.clamp(Mth.wrapDegrees(headRot - bodyRot), -HEAD_YAW_LIMIT, HEAD_YAW_LIMIT);
        float headPitch = Mth.clamp(Mth.lerp(pt, body.xRotO, body.getXRot()), -90f, 90f);
        headNow = approach(headNow, lying ? 0f : 1f, dt);
        // prefab space faces -Z with +X to the character's right: looking down tips the top of the head forward,
        // a negative turn about +X; turning right is a negative turn about +Y. Two variables, applied pitch first and
        // the yaw over it, because one Modify Bone turns about the body's axes and would roll a head turned aside.
        put(instance, headPitchSlot, -headPitch, 0f, 0f);
        put(instance, headYawSlot, 0f, -headYaw, 0f);
        put(instance, headWeight, headNow);
        // the arms that go with the head, where it does: a lying body's are its clip's
        boolean crouching = body.isCrouching();
        armAim(
                instance,
                rightArmAim,
                rightArmAimWeight,
                rightAimed,
                true,
                rightAimNow * headNow,
                headPitch,
                headYaw,
                crouching);
        armAim(
                instance,
                leftArmAim,
                leftArmAimWeight,
                leftAimed,
                false,
                leftAimNow * headNow,
                headPitch,
                headYaw,
                crouching);
    }

    /**
     * Vanilla's pose for an arm using {@code action}'s item ({@code HumanoidModel.poseRightArm}, {@code poseLeftArm}
     * and the crouch after them): raised about the shoulders' line, then turned about the body's height, both going
     * with the head where vanilla's do. The game draws the item where that arm would hold it (a shield upright, a
     * trident level over the head), so the upper arm is set to it against the body rather than posed under the chest,
     * which a crouch leans and a walk sways.
     *
     * @param headPitch the view's pitch, degrees, down positive
     * @param headYaw the head's turn from the body, degrees, to the right positive
     */
    private void armAim(
            AnimGraphInstance instance,
            int angles,
            int weight,
            ArmAction action,
            boolean right,
            float on,
            float headPitch,
            float headYaw,
            boolean crouching) {
        put(instance, weight, on);
        if (on <= 0f) {
            return;
        }
        // vanilla's xRot and yRot, degrees: raised forward and up is negative, and so is a turn to the left
        float inward = right ? -1f : 1f;
        float raised;
        float turned;
        switch (action) {
            case BLOCK -> {
                raised = -54f + Mth.clamp(headPitch, -80f, 25f);
                turned = inward * 30f + Mth.clamp(headYaw, -30f, 30f);
            }
            case HORN -> {
                raised = Mth.clamp(headPitch, -68.75f, 68.75f) - 85f;
                turned = inward * 30f + headYaw;
            }
            default -> {
                // a trident drawn back: straight up, whatever the view
                raised = -180f;
                turned = 0f;
            }
        }
        if (crouching) {
            raised += 22.9f;
        }
        // The body's space here faces the other way from vanilla's model (-Z ahead, +X to the right, +Y up, against
        // vanilla's +Y down), which turns both angles round; and a bone at rest in it is turned half round about the
        // height (the importer faces a model authored to +Z the game's way at its root). The yaw is about the body's
        // height, so it is the outer turn, as in vanilla's.
        armTurn.rotationY(-turned * Mth.DEG_TO_RAD)
                .rotateX(-raised * Mth.DEG_TO_RAD)
                .rotateY(Mth.PI)
                .getEulerAnglesXYZ(armAngles);
        put(instance, angles, armAngles.x * Mth.RAD_TO_DEG, armAngles.y * Mth.RAD_TO_DEG, armAngles.z * Mth.RAD_TO_DEG);
    }

    // ---- the whole body ----

    /**
     * Vanilla's renderer tips the whole model with the view while swimming, on the elytra and in the riptide, and banks
     * it on the elytra by how far the flight is from where the player looks ({@code PlayerRenderer.setupRotations}).
     * Those clips already lie the body down level; this is the rest: the view's pitch, and the bank, about the hips.
     * The elytra's tip comes in over vanilla's first ten ticks of flight.
     */
    private void tilt(AnimGraphInstance instance, LivingEntity body, BaseState state, float dt, float vx, float vz) {
        float pt = FrameTime.partialTicks();
        float pitch = Mth.lerp(pt, body.xRotO, body.getXRot());
        float tipTarget = 0f;
        float bankTarget = 0f;
        switch (state) {
            case SWIM, RIPTIDE -> tipTarget = pitch;
            case GLIDE -> {
                float flying = body.getFallFlyingTicks() + pt;
                tipTarget = Mth.clamp(flying * flying / 100f, 0f, 1f) * pitch;
                int ticks = body.tickCount - flightTick;
                if (flightTick == Integer.MIN_VALUE || ticks < 0 || ticks > 2) {
                    flightOX = vx;
                    flightOZ = vz;
                } else if (ticks > 0) {
                    flightOX = flightX;
                    flightOZ = flightZ;
                }
                flightX = vx;
                flightZ = vz;
                flightTick = body.tickCount;
                bankTarget = bank(body, pt, Mth.lerp(pt, flightOX, flightX), Mth.lerp(pt, flightOZ, flightZ));
            }
            default -> {}
        }
        // eased toward, so a state that tips starts level and one that does not lies back down level
        float step = dt / LAYER_FADE * 90f;
        tip = tip + Mth.clamp(tipTarget - tip, -step, step);
        bankNow = state == BaseState.GLIDE ? bankTarget : bankNow + Mth.clamp(-bankNow, -step, step);
        // the same sense as the head's pitch (looking down tips the body nose down, a negative turn about +X); the
        // bank is vanilla's turn about the body's length, which lies along -Z
        put(instance, bodyTilt, -tip, 0f, -bankNow);
    }

    /**
     * Vanilla's elytra bank: the angle from where the player looks to where they fly, both flat, signed by the turn. The
     * flight is the body's move over the last tick, eased from the tick before's through the tick as vanilla eases its
     * velocity ({@code getDeltaMovementLerped}): vanilla reads the velocity, which only the player's own client has
     * right, and a move held for the tick against a view turned every frame shakes the bank twenty times a second.
     */
    private static float bank(LivingEntity body, float pt, float vx, float vz) {
        // getViewVector's flat part (Entity.calculateViewVector), without the Vec3 a frame
        float level = Mth.cos(body.getViewXRot(pt) * Mth.DEG_TO_RAD);
        float yaw = -body.getViewYRot(pt) * Mth.DEG_TO_RAD;
        double viewX = Mth.sin(yaw) * level;
        double viewZ = Mth.cos(yaw) * level;
        double flightSq = vx * vx + vz * vz;
        double viewSq = viewX * viewX + viewZ * viewZ;
        if (flightSq <= 1e-6 || viewSq <= 1e-6) {
            return 0f;
        }
        double cos = Mth.clamp((vx * viewX + vz * viewZ) / Math.sqrt(flightSq * viewSq), -1.0, 1.0);
        double side = vx * viewZ - vz * viewX;
        return (float) Math.toDegrees(Math.signum(side) * Math.acos(cos));
    }

    // ---- the cape and the elytra ----

    /**
     * The cape as vanilla's {@code CapeLayer} swings it, and the elytra's wings as {@code ElytraModel} spreads them, as
     * turns of their bones against the chest. The cape trails a point vanilla moves after the player every tick
     * ({@code Player.moveCloak}): lifted by a fall, swung back by going forward, aside by going sideways, and bobbing
     * with the walk. The wings rest folded, spread with a glide as the fall slows, and droop crouching, eased toward
     * where they are going as vanilla eases them each frame.
     *
     * <p>Vanilla's angles are against its model, ours against the chest: the crouch's lean comes off, since our chest
     * leans already, outside the rest of the turn as the body's lean is (a wing droops about its own hinge before it
     * spreads). A wing's fall is read from the move over the last tick, as everything here is, where vanilla reads the
     * velocity only the player's own client has right.
     *
     * @param bodyRot the body's facing as drawn, degrees
     */
    private void back(
            AnimGraphInstance instance,
            LivingEntity body,
            float dt,
            float pt,
            float bodyRot,
            float vx,
            float vy,
            float vz) {
        boolean crouching = body.isCrouching();
        float lean = crouching ? CROUCH_LEAN * Mth.RAD_TO_DEG : 0f;

        float lift = 0f;
        float behind = 0f;
        float aside = 0f;
        if (body instanceof Player player) {
            double dx = Mth.lerp(pt, player.xCloakO, player.xCloak) - Mth.lerp(pt, player.xo, player.getX());
            double dy = Mth.lerp(pt, player.yCloakO, player.yCloak) - Mth.lerp(pt, player.yo, player.getY());
            double dz = Mth.lerp(pt, player.zCloakO, player.zCloak) - Mth.lerp(pt, player.zo, player.getZ());
            float sin = Mth.sin(bodyRot * Mth.DEG_TO_RAD);
            float cos = -Mth.cos(bodyRot * Mth.DEG_TO_RAD);
            lift = Mth.clamp((float) dy * 10f, -6f, 32f);
            behind = Mth.clamp((float) (dx * sin + dz * cos) * 100f, 0f, 150f);
            aside = Mth.clamp((float) (dx * cos - dz * sin) * 100f, -20f, 20f);
            float bob = Mth.lerp(pt, player.oBob, player.bob);
            lift += Mth.sin(Mth.lerp(pt, player.walkDistO, player.walkDist) * 6f) * 32f * bob;
        }
        if (crouching) {
            lift += 25f;
        }
        // Vanilla's XP(6 + behind / 2 + lift), ZP(aside / 2), YP(180 - aside / 2); the half turn is the mesh's own. Our
        // model is vanilla's turned half round about X (+Y up, +Z ahead), which turns Y and Z the other way.
        armTurn.rotationX((6f + behind / 2f + lift - lean) * Mth.DEG_TO_RAD)
                .rotateZ(-aside / 2f * Mth.DEG_TO_RAD)
                .rotateY(aside / 2f * Mth.DEG_TO_RAD);
        putAngles(instance, capeTurn, armTurn);
        // off a chestplate as vanilla moves it (PlayerModel.setupAnim's cloak.y and z): up and back, in blocks
        boolean chestplate = !body.getItemBySlot(EquipmentSlot.CHEST).isEmpty();
        float pixel = PlayerPrefab.HEIGHT / 32f;
        put(instance, capeOffset, 0f, chestplate ? 0.85f * pixel : 0f, chestplate ? -1.1f * pixel : 0f);

        float x = WING_X;
        float y = 0f;
        float z = WING_Z;
        if (body.isFallFlying()) {
            float open = 1f;
            float speed = Mth.sqrt(vx * vx + vy * vy + vz * vz);
            if (vy < 0f && speed > 1e-4f) {
                open = 1f - (float) Math.pow(-vy / speed, 1.5);
            }
            x = open * (Mth.PI / 9f) + (1f - open) * x;
            z = open * (-Mth.PI / 2f) + (1f - open) * z;
        } else if (crouching) {
            x = Mth.PI * 2f / 9f;
            z = -Mth.PI / 4f;
            y = 0.08726646f;
        }
        // vanilla eases a tenth of the way each frame: here a tenth each sixtieth of a second, whatever the frame rate.
        // The lean taken off eases with them, as our chest fades into its crouch.
        float ease = 1f - (float) Math.pow(0.9, dt * 60f);
        wingX += (x - wingX) * ease;
        wingY += (y - wingY) * ease;
        wingZ += (z - wingZ) * ease;
        wingLean += ((crouching ? CROUCH_LEAN : 0f) - wingLean) * ease;
        // ModelPart turns Z, then Y, then X; the right wing is the left mirrored (ElytraModel). The lean is the body's,
        // outside all of it.
        armTurn.rotationX(-wingLean).rotateZ(-wingZ).rotateY(-wingY).rotateX(wingX);
        putAngles(instance, leftWingTurn, armTurn);
        armTurn.rotationX(-wingLean).rotateZ(wingZ).rotateY(wingY).rotateX(wingX);
        putAngles(instance, rightWingTurn, armTurn);
    }

    /** A turn as the angles a Modify Bone takes (about X, then Y, then Z), degrees. */
    private void putAngles(AnimGraphInstance instance, int slot, Quaternionf turn) {
        turn.getEulerAnglesXYZ(armAngles);
        put(instance, slot, armAngles.x * Mth.RAD_TO_DEG, armAngles.y * Mth.RAD_TO_DEG, armAngles.z * Mth.RAD_TO_DEG);
    }
}
