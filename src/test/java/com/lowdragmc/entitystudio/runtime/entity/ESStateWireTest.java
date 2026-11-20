package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.state.ESStateShadow;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The wire form of component state (the disk form is {@code ESStateSaveTest}'s).
 *
 * <p>Everything here is true of an ordered list of components, with no tree, no entity and no server — which is why
 * {@code ESStateWire} takes exactly that. Where the order comes from is {@code ESEntityRuntime}, and it is one loop;
 * what this class has to get right is the framing and the masking, and both fail silently when they are wrong.
 */
class ESStateWireTest {

    /** Two values, so "only the one that moved was sent" is something that can be observed. */
    private static final class Probe extends ESComponent {
        String value;
        int count;

        Probe(String value, int count) {
            this.value = value;
            this.count = count;
        }

        @Override
        public String type() {
            return "probe";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            builder.as(Probe.class)
                    .utf(
                            "value",
                            ESStateField.NET | ESStateField.SAVE,
                            probe -> probe.value,
                            (probe, next) -> probe.value = next)
                    // replicated but not saved, so the two masks are genuinely different
                    .varInt("count", ESStateField.NET, probe -> probe.count, (probe, next) -> probe.count = next);
        }
    }

    /** One that declares nothing, so "only components with something to say take a slot". */
    private static final class Silent extends ESComponent {
        @Override
        public String type() {
            return "silent";
        }
    }

    @Test
    void aFullMessageRoundTripsOntoMatchingSlots() {
        List<ESComponent> sent = List.of(new Probe("x", 1), new Probe("y", 2));
        byte[] message = full(sent);

        Probe a = new Probe("", 0);
        Probe b = new Probe("", 0);
        assertTrue(ESStateWire.apply(List.of(a, b), ESStateBytes.reading(message)), "every slot found a home");
        assertEquals("x", a.value);
        assertEquals(1, a.count);
        assertEquals("y", b.value);
        assertEquals(2, b.count);
    }

    @Test
    void aComponentThatDeclaresNothingReplicatesNothing() {
        assertFalse(new Silent().replicatesState());
        assertFalse(new Silent().persistsState());
        assertTrue(new Probe("x", 1).replicatesState());
    }

    /**
     * The point of the whole exercise: a component that moved one field sends one field (what this replaced sent
     * every field of every component whenever any changed). Asserted on the bytes rather than only on the result,
     * because a message that happened to carry both would still round-trip correctly — it would just cost what it
     * used to.
     */
    @Test
    void onlyTheFieldChangedIsSent() {
        Probe probe = new Probe("start", 7);
        ESStateSchema<ESComponent> schema = probe.stateSchema();
        ESStateShadow shadow = probe.stateShadow(schema);
        ESStateBytes scratch = new ESStateBytes();

        long first = schema.capture(probe, schema.netMask(), shadow, scratch);
        assertEquals(schema.netMask(), first, "nothing has been published, so everything is new");

        assertEquals(
                0L, schema.capture(probe, schema.netMask(), shadow, scratch), "and publishing it again says nothing");

        probe.count = 8;
        long changed = schema.capture(probe, schema.netMask(), shadow, scratch);
        assertEquals(1, Long.bitCount(changed), "one field moved");
        assertEquals("count", schema.field(Long.numberOfTrailingZeros(changed)).name());

        byte[] delta = message(List.of(probe), new long[] {changed}, false);
        Probe receiver = new Probe("untouched", 0);
        assertTrue(ESStateWire.apply(List.of(receiver), ESStateBytes.reading(delta)));
        assertEquals(8, receiver.count, "the field that moved arrived");
        assertEquals("untouched", receiver.value, "and the one that did not was not in the message at all");

        assertTrue(delta.length < full(List.of(probe)).length, "a one-field delta is smaller than the whole component");
    }

    /**
     * A component that is predicting these values refuses the broadcast — and only that slot.
     *
     * <p>A broadcast says "this is how it is" and left the server a round trip ago. A copy that is predicting has
     * already simulated past it, and applying it replaces predicted state with stale state without rolling back and
     * replaying — so the movement mode goes backwards while the position stays where the prediction put it.
     * Corrections are the channel that does the job properly, and they only go to the one copy that is driving.
     *
     * <p>The refusal has to be per slot, which is what the frame length is for: an animation blueprint on the same
     * entity is not predicting anything and must still be told.
     */
    @Test
    void aPredictingComponentRefusesTheBroadcastWithoutBlockingTheSlotAfterIt() {
        var authority = new CharacterMovementComponent();
        authority.settleState();
        authority.state().modeId = MovementModes.WALKING;
        authority.state().block(CharacterMoveBlock.TYPE).land(1f);
        byte[] message = full(List.of(authority, new Probe("told", 1)));

        var mover = new CharacterMovementComponent();
        mover.settleState();
        String predicted = mover.modeId();
        mover.assumeRole(MovementRole.AUTONOMOUS);
        assertFalse(mover.acceptsState());

        Probe alongside = new Probe("", 0);
        ESStateWire.apply(List.of(mover, alongside), ESStateBytes.reading(message));
        assertEquals(predicted, mover.modeId(), "what it predicted was not rolled back under it");
        assertFalse(mover.isGrounded(), "nor was the floor state");
        assertEquals("told", alongside.value, "and the component after it was still told");

        // and when it stops predicting it knows it missed things, then takes them
        mover.assumeRole(MovementRole.SIMULATED);
        assertTrue(
                mover.takeFullStateRequest(),
                "everything decided while it refused was skipped, and a delta will not repeat it");
        assertFalse(mover.takeFullStateRequest(), "asked once");
        assertTrue(mover.acceptsState());
        ESStateWire.apply(List.of(mover, alongside), ESStateBytes.reading(message));
        assertEquals(MovementModes.WALKING, mover.modeId(), "and now it takes what it is told");
        assertTrue(mover.isGrounded());
    }

    /**
     * Identical state must produce identical bytes. Change detection is a comparison against what was last
     * published, so a write that varied — a map iterated in hash order, a float formatted differently — would
     * replicate every entity every tick for ever and nothing would look wrong.
     */
    @Test
    void theSameStateWritesTheSameBytes() {
        assertArrayEquals(
                full(List.of(new Probe("x", 1), new Probe("y", 2))),
                full(List.of(new Probe("x", 1), new Probe("y", 2))));
    }

    @Test
    void aChangedValueChangesTheBytes() {
        assertNotEquals(
                Arrays.toString(full(List.of(new Probe("x", 1)))), Arrays.toString(full(List.of(new Probe("z", 1)))));
    }

    /**
     * A receiver with fewer slots keeps what it can and says it is incomplete.
     *
     * <p>The case that actually happens: a mount arrived, its state was sent, and the tree it belongs to is built on
     * the tick after. Abandoning the whole message at the first missing slot would lose the components that are there,
     * and reporting success would mean the receiver never asks for the rest — so the state would be missing until it
     * changed again.
     */
    @Test
    void aShortSlotListTakesWhatItCanAndReportsIncomplete() {
        byte[] message = full(List.of(new Probe("x", 1), new Probe("y", 2)));

        Probe only = new Probe("", 0);
        assertFalse(
                ESStateWire.apply(List.of(only), ESStateBytes.reading(message)),
                "one slot short, so this copy should ask for the whole thing again");
        assertEquals("x", only.value, "and the slot that was there still got its value");
    }

    /**
     * A component that reads the wrong number of bytes must not shift every slot after it.
     *
     * <p>The length prefix is what stops one component's mistake becoming every later component's.
     * Without it a version skew in one class silently corrupts the rest of the entity.
     */
    @Test
    void aMisreadingComponentCannotShiftTheOnesAfterIt() {
        byte[] message = full(List.of(new Probe("x", 1), new Probe("y", 2)));

        Probe second = new Probe("", 0);
        assertTrue(ESStateWire.apply(List.of(new Greedy(), second), ESStateBytes.reading(message)));
        assertEquals("y", second.value, "the second slot is still framed by its own length");
        assertEquals(2, second.count);
    }

    /** Takes a slot, and then reads none of what it was given. */
    private static final class Greedy extends ESComponent {
        @Override
        public String type() {
            return "greedy";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            builder.as(Greedy.class)
                    .bool("ignored", ESStateField.NET | ESStateField.SAVE, greedy -> false, (greedy, value) -> {});
        }
    }

    // ---- the shape fingerprint, which travels only in a full snapshot ----

    /**
     * A full snapshot written against a shape this build does not share is skipped.
     *
     * <p>The one failure this format can still have is putting one field's bytes into another's, and it is the one it
     * must never have quietly. Client and server run the same build, so a delta needs no self-description — but they
     * do not necessarily load the same classes at the same moment, and a schema built one field short would decode
     * every later field one step out.
     */
    @Test
    void aFullSnapshotAgainstAnotherShapeIsSkippedNotDecoded() {
        byte[] message = full(List.of(new Probe("x", 1)));
        // claim one more field than the reader has: header, slot, length, then fieldCount
        ESStateBytes edit = ESStateBytes.reading(message);
        edit.varInt();
        edit.varInt();
        edit.varInt();
        message[edit.readerIndex()] = (byte) (message[edit.readerIndex()] + 1);

        Probe receiver = new Probe("untouched", 0);
        ESStateWire.apply(List.of(receiver), ESStateBytes.reading(message));
        assertEquals("untouched", receiver.value, "left alone rather than misread");
    }

    // ---- onRep ----

    /** Writes down what it and its neighbour hold whenever its count's onRep runs. */
    private static final class Watcher extends ESComponent {
        int count;
        Probe neighbour;
        boolean throwing;
        boolean refusing;
        final List<String> told = new ArrayList<>();

        Watcher(int count) {
            this.count = count;
        }

        @Override
        public String type() {
            return "watcher";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            builder.as(Watcher.class)
                    .varInt("count", ESStateField.NET, w -> w.count, (w, v) -> w.count = v)
                    .onRep(Watcher::countArrived);
        }

        @Override
        public boolean acceptsState() {
            return !refusing;
        }

        private void countArrived() {
            told.add(count + "/" + (neighbour == null ? "" : neighbour.value));
            if (throwing) {
                throw new IllegalStateException("on purpose");
            }
        }
    }

    @Test
    void anOnRepRunsOnceTheWholeMessageIsIn() {
        byte[] message = full(List.of(new Watcher(3), new Probe("x", 1)));
        Watcher watcher = new Watcher(0);
        watcher.neighbour = new Probe("", 0);
        ESStateWire.apply(List.of(watcher, watcher.neighbour), ESStateBytes.reading(message));
        assertEquals(List.of("3/x"), watcher.told, "the slot after its own was already read");
    }

    @Test
    void anOnRepRunsOnlyWhenTheValueDiffersFromTheCopys() {
        Watcher watcher = new Watcher(3);
        ESStateWire.apply(List.of(watcher), ESStateBytes.reading(full(List.of(new Watcher(3)))));
        assertEquals(List.of(), watcher.told, "a joining copy that already held it");

        ESStateWire.apply(List.of(watcher), ESStateBytes.reading(full(List.of(new Watcher(4)))));
        assertEquals(List.of("4/"), watcher.told);
    }

    @Test
    void anOnRepThatThrowsLeavesTheOthersTheirs() {
        byte[] message = full(List.of(new Watcher(1), new Watcher(2)));
        Watcher first = new Watcher(0);
        first.throwing = true;
        Watcher second = new Watcher(0);
        assertTrue(ESStateWire.apply(List.of(first, second), ESStateBytes.reading(message)));
        assertEquals(List.of("1/"), first.told);
        assertEquals(List.of("2/"), second.told);
    }

    /** A watched value whose onRep reads an owner-only one. */
    private static final class Split extends ESComponent {
        int shown;
        int owned;
        final List<String> told = new ArrayList<>();

        Split(int shown, int owned) {
            this.shown = shown;
            this.owned = owned;
        }

        @Override
        public String type() {
            return "split";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            builder.as(Split.class)
                    .varInt("shown", ESStateField.NET, s -> s.shown, (s, v) -> s.shown = v)
                    .onRep(s -> s.told.add("shown " + s.shown + "/" + s.owned))
                    .varInt("owned", ESStateField.OWNER, s -> s.owned, (s, v) -> s.owned = v)
                    .onRep(s -> s.told.add("owned " + s.owned));
        }
    }

    /** The owner's part of a moment is a message of its own; the onReps wait for both, then run once each. */
    @Test
    void onRepsWaitForTheOwnersPartOfTheSameMoment() {
        List<ESComponent> sent = List.of(new Split(1, 2));
        var schema = sent.get(0).stateSchema();
        byte[] watched = message(sent, new long[] {schema.netMask()}, false);
        byte[] owned = message(sent, new long[] {schema.ownerMask()}, false);

        Split copy = new Split(0, 0);
        ESStateWire.OnReps owed = new ESStateWire.OnReps();
        ESStateWire.apply(List.of(copy), ESStateBytes.reading(watched), ProxyTimeline.NONE, owed);
        ESStateWire.apply(List.of(copy), ESStateBytes.reading(owned), ProxyTimeline.NONE, owed);
        assertEquals(List.of(), copy.told, "nothing until the caller has read it all");
        owed.run();
        assertEquals(List.of("shown 1/2", "owned 2"), copy.told);
        owed.run();
        assertEquals(2, copy.told.size(), "and once");
    }

    @Test
    void aComponentRefusingStateIsNotToldOfIt() {
        Watcher watcher = new Watcher(0);
        watcher.refusing = true;
        ESStateWire.apply(List.of(watcher), ESStateBytes.reading(full(List.of(new Watcher(5)))));
        assertEquals(0, watcher.count);
        assertEquals(List.of(), watcher.told);
    }

    // ---- helpers ----

    private static byte[] full(List<ESComponent> slots) {
        long[] masks = new long[slots.size()];
        for (int i = 0; i < slots.size(); i++) {
            masks[i] = slots.get(i).stateSchema().netMask();
        }
        return message(slots, masks, true);
    }

    private static byte[] message(List<ESComponent> slots, long[] masks, boolean isFull) {
        ESStateBytes out = new ESStateBytes();
        ESStateWire.write(slots, masks, isFull, out);
        return out.toByteArray();
    }
}
