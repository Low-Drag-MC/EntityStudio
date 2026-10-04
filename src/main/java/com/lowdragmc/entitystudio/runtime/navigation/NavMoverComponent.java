package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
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

/**
 * <b>Moves a body along the path it follows</b> — Unreal's {@code UNavMoverComponent}, the bridge between path
 * following and the mover, with the gaps Unreal leaves in it filled (doc 50 §5.4 8, §5.5 deviation 6).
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
 * <p>What the body can do as navigation sees it is set here — Unreal's {@code NavMovementProperties}: doors and gates,
 * swimming, climbing, walking underwater, the deepest drop. Its size, step, jump and speeds are its own
 * ({@link NavAgents}). Defaults as vanilla's ground navigation: passes open doors, opens none.
 */
public class NavMoverComponent extends InputProducerComponent {

    public static final String TYPE = "nav_mover";

    @Configurable(name = "es.nav_mover.can_open_doors", tips = "es.nav_mover.can_open_doors.tips")
    private boolean canOpenDoors;

    @Configurable(name = "es.nav_mover.can_open_gates", tips = "es.nav_mover.can_open_gates.tips")
    private boolean canOpenGates;

    @Configurable(name = "es.nav_mover.can_pass_doors", tips = "es.nav_mover.can_pass_doors.tips")
    private boolean canPassDoors = true;

    @Configurable(name = "es.nav_mover.can_swim", tips = "es.nav_mover.can_swim.tips")
    private boolean canSwim = true;

    @Configurable(name = "es.nav_mover.can_climb", tips = "es.nav_mover.can_climb.tips")
    private boolean canClimb = true;

    @Configurable(name = "es.nav_mover.can_walk_underwater", tips = "es.nav_mover.can_walk_underwater.tips")
    private boolean canWalkUnderwater;

    @Configurable(name = "es.nav_mover.max_drop_height", tips = "es.nav_mover.max_drop_height.tips")
    @ConfigNumber(range = {-1f, 64f}, wheel = 1f)
    private float maxDropHeight = -1f;

    private final PathFollower.Body body = new PathFollower.Body();
    /** It asked the mover for something last tick — a move, a look: when it stops asking, it says so once. */
    private boolean held;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- what the body can do ----

    /** The abilities set here, as {@link NavAgent} bits. */
    public int abilities() {
        return (canOpenDoors ? NavAgent.OPEN_DOORS : 0) | (canOpenGates ? NavAgent.OPEN_GATES : 0)
                | (canPassDoors ? NavAgent.PASS_DOORS : 0) | (canSwim ? NavAgent.SWIM : 0)
                | (canClimb ? NavAgent.CLIMB : 0) | (canWalkUnderwater ? NavAgent.WALK_UNDERWATER : 0);
    }

    public void setAbility(int ability, boolean can) {
        switch (ability) {
            case NavAgent.OPEN_DOORS -> canOpenDoors = can;
            case NavAgent.OPEN_GATES -> canOpenGates = can;
            case NavAgent.PASS_DOORS -> canPassDoors = can;
            case NavAgent.SWIM -> canSwim = can;
            case NavAgent.CLIMB -> canClimb = can;
            case NavAgent.WALK_UNDERWATER -> canWalkUnderwater = can;
            default -> throw new IllegalArgumentException("not one ability: " + ability);
        }
    }

    /** The deepest drop it takes, blocks; negative for what the body's own safe fall says. */
    public float maxDropHeight() {
        return maxDropHeight;
    }

    public void setMaxDropHeight(float maxDropHeight) {
        this.maxDropHeight = maxDropHeight;
    }

    /**
     * <b>The agent this body is</b>, now: its size, step, jump and speeds from its mover ({@link NavAgents#of}), what
     * it can do from here. Null without a mover. Server thread.
     */
    @Nullable
    public NavAgent agent() {
        Entity host = hostEntity();
        if (host == null) {
            return null;
        }
        NavAgent agent = NavAgents.of(host, abilities());
        if (agent != null && maxDropHeight >= 0f) {
            agent = agent.withReach(agent.step16(), agent.jump16(), (int) Math.floor(maxDropHeight * 16f + 1.0E-3f));
        }
        return agent;
    }

    /** Whether path following may judge the body now — Unreal's {@code CanStopPathFollowing}: not while it falls. */
    public boolean canStopPathFollowing() {
        MovementComponent mover = mover();
        return mover == null || !mover.hasGameplayTag(MoverTags.IS_FALLING, true);
    }

    /**
     * <b>Stops the body, and the move it was making</b> — Unreal's {@code StopActiveMovement} with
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

    /** Stops the body and leaves its move alone — Unreal's {@code StopMovementKeepPathing}. */
    public void stopMovementKeepPathing() {
        MovementComponent mover = mover();
        if (mover != null) {
            mover.stopMovementImmediately();
        }
    }

    /**
     * Whether a move it is asked to carry out would be: it and its mover running, the mover one the server drives
     * itself — not a body a client steers, whose mover here replays that client's moves and asks no producer.
     */
    public boolean canMove() {
        MovementComponent mover = mover();
        Entity host = hostEntity();
        return isActive() && mover != null && mover.isActive() && host != null && !(host instanceof Player)
                && mover.role() == MovementRole.AUTHORITY && !mover.isDrivenByAClient();
    }

    @Override
    public void onDisable() {
        // nothing will carry the move on: it ends
        PathFollowingComponent following = pathFollowing();
        if (following != null) {
            following.abortMove(PathFollowingResult.MOVEMENT_STOP, PathFollower.ANY_REQUEST);
        }
        // the buttons it last held stay held by the mover until something asks otherwise — a jump half way up a
        // ladder — and a nav mover taken off the tree is never asked again to let go (G3b review R10)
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
     * <b>This tick's request</b>: the path following's tick, then what it asked for, by kind of move, and which way
     * to face and look. ⚠️ Called whether or not this is switched on — the mover does not ask — so it asks itself.
     */
    @Override
    public void produceInput(int simTick, MoveIntentBuilder out) {
        PathFollowingComponent following = pathFollowing();
        MovementComponent mover = mover();
        Entity host = hostEntity();
        if (!isActive() || following == null || !following.isActive() || mover == null || host == null
                || !(level() instanceof ServerLevel)) {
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
        body.speed = mover.maxSpeed() * Math.max(0f, env.speedFactor) * env.blockSpeedFactor;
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
            if (command.descend && host.level().getBlockState(host.blockPosition().below()).is(Blocks.SCAFFOLDING)) {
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
     * @return whether it wrote anything
     */
    private boolean face(@Nullable AIControllerComponent controller, PathFollower.Command command,
                         MoveIntentBuilder out) {
        float[] look = controller == null ? null : controller.updateControlRotation();
        if (look != null) {
            out.look(look[0], look[1]);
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
        return owner() == null ? null
                : owner().getComponentInParent(AIControllerComponent.class, AIControllerComponent::isActive);
    }
}
