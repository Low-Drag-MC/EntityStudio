package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.MovementForNavigation;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavCapability;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilitySet;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Moves a body along the path it follows — Unreal's {@code UNavMoverComponent}, the bridge between path following and
 * the mover, with the gaps Unreal leaves in it filled (doc 50 §5.4 8, §5.5 deviation 6).
 *
 * <p>An input producer: the mover asks it, inside its own tick and before it moves, and this is where the body's
 * {@code path_following} takes its tick — so the request it writes is for where the body is now and what it does this
 * very tick. Per kind of move (§5.5): a world velocity to the point walked to, the jump pressed at a take-off and held
 * up a ladder, crouched to let go of the top of a scaffold. It faces the way it is going; it looks at what the
 * {@code ai_controller} focuses on — and how far the one may stray from the other is the turn generator's leash.
 *
 * <p>What Unreal's leaves out, and this does:
 * <ul>
 *   <li>Nothing is judged while the body falls ({@code CanStopPathFollowing}, Unreal's is always true here).</li>
 *   <li>Full speed is the current mode's, walking or swimming or climbing (Unreal's has one).</li>
 *   <li>{@link #stopMovementImmediately()} ends the path as well as the motion (Unreal's leaves the path running).</li>
 *   <li>It jumps and climbs, by the path's kinds of move (neither of Unreal's two does).</li>
 * </ul>
 *
 * <p>What the body can do as navigation sees it is set here — Unreal's nav agent's movement capabilities: doors and
 * gates, swimming, climbing, walking underwater, flying, and whatever an add-on registers. Its size and step are its
 * body's, its speeds and jump what its mover says ({@link NavAgents}) unless set here, the deepest drop its safe fall's
 * unless set here. Defaults as vanilla's ground navigation: passes open doors, opens none.
 *
 * <p>Intent only, as Unreal's: a velocity and two presses into the mover's input, its state read off its tags.
 * Which mode the body is in is its mover's business — a body that flies is put in flight by its mover (its starting
 * mode, or a mode queued), never by this (doc 59 §9.4).
 *
 * <p>From a script (doc 50 §5.11), Unreal's nav movement interface: Request Direct Move / Path Move, the speed and state
 * path following reads, Stop Active Movement, Stop Movement Keep Pathing; and what it can do, set and asked.
 */
@ScriptClass(category = "es_ai/es_nav_movement")
public class NavMoverComponent extends InputProducerComponent {

    public static final String TYPE = "nav_mover";

    /**
     * A requested velocity under this, squared, is none — Unreal's {@code UE_KINDA_SMALL_NUMBER} on a squared speed in
     * cm/s: 0.01 cm/s, in blocks a second, squared.
     */
    private static final float KINDA_SMALL_SPEED_SQ = 1.0E-8f;
    /** Unreal's {@code GetSafeNormal} tolerance, {@code UE_SMALL_NUMBER}: shorter than this, squared, has no way. */
    private static final float SAFE_NORMAL_SQ = 1.0E-8f;

    /** What it can do — a checkbox per registered capability; vanilla's ground navigation passes doors, opens none. */
    @Configurable(name = "es.nav_mover.capabilities", tips = "es.nav_mover.capabilities.tips")
    private NavCapabilitySet capabilities =
            NavCapabilitySet.of(NavCapabilities.PASS_DOORS, NavCapabilities.SWIM, NavCapabilities.CLIMB);

    /** The deepest drop it takes, blocks; negative for what the body's own safe fall says. */
    @Configurable(name = "es.nav_mover.max_drop_height", tips = "es.nav_mover.max_drop_height.tips")
    @ConfigNumber(
            range = {-1f, 64f},
            wheel = 1f)
    @ScriptProperty(getter = "maxDropHeight", setter = "setMaxDropHeight")
    private float maxDropHeight = -1f;

    // how it moves as paths are planned — what a way costs, not how fast the body goes, which is its mover's own.
    // Negative for what its mover says (MovementComponent.movementForNavigation)

