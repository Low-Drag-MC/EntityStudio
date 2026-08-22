package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;

/**
 * <b>A person's keyboard, as a component.</b>
 *
 * <p>Put this on a prefab and mount that prefab on a player with a policy that drives them, and the
 * player's movement is EntityStudio's: the mover simulates locally the tick the key goes down, sends
 * the request upstream, and rolls back if the server disagrees. Take it off and the player is a
 * vanilla player again. That symmetry is the whole reason the milestone was worth doing this way
 * round — "the player" stopped being a special case in the movement code and became a prefab with
 * one more component on it.
 *
 * <p><b>No client imports, on purpose.</b> This holds numbers and produces a request; reading a
 * {@code KeyMapping} is a different job done by a different object on the one side that has a
 * keyboard ({@code client/control/PlayerInputSampler}). That is the same split the rest of the
 * project makes — a component is data plus tick, drawing and per-frame work are separate objects —
 * and it is what lets a dedicated server load a prefab containing this rather than silently
 * dropping the component and everything under it.
 *
 * <p>On a server, or on a client that is not the one this player is sitting at, nothing ever fills
 * it in and {@link #produceInput} contributes nothing. That is correct rather than defensive: the
 * server is told what was pressed over the wire, and another client has no business guessing.
 *
 * <h2>Not persisted, not replicated</h2>
 *
 * <p>None of these fields are annotated, so nothing saves them and nothing sends them. What was
 * pressed a tick ago is not a property of the prefab, and the one place it has to travel — client to
 * server — has a channel of its own ({@code MovePayloads.Input}) carrying the sanitised, sequenced,
 * redundantly-repeated form that a rollback can be indexed by. Replicating it as component state as
 * well would be the same information twice, arriving a tick apart, with nothing saying which is
 * authoritative.
 */
public class PlayerInputComponent extends InputProducerComponent {

    public static final String TYPE = "player_input";

    private float forward;
    private float strafe;
    private float lookYaw;
    private float lookPitch;
    private int flags;

    /**
     * Whether the keyboard was read since this was last produced from.
     *
     * <p>A paused client does not tick the level, so the sampler does not fire, but the mover's tick
     * comes from the entity tick which does not run either — so in the ordinary case the two agree.
     * The flag covers the case they do not: a client that has a mover but no local player yet (world
     * still loading, player respawning) would otherwise produce whatever the last sample was, every
     * tick, and the body would keep walking through the loading screen.
     */
    private boolean fresh;

    @Override
    public String type() {
        return TYPE;
    }

    /**
     * Records what was pressed. Called once per client tick by the sampler, and by nothing else.
     *
     * @param lookYaw where the camera points — <b>the frame {@code forward} and {@code strafe} are
     *                relative to</b>, and the control rotation an aim offset is measured against
     */
    public void sample(float forward, float strafe, float lookYaw, float lookPitch, int flags) {
        this.forward = forward;
        this.strafe = strafe;
        this.lookYaw = lookYaw;
        this.lookPitch = lookPitch;
        this.flags = flags;
        this.fresh = true;
    }

    /** Forgets what was pressed — leaving a world, losing the player, handing control back. */
    public void clear() {
        forward = 0f;
        strafe = 0f;
        flags = 0;
        fresh = false;
    }

    @Override
    public void produceInput(int simTick, MoveIntentBuilder out) {
        if (!fresh) {
            return;
        }
        fresh = false;
        out.look(lookYaw, lookPitch);
        out.move(forward, strafe);
        // the whole mask at once, which is legal because the builder's rule for bits is OR and a
        // released key is simply an absent bit. What turns a release back off is MoveIntent.applyTo,
        // which sets AND clears each flag it knows on the mover — the accumulator is a level, so
        // something has to say "not any more" and the request is the only thing that can
        out.flag(flags, true);
    }
}
