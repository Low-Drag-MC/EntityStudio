package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothConfig;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.ItemArmPose;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseAnimation;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseLibrary;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates.Variable;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import java.util.ArrayList;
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
 * and writes what its pose graph should play. The built-in player's blueprint runs it; any blueprint declaring the same
 * {@link #VARIABLES} can, a mob's included. It moves nothing (vanilla does); the one thing drawn otherwise than vanilla
 * is which way a player's body faces ({@link #facing}). Besides the variables, it keeps the body's cloths clear of the
 * armour worn over it ({@link #clearOfArmour}).
 *
 * <p>The integer variables are ordinals of {@link BaseState}, {@link ArmAction} and {@link UpperAction}, in the order
 * of a Blend Poses by Int's pins. {@link #HEAD_PITCH}, {@link #HEAD_YAW}, {@link #BODY_TILT} and {@link #BODY_TURN}
 * are turns in degrees for a Modify Bone (additive, in the body's space).
 *
 * <p>Only state vanilla sends every client is read, so another machine draws a player as the player sees themselves.
 * Speed is the change of position over the last tick: vanilla does not send a player's velocity. Creative flight is
 * not sent either, and is read from how other players move ({@link #flying}).
 *
 * <p>One per animated body. A variable the blueprint lacks, or declares with another width, is skipped.
 */
public final class VanillaPlayerAnimUpdate implements EventGraphRunner {

    public static final String ID_STRING = "es:vanilla_player";
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "vanilla_player");

    public static final String BASE = "Base";
    /** Blocks per second over the ground. */
    public static final String SPEED = "Speed";
    /** Degrees from where the body faces to where it moves, positive to its right. */
    public static final String DIRECTION = "Direction";
    /** How fast the body's clip plays ({@link #rate}). */
    public static final String RATE = "Rate";

    public static final String RIGHT = "RightAction";
    public static final String RIGHT_WEIGHT = "RightWeight";
    public static final String LEFT = "LeftAction";
    public static final String LEFT_WEIGHT = "LeftWeight";
    public static final String UPPER = "UpperAction";
    public static final String UPPER_WEIGHT = "UpperWeight";
    /** The view's pitch, degrees, down positive, clamped to ±60: the bow's and the crossbow's aim. */
    public static final String AIM_PITCH = "AimPitch";
    /**
     * Half the head's yaw while a bow is drawn (and let go) or a crossbow shouldered, as Modify Bone angles in the
     * body's space, for the waist and the chest each: the item points where the head looks, as vanilla's arms follow the
     * head then ({@code HumanoidModel.poseRightArm}), and {@link #HEAD_YAW} turns the head by what is left.
     */
    public static final String AIM_YAW = "AimYaw";
    /** The play rate of an action whose clip follows the item (a crossbow's charge time). */
    public static final String ACTION_RATE = "ActionRate";

    public static final String HEAD_PITCH = "HeadPitch";
    public static final String HEAD_YAW = "HeadYaw";
    /** 1 where the head follows the view, 0 where the state's clip has it (lying down). */
    public static final String HEAD_WEIGHT = "HeadWeight";

    public static final String BODY_TILT = "BodyTilt";
    /**
     * From vanilla's body facing to the drawn one, degrees about the vertical, for a Modify Bone on the root after
     * everything else ({@link #facing}).
     */
    public static final String BODY_TURN = "BodyTurn";
    /** Where the turns' blend space is read: how far the step being played turns, degrees, right positive. */
    public static final String TURN_ANGLE = "TurnAngle";
    /**
     * An upper arm's vanilla pose, with the view and crouch as vanilla adds them, while it uses an item vanilla poses
     * the arm for (a raised shield, a drawn trident, a horn): Modify Bone angles in the body's space ({@link #armAim}),
     * with a weight that is 1 while the arm does one of those. Not the spyglass: vanilla draws it at the head, and its
     * arm pose alone holds it out upright at arm's length, so the clip keeps it folded to the eye (doc 71 §19.4).
     */
    public static final String RIGHT_ARM_AIM = "RightArmAim";

    public static final String RIGHT_ARM_AIM_WEIGHT = "RightArmAimWeight";
    public static final String LEFT_ARM_AIM = "LeftArmAim";
    public static final String LEFT_ARM_AIM_WEIGHT = "LeftArmAimWeight";
    /**
     * The cape's move back off a chestplate, in blocks, and the elytra's wings as vanilla turns them ({@link #back}):
     * angles a Modify Bone sets each wing's bone to against the chest. The cape itself is cloth (doc 72 §9), swung by
     * the body's own motion, not turned here.
     */
    public static final String CAPE_OFFSET = "CapeOffset";

    public static final String LEFT_WING_TURN = "LeftWingTurn";
    public static final String RIGHT_WING_TURN = "RightWingTurn";

    /**
     * Whether the body's main hand is its left ({@code getMainArm}): which arm the blueprint's main-hand grip layer is
     * called for, and what an overlay implementing it asks to know which arm it is posing.
     */
    public static final String LEFT_HANDED = "LeftHanded";

    /**
     * Curves a turn-on-the-spot clip carries ({@link #onTheSpot}): how far it has turned (degrees, right positive), how
     * far through its turn it is (0 at its start to 1, held until the clip comes round), and 1 all along. Read off the
     * graph, so they are the blend's; the first two are divided by the third, which a pose fading in scales as well.
     */
    public static final String TURN_YAW_CURVE = "TurnYaw";

    public static final String TURN_PHASE_CURVE = "TurnPhase";
    public static final String TURN_WEIGHT_CURVE = "TurnYawWeight";

    /**
     * In the order a blueprint picking it declares them. The rates and the head's weight default to 1 so the editor's
     * preview, which has no body to read, plays clips at their own speed instead of frozen.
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
            new Variable(AIM_YAW, VarType.VECTOR),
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
            new Variable(CAPE_OFFSET, VarType.VECTOR),
            new Variable(LEFT_WING_TURN, VarType.VECTOR),
            new Variable(RIGHT_WING_TURN, VarType.VECTOR),
            new Variable(LEFT_HANDED, VarType.BOOL));

    /**
     * What the legs are doing, in the order of {@link #BASE}'s poses. Standing is its own state, not the slow end of
     * moving: a blend space plays all its clips at one phase, and setting off from standing inside one jumps a leg to
     * wherever that phase is in the stride (doc 71 §16). {@link #TURN} and {@link #SNEAK_TURN} are steps round after
     * the view, standing or crouching ({@link #onTheSpot}).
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
        THROW_LEFT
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
    /** Slower than this, blocks a second, a climbing body holds on. */
    private static final float CLIMBING_SPEED = 0.3f;
    /** Seconds for an arm or the upper body to take a pose or let it go. */
    private static final float LAYER_FADE = 0.12f;
    /**
     * Under this speed (blocks a second) the body is still; still this long (seconds) and it stands. The hold keeps a
     * turn from one side to the other, which passes through a tick or two of next to no speed, on the move.
     */
    private static final float STILL_SPEED = 0.25f;

    static final float STILL_HOLD = 0.1f;
    /** Not drawn for more ticks than this, a body starts over from what vanilla says now ({@link #forgetTheGap}). */
    private static final int FACING_GAP = 10;
    /** Degrees vanilla's body angle may be off what its turn makes it before it is taken as set by something else. */
    private static final float SET_ELSEWHERE = 20f;
    /**
     * Over this speed (blocks a second) vanilla turns the body to the move ({@code LivingEntity.tick}'s 0.05 a tick).
     * Until {@link #AIM_GRACE} ticks after the last such move the legs are measured from where the body turns to
     * ({@link #aim}): a sneak turning round spends about three ticks under it with its body not yet turned. Slower all
     * along, they are measured from the body.
     */
    private static final float TURNING_SPEED = 1f;

    private static final int AIM_GRACE = 4;
    /**
     * Seconds a step waits for its pose's curves, which are missing while a full-weight montage plays over the body;
     * then for {@link #TURN_RETRY} seconds the body is carried round as vanilla's is before a step is tried again.
     */
    private static final float TURN_WAIT = 0.3f;

    private static final float TURN_RETRY = 1f;
    /** A step sets off while its looping clip is this near its start ({@link #TURN_PHASE_CURVE}). */
    private static final float TURN_ARMED = 0.15f;

    /** Vanilla's resting wing ({@code ElytraModel.setupAnim}): 15 degrees back, 15 out, radians. */
    private static final float WING_X = Mth.PI / 12f;

    private static final float WING_Z = -Mth.PI / 12f;
    /**
     * How far vanilla leans a crouching body forward ({@code HumanoidModel}'s {@code body.xRot}), radians. Vanilla's
     * wings hang from the model, not the body, and turn this much further when crouching to follow it; ours hang from
     * the chest, which leans already, so it comes off.
     */
    private static final float CROUCH_LEAN = 0.5f;

    private static final float SHOOT_TIME = 0.45f;
    private static final float THROW_TIME = 0.6f;
    private static final float CAST_TIME = 0.9f;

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
    private int aimYaw;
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
    private int capeOffset;
    private int leftWingTurn;
    private int rightWingTurn;
    private int leftHanded;
    private int turnWeightCurve = -1;
    private int turnYawCurve = -1;
    private int turnPhaseCurve = -1;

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
    /** How far the upper body is in an aim that follows the head's yaw ({@link #AIM_YAW}). */
    private float aimingNow;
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
    private int facingTick = Integer.MIN_VALUE;
    /** Vanilla's body angle when {@link #facing} last moved on: where the next tick should find it. */
    private float seenBody;
    /** Whether the body has its back to the way it moves (stepping backward). */
    private boolean back;
    /** How much of {@link #facing} is drawn over vanilla's: none in the states vanilla faces some other way. */
    private float facingNow;
    /** Whether {@link #facing} is turning the body this frame (the state is one vanilla turns it by moving in). */
    private boolean facingOurs;
    /** Whether the last frame drew vanilla's angle, all of it, and took {@link #facing} from it. */
    private boolean onVanillas;
    /** How far round from the view the body stood still, degrees, as its steps bring it round ({@link #onTheSpot}). */
    private float leftBehind;
    /** The last tick the body moved over {@link #TURNING_SPEED}. */
    private int lastTurningTick = Integer.MIN_VALUE / 2;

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

    /** The rule's numbers this frame ({@link PlayerFacingComponent}): the body's own, or the defaults. */
    private float leash = PlayerFacingComponent.LEASH;

    private float blockingLeash = PlayerFacingComponent.BLOCKING_LEASH;
    private float backOn = PlayerFacingComponent.BACK_ON;
    private float backOff = PlayerFacingComponent.BACK_OFF;
    private boolean stepsOn = PlayerFacingComponent.STEPS;
    private float stepStart = PlayerFacingComponent.STEP_START;
    private float stepStartUsing = PlayerFacingComponent.STEP_START_USING;
    private float stepLimit = PlayerFacingComponent.STEP_LIMIT;
    private float headYawLimit = PlayerFacingComponent.HEAD_YAW_LIMIT;
    /** How much of the view the body is drawn facing over the rest ({@link PlayerFacing#drawnFacingView}). */
    private float viewNow;

    private ItemUseAnimation lastUse = ItemUseAnimation.NONE;
    private HumanoidArm lastUseArm = HumanoidArm.RIGHT;
    private float shootTimer;
    private float throwTimer;
    private HumanoidArm releasedArm = HumanoidArm.RIGHT;
    private boolean wasSwinging;
    private float castTimer;
    private ArmAction castAction = ArmAction.CAST;
    private HumanoidArm castArm = HumanoidArm.RIGHT;
    private final Vector3f ownVelocity = new Vector3f();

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
        readDials(body);

        MovementComponent mover = DrivenEntities.drivingMover(body);
        // carried by a deck: the walk is the body's own across it, which its mover's velocity is (the base left out),
        // not the deck's travel — a body standing on a sailing boat stands
        Vector3f velocity = mover != null && mover.getMovementBase() != null
                ? inOwnFrame(body, mover.velocity(ownVelocity))
                : moved(body).mul(TICKS_PER_SECOND);
        float vx = velocity.x;
        float vy = velocity.y;
        float vz = velocity.z;
        float horizontal = Mth.sqrt(vx * vx + vz * vz);
        boolean climbs = mover != null && mover.hasGameplayTag(MoverTags.IS_CLIMBING, true);
        // hand over hand sideways too, along what its mover climbs
        float climb = climbs && Math.abs(vy) < horizontal ? horizontal : vy;
        BaseState state = baseState(body, dt, vy, horizontal, climbs, climb);
        float pt = FrameTime.partialTicks();
        // as drawn, between ticks: the head, which turns with the camera, is measured from it
        float bodyRot = facing(instance, body, state, dt, pt);
        if (horizontal > TURNING_SPEED) {
            lastTurningTick = body.tickCount;
        }
        if (horizontal > 0.1f) {
            // measured from where the body is turning to while it turns with the move (aim), else from its facing
            boolean withTheMove = facingOurs && body.tickCount - lastTurningTick <= AIM_GRACE;
            float from = withTheMove
                    ? aim(body, vx, vz)
                    : body.yBodyRot + facingNow * Mth.wrapDegrees(this.facing - body.yBodyRot);
            from += viewNow * Mth.wrapDegrees(tickView(body) - from);
            float yaw = from * Mth.DEG_TO_RAD;
            float forward = -Mth.sin(yaw) * vx + Mth.cos(yaw) * vz;
            float rightward = -Mth.cos(yaw) * vx - Mth.sin(yaw) * vz;
            lastDirection = (float) Math.toDegrees(Math.atan2(rightward, forward));
        }

        // a step round is only the legs' pose: everything else reads the state it is taken in
        BaseState legs = !turning ? state : state == BaseState.SNEAK_STAND ? BaseState.SNEAK_TURN : BaseState.TURN;
        put(instance, base, legs.ordinal());
        put(instance, speed, horizontal);
        put(instance, direction, lastDirection);
        put(instance, rate, rate(state, horizontal, climb));
        put(instance, leftHanded, body.getMainArm() == HumanoidArm.LEFT ? 1f : 0f);

        hands(instance, body, dt, pt);
        head(instance, body, state, dt, pt, bodyRot);
        tilt(instance, body, state, dt, vx, vz);
        back(instance, body, dt, vx, vy, vz);
    }

    /** The body's move in the last tick, as it sees it itself. */
    private Vector3f moved(LivingEntity body) {
        return inOwnFrame(body, ownVelocity.set(body.getX() - body.xo, body.getY() - body.yo, body.getZ() - body.zo));
    }

    /**
     * {@code v} against the body's own way up, as its angles are (doc 43): for one that walks up a wall that is ahead,
     * where the world's x and z say it stands and its y says it rises.
     */
    private static Vector3f inOwnFrame(LivingEntity body, Vector3f v) {
        Vector3f up = IESEntity.of(body).esTurnedUp();
        return up == null ? v : MovementUtils.worldToLocal(up, v);
    }

    /**
     * Updates run only while a body is drawn: back in view after a while, what was last seen of it (in the air, drawing
     * a bow, hovering) is stale and would play a landing, a release or a flight it never made.
     */
    private void forgetTheGap(LivingEntity body) {
        wasGrounded = grounded(body);
        airTime = 0f;
        jumpTimer = 0f;
        landTimer = 0f;
        hovering = 0f;
        seenFlying = false;
        lastUse = ItemUseAnimation.NONE;
        shootTimer = 0f;
        throwTimer = 0f;
        castTimer = 0f;
        wasSwinging = ItemUseLibrary.isSwinging(body);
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
        aimYaw = slot(instance, AIM_YAW);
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
        capeOffset = slot(instance, CAPE_OFFSET);
        leftWingTurn = slot(instance, LEFT_WING_TURN);
        rightWingTurn = slot(instance, RIGHT_WING_TURN);
        leftHanded = slot(instance, LEFT_HANDED);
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
     * Whether a player is in creative or spectator flight. Only their own client and the server know: abilities go to
     * their own player alone ({@code ClientboundPlayerAbilitiesPacket}). Another player who may fly, off the ground and
     * out of water, is taken as flying once it has hung in the air for {@link #HOVER_TIME}, until it lands.
     */
    private boolean flying(Player player, boolean grounded, boolean climbing, float vy, float dt) {
        if (!player.level().isClientSide() || player.isLocalPlayer()) {
            return player.getAbilities().flying;
        }
        boolean mayFly = player.isCreative() || player.isSpectator();
        if (!mayFly || grounded || player.isInWater() || climbing || player.isFallFlying()) {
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

    /**
     * Whether the body is not in the air, as far as its animation goes: on the ground, or with no gravity
     * ({@link LivingEntity#getGravity}: the flag, or a gravity attribute of 0) — nothing pulls it down, so what takes it
     * up and down is its own (a montage's root motion takes its height then, {@code VanillaLayeredMoves}), and it neither
     * falls nor lands, however far off the ground it is.
     *
     * @implNote Unreal's Flying, which an animation blueprint does not read as falling ({@code IsFalling} is the
     *     Falling mode only): a climb authored with its height in the root is played in Flying, and ends without a
     *     landing.
     */
    private static boolean grounded(LivingEntity body) {
        return body.onGround() || body.getGravity() == 0.0;
    }

    /**
     * @param climbs whether its mover climbs ({@link MoverTags#IS_CLIMBING}), be it something vanilla does not know as
     *               climbable
     * @param climb  how fast it climbs, if it does, blocks a second; negative going down
     */
    private BaseState baseState(LivingEntity body, float dt, float vy, float horizontal, boolean climbs, float climb) {
        // in every state, so the one after a landing, a ladder, a boat or water knows whether the body is still
        stillTime = horizontal >= STILL_SPEED ? 0f : stillTime + dt;
        boolean grounded = grounded(body);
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
            // carried, not falling: off it onto the ground, the body stands rather than lands from a fall as long as
            // the ride (a rider is not on the ground, so every tick of it counted as one in the air)
            airTime = 0f;
            jumpTimer = 0f;
            landTimer = 0f;
            if (!body.getVehicle().shouldRiderSit()) {
                return BaseState.STAND;
            }
            return rowing(body) ? BaseState.ROW : BaseState.RIDE;
        }
        if (body.isAutoSpinAttack()) {
            return BaseState.RIPTIDE;
        }
        if (body.isFallFlying()) {
            return BaseState.GLIDE;
        }
        boolean climbing = climbs || body.onClimbable();
        if (body instanceof Player player && flying(player, grounded, climbing, vy, dt) && !climbs) {
            return BaseState.FLY;
        }
        if (body.isVisuallySwimming()) {
            return body.isInWater() ? BaseState.SWIM : BaseState.CRAWL;
        }
        if (body.isInWater() && !grounded) {
            return BaseState.SWIM_IDLE;
        }
        if (climbing && !grounded) {
            // held, not falling: off it onto the ground, the body stands rather than lands
            airTime = 0f;
            if (climb > CLIMBING_SPEED) {
                return BaseState.CLIMB_UP;
            }
            return climb < -CLIMBING_SPEED ? BaseState.CLIMB_DOWN : BaseState.CLIMB_IDLE;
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
     * How fast the state's clip plays ({@link #locomotionRate} for the moving space): a body coming to a stop slows its
     * stride before it stands. Crawling and swimming keep a cadence that reads as moving instead (a crawl's knees cover
     * a fifth of a crawling player's speed).
     */
    private static float rate(BaseState state, float horizontal, float vy) {
        return switch (state) {
            // standing too: the moving space still reads the rate as it fades out, and its stride, slowed as the body
            // stopped, would otherwise pick up again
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

    /**
     * The walk slowed under the speed its feet keep to the ground at, 1 up to a sprint, past it (Speed, a push) the
     * sprint sped up, to 2.
     */
    static float locomotionRate(float speed) {
        if (speed < PlayerBlendSpaces.WALK_CLIP_SPEED) {
            return speed / PlayerBlendSpaces.WALK_CLIP_SPEED;
        }
        return Mth.clamp(speed / PlayerBlendSpaces.SPRINT, 1f, 2f);
    }

    // ---- the facing ----

    /**
     * Where the body faces as drawn: vanilla's {@code yBodyRot} with two changes, written to {@link #BODY_TURN} as the
     * difference. Returns the facing drawn this frame, degrees.
     *
     * <p>Vanilla turns a moving body toward the move, or its back to it past 95 degrees from the view, within 50
     * degrees of the view ({@code LivingEntity.tick}, {@code tickHeadTurn}). A sideways step is 90 degrees off; turning
     * the view during it crosses 95 back and forth, and vanilla flips the body half round within a few ticks, which the
     * legs' direction blend shows as the upper body swinging. Here the back turns at {@link #backOn} (115 unless the
     * body's {@link PlayerFacingComponent} says otherwise) and round again under {@link #backOff} (65), the rest as
     * vanilla does it, tick by tick (doc 71 §14). Standing still, where vanilla drags the body round with the view, the
     * feet stay and the body steps round ({@link #onTheSpot}).
     *
     * <p>Only where vanilla's angle comes from that turn: a player's, on its feet or in the air. A mob's body has its
     * own rules ({@code BodyRotationControl}); a vehicle, a bed, a death, a driving mover or a montage's root motion
     * sets it otherwise, and so does a body set to face its walk or the view ({@link PlayerFacing}). Anything else that
     * sets it (a command, a mod) is noticed when the angle is not what the turn would have made it, and taken as it is.
     *
     * <p>Over all of it, a body facing its walk is drawn facing the view in its own player's first person when so set
     * ({@link PlayerFacing#drawnFacingView}), faded in and out as the rest is.
     */
    private float facing(AnimGraphInstance instance, LivingEntity body, BaseState state, float dt, float pt) {
        boolean placed = body instanceof Player
                && DrivenEntities.drivingMover(body) == null
                && switch (state) {
                    case RIDE, ROW, SLEEP, DEATH, DEATH_FORWARD -> false;
                    default -> true;
                };
        boolean free = placed && Float.isNaN(IESEntity.of(body).esRootMotionYaw());
        boolean ours = free && !PlayerFacing.turnsBody(body);
        facingOurs = ours;
        boolean spot = ours && !noTurns && (state == BaseState.STAND || state == BaseState.SNEAK_STAND);
        int tick = body.tickCount;
        int ticks = tick - facingTick;
        boolean wasOnVanillas = onVanillas;
        onVanillas = !ours && facingNow == 0f;
        if (facingTick == Integer.MIN_VALUE || ticks < 0 || ticks > FACING_GAP || onVanillas) {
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
        // back from vanilla's angle, which this one was taken from as drawn, there is nothing to fade across: fading
        // would show vanilla's own turn of the tick instead (a rider let off swings to within 50 degrees of the view
        // and back)
        facingNow = ours && wasOnVanillas ? 1f : approach(facingNow, ours ? 1f : 0f, dt);
        float vanilla = Mth.rotLerp(pt, body.yBodyRotO, body.yBodyRot);
        float turn = facingNow * Mth.wrapDegrees(Mth.rotLerp(pt, facingO, facing) - vanilla);
        // the settings hold the body at the walk on every copy; only this one's own screen draws it to the view, and
        // not while anything else turns it
        boolean toView = placed && BodyFacing.ruleTurns(body) && PlayerFacing.drawnFacingView(body);
        viewNow = approach(viewNow, toView ? 1f : 0f, dt);
        if (viewNow > 0f) {
            float view = Mth.rotLerp(pt, body.yHeadRotO, body.yHeadRot);
            turn += viewNow * Mth.wrapDegrees(view - (vanilla + turn));
        }
        // turning right is a negative turn about +Y, as the head's
        put(instance, bodyTurn, 0f, -turn, 0f);
        return vanilla + turn;
    }

    /**
     * A body standing still: the feet stay while the view turns, and once the view is {@link #stepStart} degrees round
     * (55; with an item in use, or a loaded crossbow up, {@link #stepStartUsing}, 20) the body steps after it. The step
     * is a clip that turns in place ({@link BaseState#TURN}, blended with standing to turn less), and the body is
     * turned by what the clip's curves say it has turned, so the planted foot is not dragged. A view that outruns the
     * steps carries the body from {@link #stepLimit} degrees (75, the furthest the head turns), as vanilla does from 50
     * (doc 71 §18.2). With steps turned off the feet stay until then.
     *
     * <p>With an item in use the body is left no further behind than walking leaves it: a bow drawn points where the
     * body faces, and the trunk turns for the rest ({@link #AIM_YAW}). No steps behind a shield: vanilla keeps the body
     * within 15 degrees of the view so the shield is where the game blocks, closer than a step is worth.
     *
     * <p>Frame by frame, where the rest of {@link #facing} goes tick by tick: the curves are the pose graph's last
     * update's, a frame behind the legs.
     */
    private void onTheSpot(AnimGraphInstance instance, LivingEntity body, boolean crouched, float dt, float pt) {
        float view = Mth.rotLerp(pt, body.yHeadRotO, body.yHeadRot);
        if (!wasOnTheSpot) {
            // where the body was drawn as it stopped: nothing turns it from here but its steps
            facing = Mth.rotLerp(pt, facingO, facing);
            leftBehind = Math.abs(Mth.wrapDegrees(view - facing));
        }
        turnBlocked = Math.max(0f, turnBlocked - dt);
        boolean using = ItemUseLibrary.isUsingItem(body)
                || ItemUseLibrary.getArmPose(body, HumanoidArm.RIGHT) == ItemArmPose.CROSSBOW_HOLD
                || ItemUseLibrary.getArmPose(body, HumanoidArm.LEFT) == ItemArmPose.CROSSBOW_HOLD;
        boolean held = body.isBlocking() || turnBlocked > 0f;
        boolean steps = stepsOn && !held;
        float start = using ? stepStartUsing : stepStart;
        if (turning && (crouched != turnCrouched || !steps)) {
            // the posture changed under the step: its clip is not where a step of this one would be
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
        float limit = held || using ? headReach(body) : stepLimit;
        if (!using && !body.isBlocking()) {
            // come onto its feet further round than that (off a ride, out of a bed), it steps round from there: only
            // the view going on further carries it
            limit = Math.max(limit, leftBehind);
        }
        float off = Mth.wrapDegrees(view - facing);
        if (Math.abs(off) > limit) {
            facing += off - Math.signum(off) * limit;
        }
        leftBehind = Math.min(leftBehind, Math.abs(Mth.wrapDegrees(view - facing)));
        facingO = facing;
    }

    /**
     * One frame of a step. The clip loops in whatever pose list or fade the blueprint gives it, so only its curves say
     * where it is: the step sets off as the clip passes its start (the blend gets the angle then), the body turns by
     * what the clip turned since the last frame, and once it is done the angle goes back to 0, so the rest of the clip,
     * or its fade out, is standing.
     */
    private void followTurn(AnimGraphInstance instance, float view, float start, float dt) {
        float weight = instance.curveValue(turnWeightCurve);
        if (weight <= 0.01f) {
            turnTime += dt;
            // a body left further round than the head reaches is not carried meanwhile (onTheSpot): it waits for its
            // step however long, and steps as soon as the montage over it lets the step's pose through
            if (turnTime > TURN_WAIT && leftBehind <= stepLimit) {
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
                    put(instance, turnAngle, Mth.clamp(off, -stepLimit, stepLimit));
                } else {
                    endTurn();
                }
            }
            return;
        }
        // wrapped round without being seen done: a frame longer than the clip stands at its end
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

    /** How far the view may turn from the body before it goes along: {@link #leash}, {@link #blockingLeash}. */
    private float headReach(LivingEntity body) {
        return body.isBlocking() ? blockingLeash : leash;
    }

    /** Vanilla's {@link #headReach} ({@code getMaxHeadRotationRelativeToBody}), which its own turn keeps to. */
    private static float vanillasReach(LivingEntity body) {
        return body.isBlocking() ? 15f : 50f;
    }

    private void readDials(LivingEntity body) {
        PlayerFacingComponent dials = PlayerFacing.of(body);
        if (dials == null) {
            leash = PlayerFacingComponent.LEASH;
            blockingLeash = PlayerFacingComponent.BLOCKING_LEASH;
            backOn = PlayerFacingComponent.BACK_ON;
            backOff = PlayerFacingComponent.BACK_OFF;
            stepsOn = PlayerFacingComponent.STEPS;
            stepStart = PlayerFacingComponent.STEP_START;
            stepStartUsing = PlayerFacingComponent.STEP_START_USING;
            stepLimit = PlayerFacingComponent.STEP_LIMIT;
            headYawLimit = PlayerFacingComponent.HEAD_YAW_LIMIT;
        } else {
            leash = dials.leash();
            blockingLeash = dials.blockingLeash();
            backOn = dials.backOn();
            backOff = dials.backOff();
            stepsOn = dials.steps();
            stepStart = dials.stepStart();
            stepStartUsing = dials.stepStartUsing();
            stepLimit = dials.stepLimit();
            headYawLimit = dials.headYawLimit();
        }
    }

    /** Starts over from vanilla's angle, with the back turned to the move if vanilla's is. */
    private void takeVanillas(LivingEntity body) {
        endTurn();
        facing = body.yBodyRot;
        facingO = body.yBodyRotO;
        seenBody = body.yBodyRot;
        facingTick = body.tickCount;
        Vector3f move = moved(body);
        double dx = move.x;
        double dz = move.z;
        back = dx * dx + dz * dz > 0.0025f && Math.abs(Mth.wrapDegrees(body.yBodyRot - travel(dx, dz))) > 90f;
    }

    /** The yaw of a move, as vanilla measures it. */
    private static float travel(double dx, double dz) {
        return (float) Mth.atan2(dz, dx) * Mth.RAD_TO_DEG - 90f;
    }

    /**
     * Where {@link #facing} is turning the body to for the move {@code (vx, vz)}: toward it, or its back to it, as near
     * the view as the body may face. While the body turns with the move the legs' {@link #DIRECTION} is measured from
     * here: turning from one side to the other, the move goes round in a tick and the body in four, and measured from
     * the body the legs would step back through the clips in between (doc 71 §16).
     */
    private float aim(LivingEntity body, float vx, float vz) {
        float view = tickView(body);
        if (body.attackAnim > 0f) {
            return view;
        }
        float travel = travel(vx, vz);
        float off = Math.abs(Mth.wrapDegrees(travel - view));
        boolean turned = back ? off > backOff : off > backOn;
        float limit = headReach(body);
        return view + Mth.clamp(Mth.wrapDegrees((turned ? travel - 180f : travel) - view), -limit, limit);
    }

    /**
     * The view vanilla turned the body by in the last tick. The local player's view has moved with the mouse since
     * ({@code Entity.turn}, every frame), but its head angle was set to the view in the tick
     * ({@code Player.serverAiStep}); anyone else's view only moves in the tick.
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
        Vector3f move = moved(body);
        double dx = move.x;
        double dz = move.z;
        boolean moving = dx * dx + dz * dz > 0.0025f;
        float view = tickView(body);
        float travel = moving ? travel(dx, dz) : 0f;
        float off = Math.abs(Mth.wrapDegrees(travel - view));
        if (check) {
            float vanillas = turned(body, body.yBodyRotO, moving, travel, off > 95f, view, vanillasReach(body));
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
            back = back ? off > backOff : off > backOn;
        }
        float limit = headReach(body);
        for (int i = 0; i < ticks; i++) {
            facingO = facing;
            facing = turned(body, facing, moving, travel, back, view, limit);
        }
    }

    /**
     * One tick of vanilla's body turn from {@code from} ({@code LivingEntity.tick} and {@code tickHeadTurn}): 30% of
     * the way to the move, or to its back when {@code backToIt}, or to the view during a swing; then no further from
     * the view than {@code limit}.
     */
    private static float turned(
            LivingEntity body, float from, boolean moving, float travel, boolean backToIt, float view, float limit) {
        float target = from;
        if (moving) {
            target = backToIt ? travel - 180f : travel;
        }
        if (body.attackAnim > 0f) {
            target = view;
        }
        float to = from + Mth.wrapDegrees(target - from) * 0.3f;
        float fromView = Mth.wrapDegrees(view - to);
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

        // the whole upper body first: when it has something to do, the arms are its
        UpperAction whole = null;
        float charge = 1f;
        if (use == ItemUseAnimation.BOW) {
            whole = useArm == HumanoidArm.RIGHT ? UpperAction.BOW_AIM_RIGHT : UpperAction.BOW_AIM_LEFT;
        } else if (use == ItemUseAnimation.CROSSBOW) {
            whole = useArm == HumanoidArm.RIGHT ? UpperAction.CROSSBOW_CHARGE_RIGHT : UpperAction.CROSSBOW_CHARGE_LEFT;
            // the 1.7 s clip follows the charge, as vanilla's arms do (AnimationUtils.animateCrossbowCharge), not the
            // use, which lasts 3 ticks longer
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
        }
        if (whole != null) {
            upperPose = whole.ordinal();
        }
        upperNow = approach(upperNow, whole != null ? 1f : 0f, dt);
        // the shot too: its bow is still up where the arrow went
        boolean aiming = whole != null
                && switch (whole) {
                    case BOW_AIM_RIGHT,
                            BOW_AIM_LEFT,
                            BOW_SHOOT_RIGHT,
                            BOW_SHOOT_LEFT,
                            CROSSBOW_HOLD_RIGHT,
                            CROSSBOW_HOLD_LEFT -> true;
                    default -> false;
                };
        aimingNow = approach(aimingNow, aiming ? 1f : 0f, dt);
        put(instance, upper, upperPose);
        put(instance, upperWeight, upperNow);
        put(instance, aimPitch, Mth.clamp(Mth.lerp(pt, body.xRotO, body.getXRot()), -60f, 60f));
        put(instance, actionRate, whole != null && charge != 1f ? charge : 1f);

        arm(rightTarget, instance, body, HumanoidArm.RIGHT, whole != null, use, useArm, swinging, swingArm);
        arm(leftTarget, instance, body, HumanoidArm.LEFT, whole != null, use, useArm, swinging, swingArm);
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

    private void arm(
            float[] out,
            AnimGraphInstance instance,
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
        } else if (instance.linkedImplementation(
                        body.getMainArm() == arm ? PlayerAnimLayers.MAIN_HAND_HOLD : PlayerAnimLayers.OFF_HAND_HOLD)
                != null) {
            // a grip an overlay draws is held whatever vanilla's hand has in it (PlayerAnimLayers#MAIN_HAND_HOLD)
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
     * Vanilla's head: turned from the body by the head's yaw and tipped by the view's pitch, limited as vanilla limits
     * them. Lying states leave the head to their clip.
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
        float headYaw = Mth.clamp(Mth.wrapDegrees(headRot - bodyRot), -headYawLimit, headYawLimit);
        float headPitch = Mth.clamp(Mth.lerp(pt, body.xRotO, body.getXRot()), -90f, 90f);
        headNow = approach(headNow, lying ? 0f : 1f, dt);
        // prefab space faces -Z with +X to the character's right: looking down tips the top of the head forward,
        // a negative turn about +X; turning right is a negative turn about +Y. Two variables, applied pitch first and
        // the yaw over it, because one Modify Bone turns about the body's axes and would roll a head turned aside.
        put(instance, headPitchSlot, -headPitch, 0f, 0f);
        // an aim's trunk takes the yaw at full weight, so the head's weight is in its share; a blueprint without the
        // variable keeps it all on the head
        float aimed = aimYaw < 0 ? 0f : aimingNow * headNow;
        put(instance, aimYaw, 0f, -headYaw * aimed / 2f, 0f);
        put(instance, headYawSlot, 0f, -headYaw * (1f - aimed), 0f);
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
     * and the crouch after them). The game draws the item where that arm would hold it, so the upper arm is set to it
     * against the body rather than posed under the chest, which a crouch leans and a walk sways (doc 71 §19.2).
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
     * Vanilla's elytra bank: the signed angle from where the player looks to where they fly, both flat. The flight is
     * the move over the last tick eased from the tick before's, as vanilla eases its velocity
     * ({@code getDeltaMovementLerped}), which only the player's own client has right: a move held for the tick against
     * a view turned every frame would shake the bank twenty times a second (doc 71 §20.7).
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
     * The cape's place off a chestplate, and the elytra's wings as {@code ElytraModel} spreads them, as turns of their
     * bones against the chest. Of vanilla's {@code CapeLayer} only where the cape hangs from is taken, and that it
     * hangs clear of the armour ({@link #clearOfArmour}): its swing is the cloth's.
     *
     * <p>Vanilla's angles are against its model, ours against the chest, which leans already in a crouch: the crouch's
     * lean comes off, outside the wings' whole turn (a wing droops about its own hinge before it spreads). A wing's
     * fall is read from the move over the last tick, as every speed here is.
     */
    private void back(AnimGraphInstance instance, LivingEntity body, float dt, float vx, float vy, float vz) {
        boolean crouching = body.isCrouching();
        // off a chestplate as vanilla moves it (PlayerModel.setupAnim's cloak.y and z): up and back, in blocks; the
        // cape's top row is held to that bone, so its cloth hangs clear of the chestplate as vanilla's cape does
        boolean chestplate = !body.getItemBySlot(EquipmentSlot.CHEST).isEmpty();
        float pixel = PlayerPrefab.HEIGHT / 32f;
        put(instance, capeOffset, 0f, chestplate ? 0.85f * pixel : 0f, chestplate ? -CHESTPLATE_CLEARANCE * pixel : 0f);
        boolean leggings = !body.getItemBySlot(EquipmentSlot.LEGS).isEmpty();
        clearOfArmour(instance, chestplate ? CHESTPLATE_CLEARANCE * pixel : leggings ? LEGGINGS_CLEARANCE * pixel : 0f);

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

    /**
     * Pixels the body's cloths keep further off it while armour is worn over it: vanilla's chestplate is drawn a pixel
     * out from the body and its leggings half a pixel ({@code HumanoidArmorModel}'s outer and inner layers), and its
     * cape is moved back a pixel and a tenth off a chestplate. A cloth kept only off the body lies in the armour, its
     * face on the armour's.
     */
    static final float CHESTPLATE_CLEARANCE = 1.1f;

    static final float LEGGINGS_CLEARANCE = 0.6f;

    /** The cloths on this body, found again when its tree changes shape: each kept off the armour it wears */
    private final List<SkinnedMeshRendererComponent> cloths = new ArrayList<>();

    @Nullable
    private ESObject clothsOf;

    private int clothsEpoch;
    /** Blocks the cloths' collision thickness was last grown by */
    private float clothsGrown;
    /** Some cloth was not built yet when last grown, and is grown again once it is */
    private boolean clothsPending;

    /**
     * Keeps each cloth on the body {@code grow} blocks further off the body's shapes than its own collision thickness,
     * through its renderer's interactor; back to its own once the armour is off. Only when that changes, a cloth is put
     * on, or the tree changes shape.
     */
    private void clearOfArmour(AnimGraphInstance instance, float grow) {
        ESObject root = instance.host() instanceof ESObject owner ? owner.root() : null;
        if (root == null) {
            return;
        }
        boolean refound = root != clothsOf || root.structureEpoch() != clothsEpoch;
        if (refound) {
            clothsOf = root;
            clothsEpoch = root.structureEpoch();
            cloths.clear();
            root.getComponentsInChildren(SkinnedMeshRendererComponent.class, cloths);
            cloths.removeIf(renderer -> renderer.clothRef().isEmpty() && renderer.wornCloth() == null);
        }
        if (grow == clothsGrown && !clothsPending && !(refound && grow != 0f)) {
            return;
        }
        boolean pending = false;
        for (int i = 0; i < cloths.size(); i++) {
            SkinnedMeshRendererComponent renderer = cloths.get(i);
            ClothInstance cloth = renderer.clothInstance();
            ClothBuild built = cloth == null ? null : cloth.build();
            if (built == null) {
                pending = true;
                continue;
            }
            ClothConfig own = built.asset().config;
            renderer.clothInteractor().setCollision(own.collisionThickness + grow, own.friction, own.useCcd);
        }
        clothsGrown = grow;
        clothsPending = pending;
    }

    /** A turn as the angles a Modify Bone takes (about X, then Y, then Z), degrees. */
    private void putAngles(AnimGraphInstance instance, int slot, Quaternionf turn) {
        turn.getEulerAnglesXYZ(armAngles);
        put(instance, slot, armAngles.x * Mth.RAD_TO_DEG, armAngles.y * Mth.RAD_TO_DEG, armAngles.z * Mth.RAD_TO_DEG);
    }
}