    /** How fast paths are planned as it walks, blocks a second; negative for what its mover says. */
    @Configurable(name = "es.nav_mover.planned_walk_speed", tips = "es.nav_mover.planned_walk_speed.tips")
    @ConfigNumber(
            range = {-1f, 64f},
            wheel = 0.1f)
    @ScriptProperty(getter = "plannedWalkSpeed", setter = "setPlannedWalkSpeed")
    private float plannedWalkSpeed = -1f;

    /** How high paths are planned as it jumps, blocks; negative for what its mover says. */
    @Configurable(name = "es.nav_mover.planned_jump_height", tips = "es.nav_mover.planned_jump_height.tips")
    @ConfigNumber(
            range = {-1f, 16f},
            wheel = 0.1f)
    @ScriptProperty(getter = "plannedJumpHeight", setter = "setPlannedJumpHeight")
    private float plannedJumpHeight = -1f;

    /** How fast paths are planned as it swims, blocks a second; negative for what its mover says. */
    @Configurable(name = "es.nav_mover.planned_swim_speed", tips = "es.nav_mover.planned_swim_speed.tips")
    @ConfigNumber(
            range = {-1f, 64f},
            wheel = 0.1f)
    @ScriptProperty(getter = "plannedSwimSpeed", setter = "setPlannedSwimSpeed")
    private float plannedSwimSpeed = -1f;

    /** How fast paths are planned as it climbs a ladder, blocks a second; negative for what its mover says. */
    @Configurable(name = "es.nav_mover.planned_climb_up_speed", tips = "es.nav_mover.planned_climb_up_speed.tips")
    @ConfigNumber(
            range = {-1f, 64f},
            wheel = 0.1f)
    @ScriptProperty(getter = "plannedClimbUpSpeed", setter = "setPlannedClimbUpSpeed")
    private float plannedClimbUpSpeed = -1f;

    /** How fast paths are planned as it climbs down a ladder, blocks a second; negative for what its mover says. */
    @Configurable(name = "es.nav_mover.planned_climb_down_speed", tips = "es.nav_mover.planned_climb_down_speed.tips")
    @ConfigNumber(
            range = {-1f, 64f},
            wheel = 0.1f)
    @ScriptProperty(getter = "plannedClimbDownSpeed", setter = "setPlannedClimbDownSpeed")
    private float plannedClimbDownSpeed = -1f;

    /** How fast paths are planned as it flies, blocks a second; negative for what its mover says. */
    @Configurable(name = "es.nav_mover.planned_fly_speed", tips = "es.nav_mover.planned_fly_speed.tips")
    @ConfigNumber(
            range = {-1f, 64f},
            wheel = 0.1f)
    @ScriptProperty(getter = "plannedFlySpeed", setter = "setPlannedFlySpeed")
    private float plannedFlySpeed = -1f;

    private final PathFollower.Body body = new PathFollower.Body();
    /** It asked the mover for something last tick — a move, a look: when it stops asking, it says so once. */
    private boolean held;
    /** A velocity a script asked for this tick, over what path following asks — or none. */
    @Nullable
    private Vector3f requested;
    /**
     * A way a script pushed the body this tick, a unit vector — taken when nothing asks for a velocity, as Unreal's
     * Mover takes its move intent only when no velocity was asked for ("Favor velocity input" in
     * {@code AMoverExamplesCharacter::OnProduceInput}).
     */
    @Nullable
    private Vector3f requestedIntent;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- what the body can do ----

    /** The capabilities set here, as {@link NavAgent#capabilities} bits. */
    public int capabilities() {
        return capabilities.bits();
    }

    public boolean hasCapability(NavCapability capability) {
        return capabilities.has(capability);
    }

    public void setCapability(NavCapability capability, boolean can) {
        capabilities.set(capability, can);
    }

