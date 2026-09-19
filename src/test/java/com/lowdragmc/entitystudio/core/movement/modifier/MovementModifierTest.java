package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The modifier channel's rules</b>, each one stated as the thing that would break without it.
 */
class MovementModifierTest {

    private static final float DT = 1f / 20f;

    private static MovementModifier.Context contextFor(MoveState state) {
        return () -> state;
    }

    /** Runs one tick of the group: flush, then derive. */
    private static MoveSettings tick(MoveState state, MoveSettings authored, MoveSettings into) {
        state.modifiers.flush(DT, contextFor(state));
        state.modifiers.deriveSettings(authored, into, state);
        return into;
    }

    // ---- the central claim: settings are derived, never written ----

    /**
     * ⭐⭐⭐ <b>The authored settings are never touched, so a modifier needs no cleanup.</b>
     *
     * <p>This is the one difference from Unreal worth having. Unreal writes the mover's properties
     * on start and restores them from the class default object on end; that is state a rollback
     * cannot undo, so a correction rewinding past an {@code OnStart} leaves the body permanently
     * modified. Deriving means "stopped being applied" IS the cleanup.
     */
    @Test
    void theAuthoredSettingsAreNeverWritten() {
        MoveState state = new MoveState();
        MoveSettings authored = new MoveSettings();
        MoveSettings derived = new MoveSettings();
        float wasSpeed = authored.maxWalkSpeed;

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 1f));
        tick(state, authored, derived);

        assertEquals(wasSpeed * 0.5f, derived.maxWalkSpeed, 1e-4f, "the derived copy is slowed");
        assertEquals(wasSpeed, authored.maxWalkSpeed, 1e-4f,
                "and the authored settings are exactly as the author left them");

        // and when it is gone, deriving again simply produces the authored values
        state.modifiers.clear();
        state.modifiers.deriveSettings(authored, derived, state);
        assertEquals(wasSpeed, derived.maxWalkSpeed, 1e-4f, "no cleanup was needed anywhere");
    }

    /** Acceleration and braking move with the speed, or the slow reads as applying to the wrong thing. */
    @Test
    void aSlowScalesHowQuicklyTheSpeedIsReachedToo() {
        MoveState state = new MoveState();
        MoveSettings authored = new MoveSettings();
        MoveSettings derived = new MoveSettings();
        float wasAccel = authored.acceleration;
        float wasBraking = authored.braking;

        state.modifiers.queue(ScaledSpeedModifier.of(0.25f, 1f));
        tick(state, authored, derived);

        assertEquals(wasAccel * 0.25f, derived.acceleration, 1e-3f);
        assertEquals(wasBraking * 0.25f, derived.braking, 1e-3f);
    }

    // ---- lifetimes ----

    /**
     * ⚠️ A queued modifier becomes active at the start of the NEXT tick, never part-way through
     * the one that queued it — otherwise it would apply to some substeps of a tick and not others,
     * and which ones would depend on how the tick happened to be divided.
     */
    @Test
    void aQueuedModifierStartsOnTheNextTick() {
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 10f));
        assertEquals(0, state.modifiers.activeCount(), "not active the moment it is queued");
        assertEquals(1, state.modifiers.queuedCount());

        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, state.modifiers.activeCount(), "active from the next tick");
        assertEquals(0, state.modifiers.queuedCount());
    }

    /** A duration expires it, and the tick it expires on is one it no longer applies to. */
    @Test
    void aDurationEndsIt() {
        MoveState state = new MoveState();
        MoveSettings authored = new MoveSettings();
        MoveSettings derived = new MoveSettings();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 3 * DT));

        for (int i = 0; i < 3; i++) {
            tick(state, authored, derived);
            assertEquals(1, state.modifiers.activeCount(), "still running at tick " + i);
            assertNotEquals(authored.maxWalkSpeed, derived.maxWalkSpeed, 1e-4f);
        }
        tick(state, authored, derived);
        assertEquals(0, state.modifiers.activeCount(), "gone once its duration is up");
        assertEquals(authored.maxWalkSpeed, derived.maxWalkSpeed, 1e-4f,
                "and the settings are the authored ones again");
    }

    /** Unreal's "0 means exactly one tick". */
    @Test
    void aZeroDurationAppliesForExactlyOneTick() {
        MoveState state = new MoveState();
        MoveSettings authored = new MoveSettings();
        MoveSettings derived = new MoveSettings();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 0f));

        tick(state, authored, derived);
        assertEquals(1, state.modifiers.activeCount(), "it gets its one tick");
        assertEquals(authored.maxWalkSpeed * 0.5f, derived.maxWalkSpeed, 1e-4f);

        tick(state, authored, derived);
        assertEquals(0, state.modifiers.activeCount(), "and only one");
    }

    /** A negative duration never expires — it has to be cancelled. */
    @Test
    void aNegativeDurationLastsUntilCancelled() {
        MoveState state = new MoveState();
        MoveSettings authored = new MoveSettings();
        MoveSettings derived = new MoveSettings();
        int handle = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f));

        for (int i = 0; i < 100; i++) {
            tick(state, authored, derived);
        }
        assertEquals(1, state.modifiers.activeCount(), "five seconds later it is still there");

        assertTrue(state.modifiers.cancel(handle));
        tick(state, authored, derived);
        assertEquals(0, state.modifiers.activeCount());
        assertEquals(authored.maxWalkSpeed, derived.maxWalkSpeed, 1e-4f);
    }

    // ---- handles and tags ----

    @Test
    void aHandleCancelsExactlyItsOwn() {
        MoveState state = new MoveState();
        int slow = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("slow"));
        int other = state.modifiers.queue(ScaledSpeedModifier.of(2f, -1f).tagged("haste"));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(2, state.modifiers.activeCount());

        assertTrue(state.modifiers.cancel(slow));
        assertEquals(1, state.modifiers.activeCount(), "the other one is untouched");
        assertFalse(state.modifiers.cancel(slow), "and cancelling it twice is not an error");
        assertTrue(state.modifiers.cancel(other));
    }

    @Test
    void aTagCancelsEveryModifierCarryingIt() {
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("curse"));
        state.modifiers.queue(ScaledSpeedModifier.of(2f, -1f).tagged("blessing"));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(2, state.modifiers.activeCount());

        assertTrue(state.modifiers.cancelByTag("curse"));
        assertEquals(1, state.modifiers.activeCount(), "only the blessing is left");
        assertFalse(state.modifiers.cancelByTag("nosuch"));
    }

    /**
     * ⚠️ One per kind is Unreal's rule and its own note admits the limitation. Ours narrows it by
     * tag, so two different slows both apply and two copies of the same one do not stack.
     */
    @Test
    void theSameModifierDoesNotStackButADifferentOneDoes() {
        MoveState state = new MoveState();
        MoveSettings authored = new MoveSettings();
        MoveSettings derived = new MoveSettings();

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("mud"));
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("mud"));
        tick(state, authored, derived);
        assertEquals(1, state.modifiers.activeCount(), "the second copy of the same slow is dropped");
        assertEquals(authored.maxWalkSpeed * 0.5f, derived.maxWalkSpeed, 1e-4f);

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("wound"));
        tick(state, authored, derived);
        assertEquals(2, state.modifiers.activeCount(), "a different one is a different modifier");
        assertEquals(authored.maxWalkSpeed * 0.25f, derived.maxWalkSpeed, 1e-4f,
                "and two of them compose");
    }

    // ---- start and end events ----

    /** They fire once each, and an end fires however the modifier left. */
    @Test
    void startAndEndFireOnceEach() {
        MoveState state = new MoveState();
        int[] starts = {0};
        int[] ends = {0};
        state.modifiers.queue(new CountingModifier(starts, ends, 2 * DT));

        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, starts[0]);
        assertEquals(0, ends[0]);
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, starts[0], "start does not fire again");
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, ends[0], "and it ended exactly once");
    }

    /** A cancelled modifier ends too, on the next flush — a frame it can be presented in. */
    @Test
    void aCancelledModifierStillEnds() {
        MoveState state = new MoveState();
        int[] starts = {0};
        int[] ends = {0};
        int handle = state.modifiers.queue(new CountingModifier(starts, ends, -1f));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, starts[0]);

        state.modifiers.cancel(handle);
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, ends[0], "cancelling is one of the ways it ends");
    }

    /** A modifier cancelled before it ever started never started, so it never ends either. */
    @Test
    void oneCancelledBeforeItStartedNeverFires() {
        MoveState state = new MoveState();
        int[] starts = {0};
        int[] ends = {0};
        int handle = state.modifiers.queue(new CountingModifier(starts, ends, -1f));
        assertTrue(state.modifiers.cancel(handle));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(0, starts[0]);
        assertEquals(0, ends[0]);
    }

    // ---- the wire ----

    /**
     * ⚠️⚠️ <b>Both lists travel.</b> A modifier queued on the tick a snapshot was taken has not
     * started yet, and a replay that dropped it would start a tick the original did not — which is
     * a prediction mismatch that only shows up when somebody is slowed at the exact wrong moment.
     */
    @Test
    void bothListsSurviveTheWireWithTheirClocks() {
        MovementModifiers.bootstrap();
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 5f).tagged("mud"));
        state.modifiers.flush(DT, contextFor(state));          // that one is now active
        state.modifiers.queue(ScaledSpeedModifier.of(2f, -1f).tagged("haste"));   // still queued

        ESStateBytes out = new ESStateBytes(128);
        state.modifiers.write(out);
        MovementModifierGroup back = new MovementModifierGroup();
        back.read(ESStateBytes.reading(out.toByteArray()));

        assertEquals(1, back.activeCount(), "the active one arrived");
        assertEquals(1, back.queuedCount(), "and so did the one that had not started");
        MovementModifier arrived = back.activeAt(0);
        assertTrue(arrived instanceof ScaledSpeedModifier scaled && "mud".equals(scaled.tag));
        assertEquals(DT, arrived.elapsed, 1e-5f, "with its clock, not reset to zero");
        assertEquals(5f, arrived.duration, 1e-5f);
    }

    /** A copy is deep — a snapshot that shared modifiers with the live state would not roll back. */
    @Test
    void aCopyIsDeep() {
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f));
        state.modifiers.flush(DT, contextFor(state));

        MovementModifierGroup snapshot = new MovementModifierGroup();
        snapshot.copyFrom(state.modifiers);
        ((ScaledSpeedModifier) state.modifiers.activeAt(0)).speedScale = 0.1f;

        assertEquals(0.5f, ((ScaledSpeedModifier) snapshot.activeAt(0)).speedScale, 1e-4f,
                "the snapshot kept its own");
    }

    /**
     * ⭐⭐⭐ <b>Two states that differ only in their modifiers are not the same state.</b>
     *
     * <p>{@code MoveState.matches} is what decides whether a replay reproduced a tick, and so
     * whether a correction is needed. This was missed once — {@code copyFrom} was taught about
     * modifiers and {@code matches} was not — and the consequence is the quiet kind: a client
     * carrying a slow the server does not compares as <b>identical</b>, no correction is ever
     * sent, and the body runs at the wrong speed for as long as the modifier lasts.
     */
    @Test
    void aStateDifferingOnlyInItsModifiersIsNotAMatch() {
        MoveState plain = new MoveState();
        MoveState slowed = new MoveState();
        assertTrue(plain.matches(slowed), "two fresh states are the same");

        slowed.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("mud"));
        assertFalse(plain.matches(slowed), "a queued modifier is already a difference");

        plain.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("mud"));
        assertTrue(plain.matches(slowed), "and the same one on both sides is not");

        // the clock counts too: one that will expire a tick earlier is a different state
        plain.modifiers.flush(DT, contextFor(plain));
        assertFalse(plain.matches(slowed), "different elapsed is a difference");
    }

    /**
     * ⚠️ But a handle is not part of the comparison. Handles are minted locally, so the same
     * modifier legitimately has different ones on each machine — comparing them would report a
     * mismatch on every tick and correct for ever.
     */
    @Test
    void handlesAreNotPartOfTheComparison() {
        MoveState left = new MoveState();
        MoveState right = new MoveState();
        // drive one group's handle counter forward so the two mint different numbers
        right.modifiers.queue(ScaledSpeedModifier.of(1f, -1f).tagged("throwaway"));
        right.modifiers.cancelByTag("throwaway");

        left.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("mud"));
        right.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("mud"));
        assertNotEquals(left.modifiers.queuedCount(), 0);
        assertTrue(left.matches(right),
                "the same modifier with a different local handle is still the same modifier");
    }

    /**
     * ⭐⭐⭐ <b>A handle survives a rollback re-queue, or the debuff cannot be removed.</b>
     *
     * <p>The rollback case, which is the one Unreal's {@code OverwriteHandleIfInvalid} exists for:
     * a replay restores a modifier from a snapshot, and a snapshot does <b>not</b> carry the local
     * handle — handles are minted per machine. The client then re-queues its own copy, flush finds
     * the restored one already active, and unless the handle changes hands there the caller's
     * handle matches nothing for ever. {@code cancelModifier} returns false and the slow is
     * permanent.
     *
     * <p>⚠️ The mechanism was written, commented with Unreal's own reasoning, and had <b>zero
     * callers</b> outside {@code copy()} — found by an audit, not by a test. Hence this one.
     */
    @Test
    void aHandleIsHandedOverWhenAnEquivalentIsAlreadyRunning() {
        MoveState state = new MoveState();

        // as if restored from an authority snapshot: active, and with no local handle
        MovementModifierGroup restored = new MovementModifierGroup();
        restored.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("mud"));
        restored.flush(DT, contextFor(state));
        ESStateBytes wire = new ESStateBytes(64);
        restored.write(wire);
        state.modifiers.read(ESStateBytes.reading(wire.toByteArray()));
        assertEquals(1, state.modifiers.activeCount());
        assertEquals(MovementModifier.NO_HANDLE, state.modifiers.activeAt(0).handle(),
                "a modifier off the wire has no local handle — that is the premise");

        // the client re-queues its own during the replay and keeps the handle it was given
        int mine = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged("mud"));
        assertNotEquals(MovementModifier.NO_HANDLE, mine);
        state.modifiers.flush(DT, contextFor(state));

        assertEquals(1, state.modifiers.activeCount(), "still only one — it did not stack");
        assertEquals(mine, state.modifiers.activeAt(0).handle(),
                "and the running one answers to the handle the caller is holding");
        assertTrue(state.modifiers.cancel(mine), "so the caller can actually cancel it");
    }

    /** ⚠️ A count read off a packet is a number an attacker chooses. */
    @Test
    void theGroupRefusesMoreThanItsLimit() {
        MoveState state = new MoveState();
        for (int i = 0; i < MovementModifierGroup.MAX_MODIFIERS + 5; i++) {
            state.modifiers.queue(ScaledSpeedModifier.of(0.9f, -1f).tagged("t" + i));
        }
        assertEquals(MovementModifierGroup.MAX_MODIFIERS, state.modifiers.queuedCount());
        assertEquals(MovementModifier.NO_HANDLE,
                state.modifiers.queue(ScaledSpeedModifier.of(0.9f, -1f).tagged("one more")),
                "and the one past the limit says so rather than being silently dropped");
    }

    /** Counts its own start and end, so the event rules can be stated. */
    private static final class CountingModifier extends MovementModifier {
        static final MovementModifierType<CountingModifier> TYPE =
                MovementModifiers.register("es:test/counting",
                        () -> new CountingModifier(new int[1], new int[1], 0f));

        private final int[] starts;
        private final int[] ends;

        CountingModifier(int[] starts, int[] ends, float duration) {
            this.starts = starts;
            this.ends = ends;
            this.duration = duration;
        }

        @Override
        public MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(MoveSettings settings, MoveState state) {
        }

        @Override
        public void onStart(Context context) {
            starts[0]++;
        }

        @Override
        public void onEnd(Context context) {
            ends[0]++;
        }

        @Override
        public void write(com.lowdragmc.entitystudio.core.state.ESStateOut out) {
        }

        @Override
        public void read(com.lowdragmc.entitystudio.core.state.ESStateIn in) {
        }

        @Override
        public MovementModifier copy() {
            CountingModifier copy = new CountingModifier(starts, ends, duration);
            copy.elapsed = elapsed;
            copy.adoptHandleIfUnset(handle());
            return copy;
        }
    }
}
