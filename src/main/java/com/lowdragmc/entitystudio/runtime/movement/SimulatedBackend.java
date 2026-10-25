package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * A mover that does not decide where its body is — <b>told the answer, never guessing it.</b>
 *
 * <p>Unreal's simulated proxy. Two kinds of mover end up here, and they are told different things:
 * <ul>
 *   <li><b>A client's copy of a body somebody else moves</b> — a boss, another player. Drawn as the
 *       server had it at a frame of the one timeline every watched body is on
 *       ({@link MovementComponent#presentReplicated}, {@code ProxyTimeline}): Unreal's interpolated
 *       simulated proxy, the mode Mover recommends for anything this client does not steer
 *       ({@code Mover/README.md:15-16, 203}). Nothing is carried forward between frames, so nothing
 *       is ever taken back — "client is never wrong. You will never see corrections on interpolated
 *       objects" ({@code NetworkPredictionService_Interpolate.inl:15}).</li>
 *   <li><b>A mover that only watches its host</b> — a prefab mounted on a pig, on either side.
 *       Nothing on the wire describes the pig's movement in our terms, so it reports what the host
 *       is doing ({@link #observe}), so an animation graph on that prefab reads the pig
 *       first-hand.</li>
 * </ul>
 *
 * <p>⚠️ This used to carry the first kind forward by its last velocity between vanilla's position
 * packets, and — while a layered move ran — refused those packets within eight blocks of its
 * guess. A boss lunging was drawn wherever the guess put it, up to five blocks off and hanging in
 * the air, and everything this client's own body aimed at or bumped into was that guess (2026-10-25,
 * {@code es_diag_boss_desync}).
 *
 * <p>Stateless, so one instance serves every proxy in the world.
 */
public final class SimulatedBackend implements MoveBackend {

    public static final SimulatedBackend INSTANCE = new SimulatedBackend();

    /** Vanilla's displacement is per tick; everything in {@code core/movement} is per second. */
    private static final float TICKS_PER_SECOND = 20f;

    private SimulatedBackend() {
    }

    @Override
    public String id() {
        return "es:simulated";
    }

    @Override
    public void tick(MovementComponent mover, Entity entity) {
        if (mover.isInterpolating()) {
            // A proxy is not steered from here. Anything pushed in locally — a wind volume that also
            // runs on the client, a leftover from a possession that just ended — would otherwise sit in
            // the accumulator until this copy became autonomous and then arrive as one enormous shove.
            mover.consumeInput();
            mover.presentReplicated(entity);
            return;
        }
        observe(mover, entity);
    }

    /**
     * <b>Reads what the host is doing and reports it</b>, without moving anything — for a mover that
     * does not drive its body.
     */
    void observe(MovementComponent mover, Entity entity) {
        MoveState state = mover.state();

        Vec3 replicated = entity.getDeltaMovement();
        state.velocity.set((float) (replicated.x * TICKS_PER_SECOND),
                (float) (replicated.y * TICKS_PER_SECOND),
                (float) (replicated.z * TICKS_PER_SECOND));

        IMovementTarget target = mover.target();
        if (target != null && !mover.ownsTarget()) {
            // Watching a body somebody else moves — a prefab mounted on a pig. Its angles are the
            // truth and this mover's job is to report them, so that an animation graph on those
            // wings reads the pig first-hand instead of differencing its position.
            //
            // bodyYaw(), NOT yaw(): on a living entity those are two different angles and the one
            // being reported is the body's. This line used to read getYRot() — the head — and write
            // it into the body facing, and then getXRot() into the body PITCH, which on a player is
            // the camera. A mount on a host looking at the sky reported a body pitched 90 degrees.
            state.yaw = target.bodyYaw();
            observeContact(mover, entity);
        }

        mover.consumeInput();
    }

    /**
     * <b>A watched body's contact, and the mode that goes with it</b> — taken from the host, because
     * nothing else will ever say: no copy of a mover watching somebody else's body simulates it, so
     * its state is never written, and it reported its table's starting mode — falling — for a pig
     * standing in a field, with every tag, tag event and graph reading it agreeing.
     *
     * <p>What mode it is in is the table's own answer to "on the ground, in water, or neither" — the
     * three Unreal keeps in its settings — and nothing finer: whether the host is flying, gliding or
     * climbing is not something vanilla says in a way that is the same for every entity.
     */
    private static void observeContact(MovementComponent mover, Entity entity) {
        CharacterMovementSettings character = mover.settings().characterMovement();
        if (character == null) {
            return;   // not a legged mover: nothing here describes standing
        }
        // block, not peek: a mover that has never simulated has never been given legs
        CharacterMoveBlock legs = mover.state().block(CharacterMoveBlock.TYPE);
        if (entity.onGround()) {
            legs.land(1f);
        } else {
            legs.grounded = false;
            legs.groundNormal.zero();
        }
        String mode = entity.isInWater() ? character.swimmingMovementMode
                : legs.grounded ? character.groundMovementMode : character.airMovementMode;
        if (mover.findMode(mode) != null) {
            mover.state().modeId = mode;
            mover.state().modeRequested = false;
        }
    }
}