    /**
     * Whether it can do {@code capability} — open doors, swim, an add-on's — as navigation plans for it; no for one
     * nobody registered.
     *
     * @param capability which
     */
    @ScriptCallable(
            name = "hasCapability",
            pure = true,
            keywords = {"can", "ability"})
    public boolean hasCapability(@ScriptPin(kind = "nav_capability") String capability) {
        NavCapability known = NavCapabilities.byId(capability);
        return known != null && hasCapability(known);
    }

    /**
     * Lets it do {@code capability}, or not — taken up by the next path it finds. One nobody registered is left alone.
     *
     * @param capability which
     * @param can        whether it can
     */
    @ScriptCallable(
            name = "setCapability",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"can", "ability"})
    public void setCapability(@ScriptPin(kind = "nav_capability") String capability, boolean can) {
        NavCapability known = NavCapabilities.byId(capability);
        if (known != null) {
            setCapability(known, can);
        }
    }

    public float maxDropHeight() {
        return maxDropHeight;
    }

    public void setMaxDropHeight(float maxDropHeight) {
        this.maxDropHeight = maxDropHeight;
    }

    public float plannedWalkSpeed() {
        return plannedWalkSpeed;
    }

    public void setPlannedWalkSpeed(float speed) {
        this.plannedWalkSpeed = speed;
    }

    public float plannedJumpHeight() {
        return plannedJumpHeight;
    }

    public void setPlannedJumpHeight(float height) {
        this.plannedJumpHeight = height;
    }

    public float plannedSwimSpeed() {
        return plannedSwimSpeed;
    }

    public void setPlannedSwimSpeed(float speed) {
        this.plannedSwimSpeed = speed;
    }

    public float plannedClimbUpSpeed() {
        return plannedClimbUpSpeed;
    }

    public void setPlannedClimbUpSpeed(float speed) {
        this.plannedClimbUpSpeed = speed;
    }

    public float plannedClimbDownSpeed() {
        return plannedClimbDownSpeed;
    }

    public void setPlannedClimbDownSpeed(float speed) {
        this.plannedClimbDownSpeed = speed;
    }

    public float plannedFlySpeed() {
        return plannedFlySpeed;
    }

    public void setPlannedFlySpeed(float speed) {
        this.plannedFlySpeed = speed;
    }

    /**
     * The agent this body is, now: its size and step from its body, its speeds and jump as its mover says
     * ({@link NavAgents#of}) or as set here, what it can do as set here. Null without a mover. Server thread.
     */
    @Nullable
    public NavAgent agent() {
        Entity host = hostEntity();
        if (host == null) {
            return null;
        }
        NavAgent agent = NavAgents.of(host, movingNow(capabilities()), said -> planned(host, said));
        if (agent != null && maxDropHeight >= 0f) {
            agent = agent.withReach(agent.step16(), agent.jump16(), (int) Math.floor(maxDropHeight * 16f + 1.0E-3f));
        }
        if (agent != null
                && agent.dives()
                && level() instanceof ServerLevel server
                && !NavigationSystem.of(server).hasRoom(agent, host.position())) {
            // swimming where there is no room to dive — water shallower than it is tall: it swims as it walks there
            agent = agent.without(NavCapabilities.DIVE);
        }
        return agent;
    }

    /**
     * {@code bits} as the body moves now (doc 59 §11): flying only while its mover flies, diving only while it swims —
     * a body that can fly walking about finds its ways on the ground, as Unreal's navigation goes by the body as it is.
     * When it takes off or lands is its game's to say, never this.
     */
    private int movingNow(int bits) {
        if (!moverHas(MoverTags.IS_FLYING)) {
            bits &= ~NavCapabilities.bits(NavCapabilities.FLY);
        }
        if (!moverHas(MoverTags.IS_SWIMMING)) {
            bits &= ~NavCapabilities.bits(NavCapabilities.DIVE);
        }
        return bits;
    }

    /**
     * What its mover says, with what is set here over it. A capability ticked here that its mover says it has no speed
     * for is still planned for — what the body can do is set here, as Unreal's — at its walking speed, and said once.
     */
    private MovementForNavigation planned(Entity host, MovementForNavigation said) {
        MovementForNavigation planned = new MovementForNavigation(
                plannedWalkSpeed >= 0f ? plannedWalkSpeed : said.walkSpeed(),
                plannedJumpHeight >= 0f ? plannedJumpHeight : said.jumpHeight(),
                plannedSwimSpeed >= 0f ? plannedSwimSpeed : said.swimSpeed(),
                said.climbOutHeight(),
                plannedClimbUpSpeed >= 0f ? plannedClimbUpSpeed : said.climbUpSpeed(),
                plannedClimbDownSpeed >= 0f ? plannedClimbDownSpeed : said.climbDownSpeed(),
                plannedFlySpeed >= 0f ? plannedFlySpeed : said.flySpeed());
        warnUnsaid(host, NavCapabilities.SWIM, planned.swimSpeed());
        warnUnsaid(host, NavCapabilities.DIVE, planned.swimSpeed());
        warnUnsaid(host, NavCapabilities.CLIMB, planned.climbUpSpeed());
        warnUnsaid(host, NavCapabilities.FLY, planned.flySpeed());
        return planned;
    }

    private void warnUnsaid(Entity host, NavCapability capability, float speed) {
        if (speed <= 0f && capabilities.has(capability)) {
            String type = host.getType().getDescriptionId();
            WarnOnce.warn(
                    "nav_mover.unsaid." + type + "." + capability.id(),
                    "{}'s nav mover can {}, but its "
                            + "mover gives no speed for it: planned at its walking speed — set the speed on the nav mover, or "
                            + "untick it",
                    type,
                    capability.id());
        }
    }

    /** Whether path following may judge the body now — Unreal's {@code CanStopPathFollowing}: not while it falls. */
    public boolean canStopPathFollowing() {
        MovementComponent mover = mover();
        return mover == null || !mover.hasGameplayTag(MoverTags.IS_FALLING, true);
    }

    /**
     * Stops the body, and the move it was making — Unreal's {@code StopActiveMovement} with
     * {@code bStopMovementAbortPaths}: the path ends {@code ABORTED | MOVEMENT_STOP}. Unreal's Mover leaves the path
     * running, and the body starts walking again the next tick.
     */
    public void stopMovementImmediately() {
        PathFollowingComponent following = pathFollowing();
        if (following != null) {
            following.abortMove(PathFollowingResult.MOVEMENT_STOP, PathFollower.ANY_REQUEST);
        }
        stopMovementKeepPathing();
    }

    /**
     * Stops the body, and the move it was making: the move ends Aborted.
     *
     * @implNote Unreal's {@code Stop Active Movement}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"stop", "halt"})
    public void stopActiveMovement() {
        stopMovementImmediately();
    }

    /**
     * Stops the body and leaves its move alone: it walks on.
     *
     * @implNote Unreal's {@code Stop Movement Keep Pathing}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"stop", "halt"})
    public void stopMovementKeepPathing() {
        MovementComponent mover = mover();
        if (mover != null) {
            mover.stopMovementImmediately();
        }
        // and what a script asked of this tick goes with it, as Unreal's StopMovementImmediately zeroes its cached
        // velocity and intent
        requested = null;
        requestedIntent = null;
    }

    // ---- steering from a script: Unreal's nav movement interface ----

    /**
     * Moves the body at {@code moveVelocity}, this tick, blocks a second, world space, over what path following asks
     * for this tick. One tick: a script that steers asks every tick. The server's, where AI runs.
     *
     * <p>Next to nothing is no request at all; falling, it is held to the mode's full speed; on the ground, laid flat,
     * as fast. Straight up or down on the ground is no request.
     *
     * @param moveVelocity which way and how fast
     * @implNote Unreal's {@code Request Direct Move}, what its path following asks each tick; follows
     *           {@code UNavMoverComponent::RequestDirectMove} as Unreal's Mover takes it. Unreal's Force Max Speed pin
     *           is left out: its Mover does nothing with it either. Laid flat to nothing, Unreal's still writes the zero,
     *           erasing a velocity asked for earlier in its frame, and its body brakes; here it is no request (doc 50
     *           §5.11 deviation 12).
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"steer", "velocity", "move"})
    public void requestDirectMove(Vector3fc moveVelocity) {
        if (moveVelocity.lengthSquared() < KINDA_SMALL_SPEED_SQ) {
            return;
        }
        Vector3f velocity = new Vector3f(moveVelocity);
        if (isFalling()) {
            float max = getMaxSpeedForNavMovement();
            if (velocity.lengthSquared() > max * max) {
                velocity.normalize(max);
            }
        } else if (isMovingOnGround()) {
            flatten(velocity, velocity.length());
        }
        if (velocity.lengthSquared() >= KINDA_SMALL_SPEED_SQ) {
            requested = velocity;
        }
    }

    /**
     * Pushes the body, this tick: which way, at the mode's full speed. On the ground or falling, laid flat first; then
     * only its way counts, not its length. A move intent, not a velocity: taken only when nothing asks for a velocity
     * this tick — no Request Direct Move, and path following neither steering nor stopping the body; nothing at all, no
     * push. One tick, as Request Direct Move.
     *
     * @param moveInput the push, world space
     * @implNote Unreal's {@code Request Path Move}, as Unreal's Mover takes it: its intent only when its velocity is
     *           zero.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"steer", "input", "move"})
    public void requestPathMove(Vector3fc moveInput) {
        Vector3f push = new Vector3f(moveInput);
        if (push.y != 0f && (isMovingOnGround() || isFalling())) {
            flatten(push, push.length());
        }
        if (push.lengthSquared() > SAFE_NORMAL_SQ) {
            requestedIntent = push.normalize();
        }
    }

    /** {@code v} laid flat, {@code length} long — Unreal's {@code ConstrainToPlane} keeping magnitude; nothing if upright. */
    private static void flatten(Vector3f v, float length) {
        v.y = 0f;
        if (v.lengthSquared() > SAFE_NORMAL_SQ) {
            v.normalize(length);
        } else {
            v.zero();
        }
    }

    /**
     * How fast the body goes, blocks a second.
     *
     * @implNote Unreal's {@code Get Velocity For Nav Movement}.
     */
    @ScriptCallable(pure = true)
    public Vector3f getVelocityForNavMovement() {
        MovementComponent mover = mover();
        return mover == null ? new Vector3f() : mover.getVelocity();
    }

    /**
     * Its mode's full speed, blocks a second.
     *
     * @implNote Unreal's {@code Get Max Speed For Nav Movement}.
     */
    @ScriptCallable(pure = true)
    public float getMaxSpeedForNavMovement() {
        MovementComponent mover = mover();
        return mover == null ? 0f : mover.modifiedMaxSpeed();
    }

    /**
     * Whether the body crouches.
     *
     * @implNote Unreal's {@code Is Crouching}.
     */
    @ScriptCallable(pure = true)
    public boolean isCrouching() {
        return moverHas(MoverTags.IS_CROUCHING);
    }

    /**
     * Whether the body falls.
     *
     * @implNote Unreal's {@code Is Falling}.
     */
    @ScriptCallable(pure = true)
    public boolean isFalling() {
        return moverHas(MoverTags.IS_FALLING);
    }

    /**
     * Whether the body walks on the ground.
     *
     * @implNote Unreal's {@code Is Moving On Ground}.
     */
    @ScriptCallable(pure = true)
    public boolean isMovingOnGround() {
        return moverHas(MoverTags.IS_ON_GROUND);
    }

    /**
     * Whether the body swims.
     *
     * @implNote Unreal's {@code Is Swimming}.
     */
    @ScriptCallable(pure = true)
    public boolean isSwimming() {
        return moverHas(MoverTags.IS_SWIMMING);
    }

    /**
     * Whether the body flies.
     *
     * @implNote Unreal's {@code Is Flying}.
     */
    @ScriptCallable(pure = true)
    public boolean isFlying() {
        return moverHas(MoverTags.IS_FLYING);
    }

    private boolean moverHas(GameplayTag tag) {
        MovementComponent mover = mover();
        return mover != null && mover.hasGameplayTag(tag, true);
    }

    /**
     * Whether a move it is asked to carry out would be: it and its mover running, the mover one the server drives
     * itself — not a body a client steers, whose mover here replays that client's moves and asks no producer.
     */
    public boolean canMove() {
        MovementComponent mover = mover();
        Entity host = hostEntity();
        return isActive()
                && mover != null
                && mover.isActive()
                && host != null
                && !(host instanceof Player)
                && mover.role() == MovementRole.AUTHORITY
                && !mover.isDrivenByAClient();
    }

    @Override
    public void onDisable() {
        // nothing will carry the move on: it ends
        PathFollowingComponent following = pathFollowing();
        if (following != null) {
            following.abortMove(PathFollowingResult.MOVEMENT_STOP, PathFollower.ANY_REQUEST);
        }
        // the buttons it last held stay held by the mover until something asks otherwise — a jump half way up a
        // ladder — and a nav mover taken off the tree is never asked again to let go
        if (held) {
            MovementComponent mover = mover();
            if (mover != null) {
                mover.setIntentFlags(0);
            }
            held = false;
        }
    }

    // ---- each tick ----

    /**
     * This tick's request: the path following's tick, then what it asked for, by kind of move, and which way to face
     * and look. Called whether or not this is switched on — the mover does not ask — so it asks itself.
     */
    @Override
    public void produceInput(int simTick, MoveIntentBuilder out) {
        Vector3f asked = requested;
        requested = null;
        Vector3f pushed = requestedIntent;
        requestedIntent = null;
        PathFollowingComponent following = pathFollowing();
        MovementComponent mover = mover();
        Entity host = hostEntity();
        if (!isActive()
                || following == null
                || !following.isActive()
                || mover == null
                || host == null
                || !(level() instanceof ServerLevel)) {
            if ((asked != null || pushed != null)
                    && isActive()
                    && mover != null
                    && host != null
                    && level() instanceof ServerLevel) {
                // a script steering a body nothing follows a path for: its velocity, else its push
                Vector3f velocity = asked != null ? asked : new Vector3f(pushed).mul(mover.modifiedMaxSpeed());
                out.moveVelocity(velocity.x, velocity.y, velocity.z);
                held = true;
                return;
            }
            letGo(out);
            return;
        }
        MoveEnv env = mover.sampledEnv();
        body.x = host.getX();
        body.y = host.getY();
        body.z = host.getZ();
        body.radius = host.getBbWidth() / 2f;
        body.halfHeight = host.getBbHeight() / 2f;
        body.stepHeight = host.maxUpStep();
        // the mode's speed as the mode makes it — potions and the block underfoot included
        body.speed = mover.modifiedMaxSpeed() * Math.max(0f, env.speedFactor) * env.blockSpeedFactor;
        body.airborne = mover.hasGameplayTag(MoverTags.IS_FALLING, true);
        body.swimming = mover.hasGameplayTag(MoverTags.IS_SWIMMING, true);
        body.climbing = mover.hasGameplayTag(MoverTags.IS_CLIMBING, true);
        PathFollower.Command command = following.followTick(body);

        AIControllerComponent controller = controller();
        if (controller != null) {
            controller.updateMoveFocus(following, command);
        }
        boolean wrote = false;
        if (command.active) {
            // steering wins over a stop left from before it: a move asked for since is under way
            out.moveVelocity((float) command.vx, (float) command.vy, (float) command.vz);
            if (command.jump) {
                out.flag(MoveFlags.JUMP, true);
            }
            if (command.descend
                    && host.level().getBlockState(host.blockPosition().below()).is(Blocks.SCAFFOLDING)) {
                // vanilla lets a body through a scaffold's top only when it crouches
                out.flag(MoveFlags.SNEAK, true);
            }
            wrote = true;
        } else if (command.stop) {
            // a move ended or paused, on the ground: stopped where it is, at once
            out.moveVelocity(0f, 0f, 0f);
            wrote = true;
        }
        wrote |= face(controller, command, out);
        if (asked != null) {
            // a script asked for a velocity this tick: over what path following asked — the last asked wins, as
            // Unreal's two writes of the one velocity do
            out.moveVelocity(asked.x, asked.y, asked.z);
            wrote = true;
        } else if (pushed != null && !command.active && !command.stop) {
            // a script's push, with no velocity asked for: path following neither steering nor stopping the body
            float top = mover.modifiedMaxSpeed();
            out.moveVelocity(pushed.x * top, pushed.y * top, pushed.z * top);
            wrote = true;
        }
        if (wrote) {
            held = true;
        } else {
            letGo(out);
        }
    }

    /**
     * Which way it faces and looks. The body's target is the way it is going, and nothing else — the facing ruling
     * (目标永远是移动方向): whether it also turns to what its controller looks at is the turn generator's leash, 0°
     * for a body that keeps facing it. The look — the control rotation — is the controller's focus. Neither written,
     * the body keeps its facing and looks where it faces.
     *
     * <p>Nothing to look at, the look goes back to the body's own — Unreal's
     * {@code AAIController::UpdateControlRotation} with no focal point and
     * {@code bSetControlRotationFromPawnOrientation}, the control rotation set to the pawn's every tick. Here that is
     * the mover's look let go: it is held from the last request that carried one
     * ({@code MovementComponent.setControlRotation}), so a request that only leaves it out kept the last focus for
     * ever, and Rotate To Look turned the body back to it after a montage had turned it away. Not a look of the body's
     * angles written every tick: that says somebody is looking, and the body-to-look leash holds a body that is told to
     * face its look to where it already faces.
     *
     * @return whether it wrote anything
     */
    private boolean face(
            @Nullable AIControllerComponent controller, PathFollower.Command command, MoveIntentBuilder out) {
        float[] look = controller == null ? null : controller.updateControlRotation();
        if (look != null) {
            out.look(look[0], look[1]);
        } else if (controller != null && controller.controlRotationFromPawn()) {
            MovementComponent mover = mover();
            if (mover != null && mover.hasControlRotation()) {
                mover.clearControlRotation();
            }
        }
        boolean going = command.active && (command.faceX != 0 || command.faceZ != 0);
        if (going) {
            out.orientTo((float) command.faceX, 0f, (float) command.faceZ);
        }
        return look != null || going;
    }

    /**
     * Lets go: once, a request that pushes nowhere, holds nothing and looks nowhere — the mover brakes as it would for
     * anyone, and the look goes back to the body's own. Untouched, the mover would go on holding the last one.
     */
    private void letGo(MoveIntentBuilder out) {
        if (held) {
            out.move(0f, 0f);
            held = false;
        }
    }

    // ---- siblings ----

    @Nullable
    PathFollowingComponent pathFollowing() {
        return owner() == null ? null : owner().getComponentInParent(PathFollowingComponent.class);
    }

    @Nullable
    MovementComponent mover() {
        return owner() == null ? null : owner().getComponentInParent(MovementComponent.class);
    }

    /** The running AI controller over it, if any — a switched-off one aims nothing. */
    @Nullable
    AIControllerComponent controller() {
        return owner() == null
                ? null
                : owner().getComponentInParent(AIControllerComponent.class, AIControllerComponent::isActive);
    }
}
