package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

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
 *   <li>the rate is always the server play's;</li>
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
     * What {@link #review} asks the mover to do: take a travel back, or run it from here at this rate.
     *
     * @param key    the prediction key the travel was claimed under
     * @param reason why it is taken back; null when it is not
     */
    record Action(String ref, boolean takeBack, float position, float rate, int key, @Nullable Refusal reason) {
    }

    /** What the server is playing under a key — the three things a claim is held to. */
    record Play(String ref, float position, float rate) {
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
     * @return the rate to run its travel at, or NaN to refuse it — {@link #refusal} says why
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
            begin(claim, play.rate(), false);
            confirmed++;
            strict = false;
            return play.rate();
        }
        if (strict) {
            return refuse(Refusal.UNPROVEN);
        }
        // not borne out yet: on the client's word, no faster than the montage's own pace
        float provisional = play != null ? play.rate() : Math.max(-1f, Math.min(1f, claim.playRate));
        begin(claim, provisional, true);
        return provisional;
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

    private void begin(MontageMoveIntentBlock claim, float runningRate, boolean waiting) {
        key = claim.predictionKey;
        ref = claim.montageRef;
        position = claim.startPosition;
        rate = runningRate;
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
            key = 0;   // ran out, or ended by a request: nothing to hold to account
            return null;
        }
        Play play = server.find(key);
        age++;
        if (pending) {
            if (play != null && play.ref().equals(ref) && agrees(play, position + age * TICK * rate)) {
                pending = false;
                confirmed++;
                if (play.rate() != rate) {
                    // borne out at another pace than it ran at: from here, at the play's
                    rate = play.rate();
                    return new Action(ref, false, play.position(), rate, key, null);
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
        Action action = new Action(ref, true, 0f, 0f, key, why);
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
