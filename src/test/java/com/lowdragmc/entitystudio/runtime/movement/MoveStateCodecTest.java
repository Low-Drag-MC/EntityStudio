package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A correction has to arrive as the state the authority was actually in.
 *
 * <p>The interesting cases are the absences: a block the sender never allocated, a block the receiver has but the
 * sender does not. Both are silent when got wrong, and both change what the replay after the correction computes.
 * Every field is written every time, so a block the sender never allocated writes its defaults, which is what
 * {@link MoveState#matches} means by a missing slot; there is no separate "absent block is cleared" rule.
 */
class MoveStateCodecTest {

    private static MoveState walking() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        state.velocity.set(1.5f, -0.25f, 3.75f);
        // non-zero on purpose: a facing of zero round-trips perfectly through a codec that never wrote it
        state.yaw = -117.5f;
        state.pitch = 12.25f;
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        legs.grounded = true;
        legs.groundNormal.set(0f, 1f, 0f);
        legs.crouching = true;
        legs.airTicks = 7;
        legs.jumpWasHeld = true;
        return state;
    }

    /** A mover of the given kind, holding {@code state}. The codec is about a kind of mover now. */
    private static CharacterMovementComponent legged(MoveState state) {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.state().copyFrom(state);
        return mover;
    }

    @Test
    void aStateSurvivesTheRoundTripExactly() {
        MoveState sent = walking();

        CharacterMovementComponent receiver = new CharacterMovementComponent();
        assertTrue(MoveStateCodec.read(MoveStateCodec.write(legged(sent)), receiver, receiver.state()));
        MoveState received = receiver.state();

        assertTrue(received.matches(sent), "a correction must arrive as the state that was sent");
        assertEquals(MovementModes.WALKING, received.modeId);
        assertTrue(received.block(CharacterMoveBlock.TYPE).crouching);
    }

    /**
     * The fields a watcher never sees still travel here. {@code airTicks} and {@code jumpWasHeld} carry no
     * {@code NET} flag (one changes every airborne tick, the other is an edge detector for an input a watcher does not
     * have), but a replay must reproduce both or diverge on the first jump after a correction. That is why the two
     * channels ask the same schema for different masks.
     */
    @Test
    void aCorrectionCarriesTheFieldsAWatcherIsNotSent() {
        MoveState sent = walking();
        CharacterMovementComponent receiver = new CharacterMovementComponent();
        MoveStateCodec.read(MoveStateCodec.write(legged(sent)), receiver, receiver.state());
        MoveState received = receiver.state();

        CharacterMoveBlock legs = received.block(CharacterMoveBlock.TYPE);
        assertEquals(7, legs.airTicks, "not replicated to watchers, but a replay needs it");
        assertTrue(legs.jumpWasHeld, "likewise the jump edge");

        var schema = new CharacterMovementComponent().moveStateSchema();
        assertEquals(0L, schema.netMask() & ~schema.allMask());
        assertTrue(
                Long.bitCount(schema.netMask()) < Long.bitCount(schema.allMask()),
                "a watcher is genuinely told less than a replay needs");
    }

    /**
     * Where the body is, how fast it goes and which way it points are all broadcast, one frame's of each.
     *
     * <p>A watching client draws the body as the server had it at a frame of its timeline ({@code ProxyTimeline}),
     * and vanilla's position and motion packets cannot be that frame's: they leave before the entity ticks, every
     * second or third tick, with no frame on them. So location, the platform it is measured against and velocity
     * travel with the rest.
     *
     * <p>Vanilla broadcasts {@code yRot}, where the entity is looking; the body angle {@code yBodyRot} is not
     * replicated, and each client re-derives it from the travel it watches, which is what makes a strafing character
     * face its travel direction on every screen but its own. Roll has no home on an entity at all.
     */
    @Test
    void theBodysFrameIsBroadcastWhole() {
        MoveState sent = walking();
        sent.roll = -31.5f;
        CharacterMovementComponent target = new CharacterMovementComponent();
        MoveStateCodec.read(MoveStateCodec.write(legged(sent)), target, target.state());
        MoveState received = target.state();
        assertTrue(received.velocity.equals(sent.velocity, 0f));
        assertEquals(sent.yaw, received.yaw, 0f);
        assertEquals(sent.pitch, received.pitch, 0f);
        assertEquals(sent.roll, received.roll, 0f, "the axis nothing else in the game carries");

        var schema = new CharacterMovementComponent().moveStateSchema();
        int found = 0;
        for (int i = 0; i < schema.size(); i++) {
            String name = schema.field(i).name();
            boolean net = (schema.netMask() & (1L << i)) != 0;
            switch (name) {
                case "velocity", "location", "movementBase" -> {
                    found++;
                    assertTrue(
                            net,
                            name + " is part of the frame a watcher draws, and vanilla's "
                                    + "copy of it is a frame older than the rest");
                }
                case "yaw", "pitch", "roll" -> {
                    found++;
                    assertTrue(
                            net,
                            name + " is the BODY's, and vanilla broadcasts no body angle — "
                                    + "a watcher that is not told it has to guess, and guessing is what this "
                                    + "replaces");
                }
                default -> {}
            }
        }
        assertEquals(6, found, "the schema must still contain the six fields this is about");
    }

    /** A mover that never needed a block is told the block's defaults, not somebody else's state. */
    @Test
    void aBlockNobodyAllocatedArrivesAsItsDefaults() {
        MoveState bare = new MoveState();
        bare.modeId = "test:hover";

        CharacterMovementComponent target = new CharacterMovementComponent();
        MoveStateCodec.read(MoveStateCodec.write(legged(bare)), target, target.state());
        MoveState received = target.state();
        CharacterMoveBlock legs = received.peek(CharacterMoveBlock.TYPE);
        assertTrue(legs == null || !legs.grounded);
        assertTrue(received.matches(bare), "and it compares equal to the state that was sent");
    }

    /**
     * A block the sender does not have clears the one the receiver does. Leaving the receiver's own block standing
     * reconstructs a state the authority was never in (legs still grounded, a jump budget still spent), and the replay
     * from it diverges immediately; every other assertion here would still pass.
     */
    @Test
    void aBlockTheSenderLacksIsClearedNotKept() {
        MoveState bare = new MoveState();
        bare.modeId = "test:hover";

        CharacterMovementComponent target = legged(walking());
        assertTrue(target.state().block(CharacterMoveBlock.TYPE).grounded, "set up grounded");

        // The sender is a legged mover too that never allocated the block. A sender of another kind would be a
        // different shape the digest refuses, a different property asserted below.
        MoveStateCodec.read(MoveStateCodec.write(legged(bare)), target, target.state());

        CharacterMoveBlock legs = target.state().peek(CharacterMoveBlock.TYPE);
        assertTrue(legs == null || !legs.grounded, "the receiver kept a state the sender never had");
        assertTrue(legs == null || !legs.crouching);
    }

    /**
     * A block registered after a mover's schema was built invalidates it; this is why the schema is cached against a
     * generation rather than in a {@code static final}. A block registers when its declaring class is first loaded (a
     * third party's mode, the first time anything touches it), changing the shape every mover of that kind describes.
     * A mover holding the older schema keeps writing it, so every correction after that is refused for a shape
     * mismatch while the mover, the block and the asset all look correct.
     *
     * <p>The block registered here is a third party's, declared in this file, and one the mover keeps: otherwise the
     * rebuilt schema equals the stale one and a cache that never noticed would pass (an earlier version of this test
     * let the mutation deleting the generation check survive that way).
     */
    @Test
    void aBlockRegisteredLaterInvalidatesAMoversSchema() {
        // The schema is built and cached before the block exists, and keeps it only once the mode names it: the
        // closest one machine gets to "another mod's class loaded halfway through the session".
        LateBlockMover mover = new LateBlockMover();
        int before = mover.moveStateSchema().size();
        assertTrue(
                fieldNames(mover.moveStateSchema()).stream().noneMatch(n -> n.startsWith("estest:late.")),
                "nothing describes the block yet: " + fieldNames(mover.moveStateSchema()));

        LateMode.keepsTheBlock = true;
        LateBlock.register();

        assertTrue(
                mover.moveStateSchema().size() > before,
                "the mover's shape has to grow by the block it keeps, was " + before + " and is "
                        + mover.moveStateSchema().size());
        assertTrue(
                fieldNames(mover.moveStateSchema()).stream().anyMatch(n -> n.startsWith("estest:late.")),
                "and the new block's fields are in it: " + fieldNames(mover.moveStateSchema()));
    }

    /** A block whose class is loaded on demand: the shape of a third party's, and why the registry has a generation. */
    static final class LateBlock implements MoveStateBlock {

        static final ESStateSchema<LateBlock> SCHEMA = ESStateSchema.<LateBlock>builder()
                .bool("charged", ESStateField.NET, b -> b.charged, (b, v) -> b.charged = v)
                .build();

        static final MoveStateBlockType<LateBlock> TYPE =
                MoveStateBlocks.register("estest:late", LateBlock::new, SCHEMA);

        /** Forces this class to initialise, which is what registers it. */
        static void register() {}

        boolean charged;

        @Override
        public void copyFrom(MoveStateBlock other) {
            charged = ((LateBlock) other).charged;
        }

        @Override
        public boolean matches(MoveStateBlock other) {
            return charged == ((LateBlock) other).charged;
        }

        @Override
        public void reset() {
            charged = false;
        }
    }

    /** A mover whose one mode keeps {@link LateBlock} — and nothing else. */
    private static final class LateBlockMover extends MovementComponent {
        @Override
        public String type() {
            return "estest_late";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new LateMode()).starting("test:late");
        }
    }

    private static final class LateMode extends HoverMode {

        /** Flipped by the test at the moment the block registers — see the test for why. */
        static boolean keepsTheBlock;

        @Override
        public String id() {
            return "test:late";
        }

        @Override
        public List<MoveStateBlockType<?>> stateBlocks() {
            return keepsTheBlock ? List.of(LateBlock.TYPE) : List.of();
        }
    }

    /**
     * A mover that cannot walk has no walking state anywhere: a third party's dragon mover does not carry a
     * character's jump budget. The schema once folded in every registered block, written as defaults on every
     * correction, snapshot and save and counted against the 64-field ceiling.
     *
     * <p>Asserted on both movers: a schema that dropped the character fields from everybody would pass the dragon's
     * half and break walking.
     */
    @Test
    void aMoverWithoutLegsCarriesNoLegState() {
        var legged = new CharacterMovementComponent().moveStateSchema();
        var hovering = new HoveringMover().moveStateSchema();

        assertTrue(
                fieldNames(legged).stream().anyMatch(n -> n.startsWith("es:character.")),
                "a character mover keeps the character block");
        assertTrue(
                fieldNames(hovering).stream().noneMatch(n -> n.startsWith("es:character.")),
                "and a mover with no mode that walks carries none of it: " + fieldNames(hovering));

        // and the saving is real rather than notional: the bytes a correction spends
        assertTrue(
                hovering.size() < legged.size(),
                "the shape is genuinely smaller, " + hovering.size() + " fields against " + legged.size());
    }

    /**
     * And the two shapes refuse each other's corrections rather than decoding them, which is what makes the
     * per-mover schema safe: the field count and digest in front of every correction are for this. Without them a
     * dragon's correction read as a character's would put one number into another's field with nothing thrown.
     */
    @Test
    void aCorrectionFromAnotherKindOfMoverIsRefused() {
        byte[] fromLegged = MoveStateCodec.write(legged(walking()));

        HoveringMover dragon = new HoveringMover();
        dragon.state().modeId = "test:untouched";
        assertTrue(
                !MoveStateCodec.read(fromLegged, dragon, dragon.state()),
                "a correction describing a shape this mover does not have must be refused");
        assertEquals("test:untouched", dragon.state().modeId, "and nothing written");
    }

    private static List<String> fieldNames(ESStateSchema<MoveState> schema) {
        var names = new ArrayList<String>();
        for (int i = 0; i < schema.size(); i++) {
            names.add(schema.field(i).name());
        }
        return names;
    }

    /**
     * A mover whose modes keep no state of their own: a lift, a cutscene rig, a dragon that only hovers. Declared here
     * rather than shipped, because the point is that anybody can write one and pay for nothing they do not use.
     */
    private static final class HoveringMover extends MovementComponent {
        @Override
        public String type() {
            return "estest_hovering";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new HoverMode()).starting("test:hover");
        }
    }

    /** Reads the request, writes a proposed move, remembers nothing. */
    private static class HoverMode implements MovementMode {
        @Override
        public String id() {
            return "test:hover";
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            var character = settings.characterMovement();
            out.delta.set(input.intent).mul((character == null ? 0f : character.maxSpeed) * input.dt);
        }

        /** Moves the body and keeps nothing: no floor, no jump budget, no coyote timer. */
        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            state.velocity.set(proposed.velocity);
        }
    }

    /**
     * Blocks are folded into the schema by id order, not registration order. The mask addresses fields by position,
     * and registration order depends on which mod's class loaded first, so two installations agreeing on every block
     * could disagree on every index. Asserted on the ordering, because a positional encoding round-trips perfectly
     * against itself and only fails between two machines.
     */
    @Test
    void blocksAreFoldedInByIdOrderNotRegistrationOrder() {
        var sorted = MoveStateBlocks.sorted();
        var expected = new ArrayList<>(sorted);
        expected.sort(Comparator.comparing(MoveStateBlockType::id));
        assertEquals(expected, sorted);

        var schema = new CharacterMovementComponent().moveStateSchema();
        String previous = null;
        for (int i = 0; i < schema.size(); i++) {
            String name = schema.field(i).name();
            int dot = name.lastIndexOf('.');
            if (dot < 0) {
                continue; // one of MoveState's own fields, which come first
            }
            String blockId = name.substring(0, dot);
            assertTrue(
                    previous == null || previous.compareTo(blockId) <= 0,
                    "blocks must appear in id order, saw " + previous + " before " + blockId);
            previous = blockId;
        }
    }

    /**
     * A correction written against a different set of fields is dropped, not decoded. The two ends run the same
     * build but need not load the same classes at the same moment, and a correction decoded one field out of step
     * would put a jump budget into a coyote timer with nothing thrown.
     */
    @Test
    void aCorrectionWrittenAgainstAnotherShapeIsDropped() {
        byte[] correction = MoveStateCodec.write(legged(walking()));
        correction[0] = (byte) (correction[0] + 1); // claims one more field than we have

        CharacterMovementComponent target = new CharacterMovementComponent();
        target.state().modeId = "test:untouched";
        assertTrue(!MoveStateCodec.read(correction, target, target.state()));
        assertEquals("test:untouched", target.state().modeId, "nothing was written");
    }
}
