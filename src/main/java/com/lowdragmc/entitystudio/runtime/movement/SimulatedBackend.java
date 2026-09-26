package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Somebody else's mover, seen from here — <b>told the answer, and carries it forward between
 * tellings.</b>
 *
 * <p>Unreal's simulated proxy. Two jobs. It fills in the mover's state from what has been replicated,
 * so that everything downstream can ask a mover instead of guessing; and it moves the body by that
 * velocity every tick, so that what is drawn is where the entity is <i>now</i> rather than where it
 * was when the last packet left.
 *
 * <p><b>That second half is worth 100 ms and vanilla does not have it.</b> Measured, before it
 * existed: a proxy ran <b>3.00 ticks — 150 ms — behind the server</b>, and every bit of that was
 * interpolation. A position arrives every {@code updateInterval} ticks and
 * {@code ClientPacketListener} hands it to {@code lerpTo(…, 3)}, which spreads it over three more;
 * with nothing else moving the body, the steady state is simply "behind". Minecraft's own entities
 * are in the same position and for the same reason — {@code LivingEntity.travel} is the only thing
 * that would carry them forward and its whole body sits inside
 * {@code if (this.isControlledByLocalInstance())}, which is false for everything a client is only
 * watching.
 *
 * <p>So the interpolation stops being the thing that moves the body and becomes the thing that
 * corrects it: {@link MovementComponent#drift} covers the ground, {@code clientLerpStep} removes
 * whatever the guess got wrong, and what is left is the transport delay rather than the transport
 * delay plus the smoothing window.
 *
 * <p>The cost is honest and bounded: a guess is wrong exactly when the entity does something
 * unannounced — stopping, turning — and it is wrong by one update interval of travel, which the
 * correction then takes back. That is the trade every action game makes, and it is the one Unreal
 * makes: {@code FRepMovement} carries {@code LinearVelocity} so that a simulated proxy has something
 * to carry forward.
 *
 * <p><b>The velocity is free and was being thrown away.</b> {@code EntityMovementTarget.sweep} sets
 * {@code Entity.setDeltaMovement} to the displacement it just applied, and {@code studio_entity}
 * has {@code trackDeltas()} on — which is vanilla's default — so {@code ServerEntity} already
 * broadcasts a {@code ClientboundSetEntityMotionPacket} whenever it changes. The number arriving on
 * this client is therefore the server's own per-tick displacement, first-hand.
 *
 * <p>⚠️ <b>"Vanilla's default" is not "always".</b> {@code EntityType.defaultTrackDeltasSupplier()}
 * withholds it for nine types — so a mover watching one of those reads a velocity of zero, which is
 * indistinguishable from standing still. {@code PLAYER} was the one that mattered and
 * {@code ESPlayerVelocity} turns it on; the other eight (wither, bat, both item frames, painting,
 * leash knot, end crystal, llama spit) are still withheld, and
 * {@code MovementComponent.warnIfVelocityIsNotBroadcast} says so once rather than letting it be
 * silent.
 *
 * <p>Before this existed the animation layer recovered a velocity by differencing the interpolated
 * position over a quarter of a second, because it had no mover to ask. That estimate is exact in
 * steady state and a quarter to half a second late at every start, stop and turn — which is
 * precisely where locomotion blending is judged. Unreal never differentiates position for this:
 * {@code FRepMovement} carries {@code LinearVelocity}, and the anim graph reads it.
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
        observe(mover, entity, true);
        if (!mover.ownsTarget()) {
            // riding along on a body somebody else moves — a prefab mounted on a pig. Everything in
            // observe() still ran, because reading what the host is doing is the reason this exists;
            // what must not happen is a second thing pushing the pig around
            return;
        }
        carryOn(mover, entity);
    }

    /**
     * <b>Reads what the wire says and reports it</b>, without moving anything.
     *
     * <p>Split out so that {@link ForwardPredictBackend} can do the same reporting before running a
     * simulation of its own: every reason below is about <i>observing</i> a body and none of them
     * stop applying because this copy also predicts.
     *
     * @param takeVelocity whether to overwrite the state's velocity with the replicated one. ⚠️
     *                     False for a copy that is integrating its own: the replicated value is a
     *                     per-tick displacement from whenever the last packet was, so writing it
     *                     over an integrated velocity every tick turns a predicted curve back into
     *                     the straight line it was meant to replace.
     */
    void observe(MovementComponent mover, Entity entity, boolean takeVelocity) {
        MoveState state = mover.state();

        if (takeVelocity) {
            Vec3 replicated = entity.getDeltaMovement();
            state.velocity.set((float) (replicated.x * TICKS_PER_SECOND),
                    (float) (replicated.y * TICKS_PER_SECOND),
                    (float) (replicated.z * TICKS_PER_SECOND));
        }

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
        // A mover that owns its body has its orientation replicated on our own channel (MoveState's
        // yaw/pitch/roll carry NET), because vanilla broadcasts no body angle at all — every client
        // re-derives yBodyRot from the direction it observes the entity travelling in. Overwriting
        // the value that arrived with a locally-guessed one is what would make a strafing character
        // face the wrong way on every screen except its own.

        // grounded is NOT taken from vanilla, and the reason is timing rather than trust.
        // ServerLevel.tick() runs ChunkMap.tick() — which is where vanilla broadcasts position,
        // rotation and onGround — BEFORE it ticks the entities that our own state comes out of. So
        // entity.onGround() here is one tick older than the movement mode and the ground normal it
        // would be read beside, and a landing seen as "walking, not grounded" for one tick is a
        // blend that pops. The mover's own channel carries all three from the same tick; this line
        // used to overwrite the one that arrived on it, which made the replicated copy dead bytes.

        // A proxy is not steered from here. Anything pushed in locally — a wind volume that also
        // runs on the client, a leftover from a possession that just ended — would otherwise sit in
        // the accumulator until this copy became autonomous and then arrive as one enormous shove.
        mover.consumeInput();
    }

    /**
     * <b>A watched body's contact, and the mode that goes with it</b> — taken from the host, because
     * nothing else will ever say: no copy of a mover watching somebody else's body simulates it, so
     * its state is never written, and it reported its table's starting mode — falling — for a pig
     * standing in a field, with every tag, tag event and graph reading it agreeing.
     *
     * <p>Only for such a mover. The reason below for not taking vanilla's contact on a proxy is that
     * its own channel carries a newer one; a watching mover has no channel at all. What mode it is in
     * is the table's own answer to "on the ground, in water, or neither" — the three Unreal keeps in
     * its settings — and nothing finer: whether the host is flying, gliding or climbing is not
     * something vanilla says in a way that is the same for every entity.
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

    /**
     * <b>Carries the body along the velocity it already has</b> until the next packet.
     *
     * <p>The extrapolation half, split out for the same reason {@link #observe} was: a predicting
     * proxy falls back to exactly this whenever nothing it can compute owns the velocity.
     */
    void carryOn(MovementComponent mover, Entity entity) {
        if (!mover.drift(entity)) {
            // nobody has confirmed where this is for long enough that carrying on would be
            // invention rather than estimation. Stop, and say so — a body standing still with a
            // running animation under it is a worse lie than a body standing still
            mover.state().velocity.zero();
            entity.setDeltaMovement(Vec3.ZERO);
        }
    }
}
