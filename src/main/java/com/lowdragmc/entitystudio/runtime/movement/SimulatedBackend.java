package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * A mover that does not decide where its body is: told the answer, never guessing it. Unreal's simulated proxy. Two
 * kinds of mover end up here:
 *
 * <ul>
 *   <li>A client's copy of a body somebody else moves (a boss, another player). Drawn as the server had it at a frame
 *       of the one timeline every watched body is on ({@link MovementComponent#presentReplicated},
 *       {@code ProxyTimeline}): Unreal's interpolated simulated proxy, the mode Mover recommends for anything this
 *       client does not steer. Nothing is carried forward between frames, so nothing is ever taken back ("You will
 *       never see corrections on interpolated objects").
 *   <li>A mover that only watches its host (a prefab mounted on a pig, either side). Nothing on the wire describes the
 *       pig's movement in our terms, so it reports what the host is doing ({@link #observe}) and an animation graph on
 *       that prefab reads the pig first-hand.
 * </ul>
 *
 * <p>The first kind used to be extrapolated by its last velocity between vanilla's position packets; a lunging boss
 * was drawn up to five blocks off, and everything this client aimed at or bumped into was that guess.
 *
 * <p>Stateless, so one instance serves every proxy in the world.
 */
public final class SimulatedBackend implements MoveBackend {

    public static final SimulatedBackend INSTANCE = new SimulatedBackend();

    /** Vanilla's displacement is per tick; everything in {@code core/movement} is per second. */
    private static final float TICKS_PER_SECOND = 20f;

    private SimulatedBackend() {}

    @Override
    public String id() {
        return "es:simulated";
    }

    @Override
    public void tick(MovementComponent mover, Entity entity) {
        if (mover.isInterpolating()) {
            // a proxy is not steered from here: anything pushed in locally (a wind volume also running on the
            // client, a leftover from this copy's own prediction, which just ended) would sit in the accumulator until
            // this copy
            // became autonomous, then arrive as one enormous shove
            mover.consumeInput();
            mover.presentReplicated(entity);
            return;
        }
        observe(mover, entity);
    }

    /** Reads what the host is doing and reports it, without moving anything — for a mover that does not drive it. */
    void observe(MovementComponent mover, Entity entity) {
        MoveState state = mover.state();

        Vec3 replicated = entity.getDeltaMovement();
        state.velocity.set((float) (replicated.x * TICKS_PER_SECOND), (float) (replicated.y * TICKS_PER_SECOND), (float)
                (replicated.z * TICKS_PER_SECOND));

        IMovementTarget target = mover.target();
        if (target != null && !mover.ownsTarget()) {
            // Watching a body somebody else moves: its angles are the truth, reported so an animation graph reads
            // the host first-hand. bodyYaw(), not yaw(): on a living entity yaw() is the head (on a player, the
            // camera); reading the head's angles once reported a body pitched 90 degrees for a host looking up.
            state.yaw = target.bodyYaw();
            observeContact(mover, entity);
        }

        mover.consumeInput();
    }

    /**
     * A watched body's contact, and the mode that goes with it, taken from the host: nothing simulates a watching
     * mover, so otherwise it reports its table's starting mode (falling) for a pig standing in a field.
     *
     * <p>Only "on the ground, in water, or neither", the three modes Unreal keeps in its settings: vanilla does not say
     * whether a host is flying, gliding or climbing the same way for every entity.
     */
    private static void observeContact(MovementComponent mover, Entity entity) {
        CharacterMovementSettings character = mover.settings().characterMovement();
        if (character == null) {
            return; // not a legged mover
        }
        // block, not peek: a mover that has never simulated has never been given legs
        CharacterMoveBlock legs = mover.state().block(CharacterMoveBlock.TYPE);
        if (entity.onGround()) {
            legs.land(1f);
        } else {
            legs.grounded = false;
            legs.groundNormal.zero();
        }
        String mode = entity.isInWater()
                ? character.swimmingMovementMode
                : legs.grounded ? character.groundMovementMode : character.airMovementMode;
        if (mover.findMode(mode) != null) {
            mover.state().modeId = mode;
            mover.state().modeRequested = false;
        }
    }
}
