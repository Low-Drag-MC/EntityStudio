package com.lowdragmc.entitystudio.core.movement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * <b>Which of a body's request fields are held back</b> — "no jumping, no crouching, no walking for the length of this
 * swing". A field locked here is taken out of every request the body's producers gather, whoever wrote it: the
 * player's keys, a path follower, a script writing the request.
 *
 * <p>Any field a block declared {@linkplain MoveInputField#lockable() lockable}, so a button another mod's block adds
 * is lockable with nothing written for it — an Input Lock Window lists it beside Jump.
 *
 * <h2>Locks stack</h2>
 *
 * <p>Per field, a count, as Unreal's {@code AController::SetIgnoreMoveInput} counts
 * ({@code Controller.cpp:175-178}): each lock needs its own release, so two windows over the same span compose and the
 * one that ends first does not free the other's.
 *
 * <h2>⚠️ Where it bites: the request, on the side that makes it</h2>
 *
 * <p>Applied as the request is gathered ({@link #clearLockedIn}), after every producer has written — which for a
 * player is their own client, and so is what goes on the wire: the server replays what it is sent and never applies
 * locks of its own to it, as it applies none of the controller's ({@code MovementComponent.gatherInput}). What reaches
 * a mover around its producers — a Java call to {@code addInputVector}, a flag held by {@code /es hold} — is not a
 * request and is not held back, as Unreal's {@code bForce} goes past {@code IsMoveInputIgnored}.
 *
 * <h2>A press held through a lock waits for its release</h2>
 *
 * <p>A jump is held, and the simulation takes the press from the held bit going up ({@link CharacterIntentBlock#JUMP}).
 * Let go of while still held, a jump pressed in the middle of a swing would fire the tick the swing's lock ended — a
 * jump nobody pressed then. So a {@linkplain MoveInputField#waitsForRelease() press} still down when its last lock
 * goes stays held back until it comes up once, Enhanced Input's {@code bIgnoreAllPressedKeysUntilRelease} for one key.
 * A level — a crouch held — comes back at once.
 *
 * <p>Not persisted, not replicated: each side's windows take and give back their own.
 */
public final class MoveInputLocks {

    private final List<MoveInputField> fields = new ArrayList<>(4);
    private int[] counts = new int[4];
    /** Buttons whose last lock went while they may still be down — held back until a request has them up. */
    private final List<MoveInputField> untilReleased = new ArrayList<>(2);

    /**
     * Takes a lock on {@code field}, or gives one back. Giving back a lock that was never taken does nothing — the count
     * stays at zero, as Unreal's {@code Max(…, 0)} keeps it.
     *
     * @throws IllegalArgumentException for a field that is not {@linkplain MoveInputField#lockable() lockable}: a lock
     *                                  that would take nothing out would read as a lock that works
     */
    public void lock(MoveInputField field, boolean on) {
        if (!field.lockable()) {
            throw new IllegalArgumentException(
                    field.qualifiedId() + " cannot be locked: its block gave no way to " + "take it out of a request");
        }
        int at = fields.indexOf(field);
        if (on) {
            if (at < 0) {
                at = fields.size();
                fields.add(field);
                if (at >= counts.length) {
                    counts = Arrays.copyOf(counts, counts.length * 2);
                }
                counts[at] = 0;
            }
            counts[at]++;
            untilReleased.remove(field);
        } else if (at >= 0 && --counts[at] <= 0) {
            int last = fields.size() - 1;
            fields.set(at, fields.get(last));
            counts[at] = counts[last];
            fields.remove(last);
            if (field.waitsForRelease()) {
                untilReleased.add(field);
            }
        }
    }

    /** Whether anything holds a lock on {@code field}. */
    public boolean isLocked(MoveInputField field) {
        return fields.contains(field);
    }

    /** How many locks {@code field} has — for the debugger: "locked twice, released once" is a stuck body. */
    public int count(MoveInputField field) {
        int at = fields.indexOf(field);
        return at < 0 ? 0 : counts[at];
    }

    /** Whether nothing is locked or waiting for a release — the gather's one branch on a body nobody is holding. */
    public boolean isEmpty() {
        return fields.isEmpty() && untilReleased.isEmpty();
    }

    /** Whether {@code field} is a button whose lock has gone and that is held back until it is let go of. */
    public boolean isWaitingForRelease(MoveInputField field) {
        return untilReleased.contains(field);
    }

    /** The fields locked now, in the order they were first locked. A copy. */
    public List<MoveInputField> locked() {
        return List.copyOf(fields);
    }

    /** Frees every lock on every field, however many were taken, and every button waiting for its release. */
    public void reset() {
        fields.clear();
        untilReleased.clear();
    }

    /**
     * Takes every locked field out of what {@code out} has gathered, and every button still down since its lock went —
     * see the class note for where this is called.
     */
    public void clearLockedIn(MoveIntentBuilder out) {
        for (int i = 0; i < fields.size(); i++) {
            out.clear(fields.get(i));
        }
        for (int i = untilReleased.size() - 1; i >= 0; i--) {
            MoveInputField button = untilReleased.get(i);
            MoveIntentBlock block = out.peek(button.block());
            if (block != null && Boolean.TRUE.equals(button.read(block)[0])) {
                out.clear(button);
            } else {
                untilReleased.remove(i);
            }
        }
    }
}
