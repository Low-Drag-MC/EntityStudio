package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What a mover on the physics backend moves (doc 61): a body in its level's physics, which the physics moves. ES's own
 * is a character's capsule ({@link PhysicsMovementTarget}); a mover of another mod gives its own
 * ({@link MovementComponent#createPhysicsTarget}) — a car's free-turning body driven by its wheels (doc 80 §4.4).
 *
 * <p>Whatever it is, the mover runs it the same way, and so does the prediction of it: each tick starts from the body
 * ({@link #pull}), the modes run, the frame's end hands the body what they asked ({@link #drive}), the level steps,
 * and the entity goes where the steps left the body ({@link #followBody}). A client predicting it runs its frames again
 * with the physics where the server disagrees, each from what it started from ({@link #remember} / {@link #rewind});
 * another client's is only followed. Its body carries its entity's tag
 * ({@code EntityShapes.tagOf}) and the name its mover gives ({@link MovementComponent#physicsBodyName}), which is how
 * a client tells its own and the bodies of others' movers from the rest.
 *
 * <p>Its body may be the root rigid body of the mover's prefab, made of the colliders under it: the target takes it
 * ({@code RigidBodyComponent.takeForMover}) rather than make one, and the mover names its body so (doc 80 §11.11).
 *
 * <p>The methods the mover calls are protected: a mod overrides them and calls none of them itself.
 */
public abstract class PhysicsBodyTarget implements IMovementTarget {

    /** What a frame starts from that the bodies do not hold — the rest of the start is the rewind's. */
    public interface Memo {}

    /** The body the physics moves. */
    public abstract Body body();

    public abstract Entity entity();

    public abstract LevelPhysics physics();

    /** Whether this still moves {@code entity}: its bodies alive, in the physics of the level the entity is in. */
    public abstract boolean isFor(Entity entity);

    /** Its bodies gone, once the mover is done with it. Called again, does nothing. */
    public abstract void destroy();

    /**
     * Start of the mover's tick: the entity put where the body is and {@code state} told how it moves, as the last
     * steps left it.
     *
     * @param turnsWithGround whether the facing turns with what it stands on: the mover's Ignore Base Rotation, off
     */
    protected abstract void pull(MoveState state, boolean turnsWithGround);

    /**
     * End of the frame: what the modes asked, handed to the body for the level's steps.
     *
     * @param groundMode whether the frame ended in a mode on the ground
     */
    protected abstract void drive(MoveState state, boolean groundMode);

    /**
     * After the level's steps, and after a run again of them: the entity put where they left the body and {@code state}
     * told what {@link #pull} would read off it, so nothing between ticks sees it a tick behind its body (doc 61 §3.15).
     * An entity moved by something else since it was last put is left there, for the next pull to take the body with it.
     *
     * <p>Leave the entity's velocity ({@code setDeltaMovement}) alone: the next pull takes what changed it since the
     * frame's end for a push. The old position is the mover's to keep.
     *
     * @implNote Unreal's {@code UChaosMoverBackendComponent::FinalizeFrame} (ChaosMoverBackend.cpp:1079).
     */
    protected abstract void followBody(MoveState state);

    /** A shove from outside its own move: its velocity changed by that much, m/s. */
    protected abstract void push(float vx, float vy, float vz);

    /**
     * This tick's steps leave it where it is: the world round it has not arrived, or nothing of its driver's ran on the
     * server (waiting for the requests to start from).
     */
    protected abstract void holdStill();

    /** About to be let go of: the entity left standing where the body was, for its own move to take over. */
    protected void letGo() {}

    /**
     * What the last {@link #pull} left that the bodies do not hold, written into {@code into} when that is one of this
     * target's, else into a new one: a frame's start, which running it again starts from.
     */
    protected abstract Memo remember(@Nullable Memo into);

    /**
     * Back at a frame's start to run it again, as {@code memo} ({@link #remember}) has it: the bodies are put back by
     * the rewind, the entity by the mover.
     */
    protected abstract void rewind(Memo memo);

    /** The entity put where it is by the mover, not moved by something else: the body stays the truth of where. */
    protected abstract void keepTheBody();

    /** The physics tick the frame being run now goes into: the steps after it. */
    final long nextTick() {
        return physics().ticks() + 1;
    }

    /**
     * Whether {@code entity} is moved as a body of its level's physics, which its proxy is left out for: its mover's
     * body is, or on a client another's predicted body is, synced here. And whoever rides such a body, which carries
     * them: a proxy of theirs would push the body they sit in.
     */
    public static boolean movesInThePhysics(Entity entity) {
        if (entity.isPassenger() && movesInThePhysics(entity.getRootVehicle())) {
            return true;
        }
        MovementComponent mover = DrivenEntities.drivingMover(entity);
        if (mover == null) {
            return false;
        }
        if (mover.target() instanceof PhysicsBodyTarget physical && physical.isFor(entity)) {
            return true;
        }
        return entity.level().isClientSide
                && mover.role() == MovementRole.SIMULATED
                && mover.isPhysicsBackend()
                && mover.ownsTarget();
    }
}
