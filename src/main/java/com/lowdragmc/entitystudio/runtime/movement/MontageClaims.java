package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The server's check on a montage's travel a client asked for</b> — kept by a server mover a
 * client drives, and asked nowhere else.
 *
 * <p>A predicted montage's travel rides the request ({@link MontageMoveIntentBlock}) so that both
 * ends start it on the frame the owner did. That is the timing, and it is the client's to give. What
 * is <b>not</b> the client's to give is which montage, how fast and from where: the server plays the
 * same montage under the same prediction key off the play's own RPC, and that play is the authority
 * on all three. So a START is held to it:
 *
 * <ul>
 *   <li>under no key, or a key whose play is another montage — refused;</li>
 *   <li>the rate is always the server play's, and so is how it mixes in ({@link RootMotionMix#mixMode}) — and the
 *       turn is the stricter of the play's and the client's ({@link #held}): a client may lock itself, as an aimed
 *       move does on the client that aimed it, and may not unlock what the server's play locks;</li>
 *   <li>the position has to be within {@link #POSITION_TOLERANCE} of the server play's.</li>
 * </ul>
 *
 * <p>One the server's play does not bear out <b>yet</b> — its RPC not run, its section jump not made —
 * runs on the client's word, no faster than the montage's own pace, for {@link #GRACE_TICKS} at
 * most: borne out by then, it stands; not, the server takes the travel back and stops taking any
 * client's word until a START is borne out on arrival again. A client that sends its play's RPC
 * before its request, as ours do, never waits at all.
 *
 * <p>And a claimed travel may not outlive the play it claims: once the server's play of it has gone
 * — run out, or interrupted by something the server did — the client's CANCEL has
 * {@link #END_GRACE_TICKS} to arrive, and the server takes the travel back itself if it does not.
 */
final class MontageClaims {

    /**
     * How far apart the client's playhead and the server's may be, in seconds of real time — so a
     * play faster than real time is allowed that many more seconds of the montage. The two are apart
     * by however long the request waited in the server's queue, which is four ticks at most.
     */
    static final float POSITION_TOLERANCE = 0.5f;
    /** How long a START may run before the server's own play bears it out, in server ticks. */
    static final int GRACE_TICKS = 10;
    /** How long a claimed travel may outlive the server's play of it, waiting for the client's CANCEL. */
    static final int END_GRACE_TICKS = 20;

    private static final float TICK = 1f / 20f;

    /** Why a client's travel was not run — which the mover says, since nothing else would. */
    enum Refusal {
        /** A START under no prediction key: there is no play to hold it to. */
        NO_KEY,
        /** The server's play under the key is another montage. */
        OTHER_MONTAGE,
        /** Not borne out on arrival, while the server runs nothing on the client's word. */
        UNPROVEN,
        /** No play under the key turned up within {@link #GRACE_TICKS}. */
        NOT_PLAYED,
        /** The play ended and the client's CANCEL did not follow within {@link #END_GRACE_TICKS}. */
        OUTLIVED
    }

    /**
     * What {@link #review} asks the mover to do: take a travel back, or run it from here at this rate,
     * mixed in this way.
     *
     * @param key    the prediction key the travel was claimed under
     * @param reason why it is taken back; null when it is not
     */
    record Action(
            String ref,
            boolean takeBack,
            float position,
            float rate,
            int key,
            @Nullable Refusal reason,
            RootMotionMix mix) {}

    /** What the server is playing under a key — what a claim is held to. */
    record Play(String ref, float position, float rate, RootMotionMix mix) {
        /** A play mixed in the default way. */
        Play(String ref, float position, float rate) {
            this(ref, position, rate, RootMotionMix.DEFAULT);
        }
    }

    /** The server's own plays, by prediction key. */
    @FunctionalInterface
    interface Plays {
        @Nullable
        Play find(int key);
    }

    /** The claim whose travel is running — 0 when none is. */
    private int key;

    private String ref = "";
    private float position;
    private float rate;
    private RootMotionMix mix = RootMotionMix.DEFAULT;
    /** How the client's own START said it mixes in — what the play's is {@link #held} to. */
    private RootMotionMix claimed = RootMotionMix.DEFAULT;

    private boolean pending;
    private int age;
    private int orphaned;
    /** Set once a claim came to nothing; no client's word is run on until one is borne out on arrival. */
    private boolean strict;

    private int confirmed;
    private int rejected;
    private int cancelled;

    @Nullable
    private Refusal refusal;

    /**
     * A START, as the server runs the request carrying it.
     *
     * @return the rate to run its travel at, or NaN to refuse it — {@link #refusal} says why, and
     *         {@link #admittedMix} how it mixes in
     */
    float admit(MontageMoveIntentBlock claim, Plays server) {
        Play play = claim.predictionKey == 0 ? null : server.find(claim.predictionKey);
        if (claim.predictionKey == 0) {
            return refuse(Refusal.NO_KEY);
        }
        if (play != null && !play.ref().equals(claim.montageRef)) {
            return refuse(Refusal.OTHER_MONTAGE);
        }
        if (play != null && agrees(play, claim.startPosition)) {
            begin(claim, play.rate(), held(play.mix(), claim.mix()), false);
            confirmed++;
            strict = false;
            return play.rate();
        }
        if (strict) {
            return refuse(Refusal.UNPROVEN);
        }
        // not borne out yet: on the client's word, no faster than the montage's own pace — and
        // mixed in as it says, until the play turns up to say otherwise (review)
        float provisional = play != null ? play.rate() : Math.max(-1f, Math.min(1f, claim.playRate));
        begin(claim, provisional, play != null ? held(play.mix(), claim.mix()) : claim.mix(), true);
        return provisional;
    }

    /**
     * <b>How a claimed travel mixes in</b>: as the server's play does, turning no more freely than either side says.
     *
     * <p>⚠️ The turn is not simply the play's, because on a client-steered body the play's turn can be made of a
     * decision only the client makes: an aimed move locks its turning on the copy that found something to aim at
     * ({@code SnowSwordExample.movesGraph}'s Set Combo Move Turn), and only the steering client aims (doc 54 §10). Taken as the play has it, the
     * server ran the lunge with the body free to turn while the client ran it locked — measured, the travel restarted a
     * tick behind and the two ends parted (doc 54 §10, 2026-10-25). Locking is the client's to ask; unlocking is not.
     */
    static RootMotionMix held(RootMotionMix play, RootMotionMix claim) {
        return new RootMotionMix(play.mixMode(), stricter(play.turn(), claim.turn()));
    }

    /** The turn that lets the mode turn the body least: locked, then the mover's own rule, then allowed. */
    private static RootMotionTurn stricter(RootMotionTurn a, RootMotionTurn b) {
        return strictness(a) >= strictness(b) ? a : b;
    }

    private static int strictness(RootMotionTurn turn) {
        return switch (turn) {
            case LOCKED -> 2;
            case MOVER_SETTING -> 1;
            case ALLOWED -> 0;
        };
    }

    /** How the START {@link #admit} last let through mixes in — the server play's, or the client's word while it waits. */
    RootMotionMix admittedMix() {
        return mix;
    }

    private float refuse(Refusal why) {
        rejected++;
        refusal = why;
        return Float.NaN;
    }

    /** Why the last START {@link #admit} refused was refused; null before any was. */
    @Nullable
    Refusal refusal() {
        return refusal;
    }

    private void begin(MontageMoveIntentBlock claim, float runningRate, RootMotionMix runningMix, boolean waiting) {
        key = claim.predictionKey;
        ref = claim.montageRef;
        position = claim.startPosition;
        rate = runningRate;
        mix = runningMix;
        claimed = claim.mix();
        pending = waiting;
        age = 0;
        orphaned = 0;
    }

    /** The client ended the travel it named ({@code ""} for whatever is running) — nothing left to hold it to. */
    void forget(String cancelled) {
        if (key != 0 && (cancelled == null || cancelled.isEmpty() || cancelled.equals(ref))) {
            key = 0;
        }
    }

    /**
     * Once a server tick, after the requests have run.
     *
     * @param running whether the body still carries the travel of the montage named
     * @return what to do about the claimed travel, or null for nothing
     */
    @Nullable
    Action review(Plays server, Predicate<String> running) {
        if (key == 0) {
            return null;
        }
        if (!running.test(ref)) {
            key = 0; // ran out, or ended by a request: nothing to hold to account
            return null;
        }
        Play play = server.find(key);
        age++;
        if (pending) {
            float travelled = position + age * TICK * rate;
            if (play != null && play.ref().equals(ref) && agrees(play, travelled)) {
                pending = false;
                confirmed++;
                RootMotionMix played = held(play.mix(), claimed);
                if (play.rate() != rate || !played.equals(mix)) {
                    // Borne out at another pace, or mixed in another way, than it ran at: on from where the travel
                    // has got to, as the play has it. ⚠️ The travel's place, not the play's: the play runs on this
                    // side's clock and started when its RPC was read, a tick or two after the request that started
                    // the travel — re-anchored there, the server's travel ran that far behind the client's for the
                    // rest of the montage (doc 54 §10). Where the travel has got to at the play's pace is where the
                    // client's is, which ran at it from the start; the mover reads it off the travel itself.
                    float from = position + age * TICK * play.rate();
                    rate = play.rate();
                    mix = played;
                    return new Action(ref, false, from, rate, key, null, mix);
                }
                return null;
            }
            if (play != null && !play.ref().equals(ref)) {
                return takeBack(Refusal.OTHER_MONTAGE);
            }
            if (age > GRACE_TICKS) {
                return takeBack(Refusal.NOT_PLAYED);
            }
            return null;
        }
        if (play == null) {
            if (++orphaned > END_GRACE_TICKS) {
                return takeBack(Refusal.OUTLIVED);
            }
        } else {
            orphaned = 0;
        }
        return null;
    }

    private static boolean agrees(Play play, float claimed) {
        return Math.abs(play.position() - claimed) <= POSITION_TOLERANCE * Math.max(1f, Math.abs(play.rate()));
    }

    private Action takeBack(Refusal why) {
        cancelled++;
        strict = true;
        Action action = new Action(ref, true, 0f, 0f, key, why, mix);
        key = 0;
        return action;
    }

    int confirmed() {
        return confirmed;
    }

    int rejected() {
        return rejected;
    }

    int cancelled() {
        return cancelled;
    }
}
