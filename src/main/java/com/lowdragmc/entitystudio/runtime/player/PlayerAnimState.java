package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.runtime.entity.ItemArmPose;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseAnimation;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseLibrary;
import com.lowdragmc.entitystudio.runtime.player.PlayerBlueprint.ArmAction;
import com.lowdragmc.entitystudio.runtime.player.PlayerBlueprint.BaseState;
import com.lowdragmc.entitystudio.runtime.player.PlayerBlueprint.UpperAction;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's Event Graph: reads the vanilla entity the blueprint is on and writes what the pose graph plays
 * ({@link PlayerBlueprint}). Nothing here moves the player; vanilla does, and this watches.
 *
 * <p>Everything is read from state vanilla already sends every client (pose, shared flags, position, the hurt timer,
 * the item in use, the swing), so a player seen from another machine plays what the player sees. Speed comes from the
 * change of position over the last tick rather than the velocity, which vanilla does not send for players. The one
 * thing not sent is creative flight, which for other players is read from how they move ({@link #flying}).
 *
 * <p>One per animated player: it keeps the few things that need memory (how long it has been in the air, a landing,
 * a shot just released, the smoothed head).
 */
final class PlayerAnimState implements EventGraphRunner {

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
    /** How far vanilla lets the head turn from the body, degrees. */
    private static final float HEAD_YAW_LIMIT = 75f;

    private static final float SHOOT_TIME = 0.45f;
    private static final float THROW_TIME = 0.6f;
    private static final float CAST_TIME = 0.9f;
    private static final float HURT_TIME = 0.35f;

    private int base = -1;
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

    private boolean wasGrounded = true;
    private float airTime;
    private float jumpTimer;
    private float landTimer;
    private float lastDirection;
    private float hovering;
    private boolean seenFlying;

    private float rightNow;
    private float leftNow;
    private float upperNow;
    private int rightPose;
    private int leftPose;
    private int upperPose;
    private float headYaw;
    private float headPitch;
    private float headNow = 1f;
    private float tip;
    private float bankNow;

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

    @Override
    public void run(AnimGraphInstance instance, float dt) {
        LivingEntity body = host(instance);
        if (body == null) {
            return;
        }
        if (base < 0) {
            resolve(instance);
        }
        dt = Math.max(0f, Math.min(dt, 0.25f));

        float vx = (float) (body.getX() - body.xo) * TICKS_PER_SECOND;
        float vy = (float) (body.getY() - body.yo) * TICKS_PER_SECOND;
        float vz = (float) (body.getZ() - body.zo) * TICKS_PER_SECOND;
        float horizontal = Mth.sqrt(vx * vx + vz * vz);
        float facing = body.yBodyRot * Mth.DEG_TO_RAD;
        float forward = -Mth.sin(facing) * vx + Mth.cos(facing) * vz;
        float rightward = -Mth.cos(facing) * vx - Mth.sin(facing) * vz;
        if (horizontal > 0.1f) {
            lastDirection = (float) Math.toDegrees(Math.atan2(rightward, forward));
        }

        BaseState state = baseState(body, dt, vy, horizontal);
        instance.setParamRaw(base, state.ordinal());
        instance.setParamRaw(speed, horizontal);
        instance.setParamRaw(direction, lastDirection);
        instance.setParamRaw(rate, rate(state, horizontal, vy));

        hands(instance, body, dt);
        head(instance, body, state, dt);
        tilt(instance, body, state, dt, vx, vz);
    }

    @Nullable
    private static LivingEntity host(AnimGraphInstance instance) {
        Entity entity = instance.host() instanceof ESObject owner ? owner.hostEntity() : null;
        return entity instanceof LivingEntity living ? living : null;
    }

    private void resolve(AnimGraphInstance instance) {
        base = instance.paramIndex(PlayerBlueprint.BASE);
        speed = instance.paramIndex(PlayerBlueprint.SPEED);
        direction = instance.paramIndex(PlayerBlueprint.DIRECTION);
        rate = instance.paramIndex(PlayerBlueprint.RATE);
        right = instance.paramIndex(PlayerBlueprint.RIGHT);
        rightWeight = instance.paramIndex(PlayerBlueprint.RIGHT_WEIGHT);
        left = instance.paramIndex(PlayerBlueprint.LEFT);
        leftWeight = instance.paramIndex(PlayerBlueprint.LEFT_WEIGHT);
        upper = instance.paramIndex(PlayerBlueprint.UPPER);
        upperWeight = instance.paramIndex(PlayerBlueprint.UPPER_WEIGHT);
        aimPitch = instance.paramIndex(PlayerBlueprint.AIM_PITCH);
        actionRate = instance.paramIndex(PlayerBlueprint.ACTION_RATE);
        headPitchSlot = instance.paramIndex(PlayerBlueprint.HEAD_PITCH);
        headYawSlot = instance.paramIndex(PlayerBlueprint.HEAD_YAW);
        bodyTilt = instance.paramIndex(PlayerBlueprint.BODY_TILT);
        headWeight = instance.paramIndex(PlayerBlueprint.HEAD_WEIGHT);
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
        return body.isCrouching() ? BaseState.SNEAK : BaseState.LOCOMOTION;
    }

    private static boolean rowing(LivingEntity body) {
        return body.getVehicle() instanceof Boat boat
                && boat.getControllingPassenger() == body
                && (boat.getPaddleState(0) || boat.getPaddleState(1));
    }

    /**
     * How fast the state's clip plays. The library's strides are a person's, short for how fast a Minecraft player
     * moves, so feet would slide at any rate that keeps the legs believable; these keep the legs' cadence close to
     * vanilla's own model at each speed (a step every 0.55 s at a walk), which is what a player is used to seeing.
     */
    private static float rate(BaseState state, float horizontal, float vy) {
        return switch (state) {
            case LOCOMOTION -> locomotionRate(horizontal);
            case SNEAK ->
                horizontal < 0.2f ? 1f : 1.1f * Mth.clamp(horizontal / PlayerBlendSpaces.SNEAK_SPEED, 0.6f, 1.5f);
            case CRAWL ->
                horizontal < 0.2f ? 1f : 1.2f * Mth.clamp(horizontal / PlayerBlendSpaces.CRAWL_SPEED, 0.6f, 1.6f);
            case SWIM -> Mth.clamp(horizontal / 3f, 0.6f, 1.8f);
            case CLIMB_UP -> Mth.clamp(vy / CLIMB_UP_SPEED, 0.5f, 1.6f);
            case CLIMB_DOWN -> Mth.clamp(-vy / CLIMB_DOWN_SPEED, 0.5f, 1.6f);
            default -> 1f;
        };
    }

    /** Piecewise in speed: 1 standing, 0.95 at a stroll, 1.7 at a walk, 1.45 sprinting (whose stride is longer). */
    static float locomotionRate(float speed) {
        if (speed <= PlayerBlendSpaces.STROLL) {
            return Mth.lerp(speed / PlayerBlendSpaces.STROLL, 1f, 0.95f);
        }
        if (speed <= PlayerBlendSpaces.WALK) {
            return Mth.lerp(
                    (speed - PlayerBlendSpaces.STROLL) / (PlayerBlendSpaces.WALK - PlayerBlendSpaces.STROLL),
                    0.95f,
                    1.7f);
        }
        float t = Math.min(1f, (speed - PlayerBlendSpaces.WALK) / (PlayerBlendSpaces.SPRINT - PlayerBlendSpaces.WALK));
        return Mth.lerp(t, 1.7f, 1.45f);
    }

    // ---- the hands ----

    private void hands(AnimGraphInstance instance, LivingEntity body, float dt) {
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
            int total = body.getUseItem().getUseDuration(body);
            // the clip is 1.7 s; a crossbow charges in 1.25 s (Quick Charge shortens it)
            charge = total > 0 ? Mth.clamp(1.7f / (Math.min(total, 25) / TICKS_PER_SECOND), 0.5f, 4f) : 1f;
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
        instance.setParamRaw(upper, upperPose);
        instance.setParamRaw(upperWeight, upperNow);
        instance.setParamRaw(aimPitch, Mth.clamp(body.getXRot(), -60f, 60f));
        instance.setParamRaw(actionRate, whole != null && charge != 1f ? charge : 1f);

        float[] rightTarget = arm(body, HumanoidArm.RIGHT, whole != null, use, useArm, swinging, swingArm);
        float[] leftTarget = arm(body, HumanoidArm.LEFT, whole != null, use, useArm, swinging, swingArm);
        if (rightTarget[1] > 0f) {
            rightPose = (int) rightTarget[0];
        }
        if (leftTarget[1] > 0f) {
            leftPose = (int) leftTarget[0];
        }
        // a swing is on from its first frame, as vanilla's is; anything else fades
        rightNow = snaps(rightTarget) ? rightTarget[1] : approach(rightNow, rightTarget[1], dt);
        leftNow = snaps(leftTarget) ? leftTarget[1] : approach(leftNow, leftTarget[1], dt);
        instance.setParamRaw(right, rightPose);
        instance.setParamRaw(rightWeight, rightNow);
        instance.setParamRaw(left, leftPose);
        instance.setParamRaw(leftWeight, leftNow);
    }

    /** {action ordinal, weight} for one arm. */
    private float[] arm(
            LivingEntity body,
            HumanoidArm arm,
            boolean upperBusy,
            ItemUseAnimation use,
            HumanoidArm useArm,
            boolean swinging,
            HumanoidArm swingArm) {
        if (upperBusy) {
            return new float[] {0, 0f};
        }
        if (castTimer > 0f && castArm == arm) {
            return new float[] {castAction.ordinal(), 1f};
        }
        if (swinging && swingArm == arm) {
            return new float[] {ArmAction.SWING.ordinal(), 1f};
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
                return new float[] {action.ordinal(), 1f};
            }
        }
        if (body instanceof Player player && player.fishing != null && holdsRod(body, arm)) {
            return new float[] {ArmAction.FISHING.ordinal(), 1f};
        }
        // vanilla's "holding something" pose halves the arm's swing and brings it forward a little: half of the
        // held pose over the walking arm is the same
        return ItemUseLibrary.getArmPose(body, arm) == ItemArmPose.EMPTY
                ? new float[] {ArmAction.HOLD.ordinal(), 0f}
                : new float[] {ArmAction.HOLD.ordinal(), 0.5f};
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
    private void head(AnimGraphInstance instance, LivingEntity body, BaseState state, float dt) {
        boolean lying =
                switch (state) {
                    case SWIM, CRAWL, GLIDE, RIPTIDE, SLEEP, DEATH, DEATH_FORWARD -> true;
                    default -> false;
                };
        // between ticks as vanilla's renderer reads them, so the head turns as smoothly as the camera does
        float pt = FrameTime.partialTicks();
        float headRot = Mth.rotLerp(pt, body.yHeadRotO, body.yHeadRot);
        float bodyRot = Mth.rotLerp(pt, body.yBodyRotO, body.yBodyRot);
        headYaw = Mth.clamp(Mth.wrapDegrees(headRot - bodyRot), -HEAD_YAW_LIMIT, HEAD_YAW_LIMIT);
        headPitch = Mth.clamp(Mth.lerp(pt, body.xRotO, body.getXRot()), -90f, 90f);
        headNow = approach(headNow, lying ? 0f : 1f, dt);
        // prefab space faces -Z with +X to the character's right: looking down tips the top of the head forward,
        // a negative turn about +X; turning right is a negative turn about +Y
        instance.setParamRaw(headPitchSlot, -headPitch);
        instance.setParamRaw(headPitchSlot + 1, 0f);
        instance.setParamRaw(headPitchSlot + 2, 0f);
        instance.setParamRaw(headYawSlot, 0f);
        instance.setParamRaw(headYawSlot + 1, -headYaw);
        instance.setParamRaw(headYawSlot + 2, 0f);
        instance.setParamRaw(headWeight, headNow);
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
                bankTarget = bank(body, pt, vx, vz);
            }
            default -> {}
        }
        // eased toward, so a state that tips starts level and one that does not lies back down level
        float step = dt / LAYER_FADE * 90f;
        tip = tip + Mth.clamp(tipTarget - tip, -step, step);
        bankNow = state == BaseState.GLIDE ? bankTarget : bankNow + Mth.clamp(-bankNow, -step, step);
        // the same sense as the head's pitch (looking down tips the body nose down, a negative turn about +X); the
        // bank is vanilla's turn about the body's length, which lies along -Z
        instance.setParamRaw(bodyTilt, -tip);
        instance.setParamRaw(bodyTilt + 1, 0f);
        instance.setParamRaw(bodyTilt + 2, -bankNow);
    }

    /**
     * Vanilla's elytra bank: the angle from where the player looks to where they fly, both flat, signed by the turn. The
     * flight is the body's move since the last tick: vanilla reads the velocity, which only the player's own client has
     * right.
     */
    private static float bank(LivingEntity body, float pt, float vx, float vz) {
        Vec3 view = body.getViewVector(pt);
        double flightSq = vx * vx + vz * vz;
        double viewSq = view.horizontalDistanceSqr();
        if (flightSq <= 1e-6 || viewSq <= 1e-6) {
            return 0f;
        }
        double cos = Mth.clamp((vx * view.x + vz * view.z) / Math.sqrt(flightSq * viewSq), -1.0, 1.0);
        double side = vx * view.z - vz * view.x;
        return (float) Math.toDegrees(Math.signum(side) * Math.acos(cos));
    }
}
