package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A correction has to arrive as the state the authority was actually in.
 *
 * <p>The interesting cases are the absences. A block the sender never allocated, a block the
 * receiver has but the sender does not — both are silent when got wrong, and both change what the
 * replay after the correction computes.
 *
 * <p>Note what is no longer here: the codec used to write blocks under their id into a
 * {@code CompoundTag}, so "a block absent from the tag is cleared" had to be a rule and had to be
 * tested. Every field is written every time now, and a block the sender never allocated writes its
 * defaults — which is precisely what {@link MoveState#matches} already means by a missing slot. The
 * behaviour the old rule produced is asserted below; it is simply no longer produced by a rule.
 */
class MoveStateCodecTest {

    private static MoveState walking() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        state.velocity.set(1.5f, -0.25f, 3.75f);
        // non-zero on purpose: every field here has to be one a missing line in the codec would
        // change, and a facing of zero round-trips perfectly through a codec that never wrote it
        state.yaw = -117.5f;
        state.pitch = 12.25f;
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        legs.grounded = true;
        legs.groundNormal.set(0f, 1f, 0f);
        legs.jumpCount = 2;
        legs.airTicks = 7;
        legs.jumpWasHeld = true;
        return state;
    }

    @Test
    void aStateSurvivesTheRoundTripExactly() {
        MoveState sent = walking();

        MoveState received = new MoveState();
        assertTrue(MoveStateCodec.read(MoveStateCodec.write(sent), received));

        assertTrue(received.matches(sent), "a correction must arrive as the state that was sent");
        assertEquals(MovementModes.WALKING, received.modeId);
        assertEquals(2, received.block(CharacterMoveBlock.TYPE).jumpCount);
    }

    /**
     * <b>The fields a watcher never sees still travel here.</b>
     *
     * <p>{@code airTicks} and {@code jumpWasHeld} carry no {@code NET} flag — one changes every tick
     * while airborne and the other is an edge detector for an input a watcher does not have — but a
     * replay has to reproduce both or it diverges on the first jump after a correction. This is the
     * whole reason the two channels ask the same schema for different masks.
     */
    @Test
    void aCorrectionCarriesTheFieldsAWatcherIsNotSent() {
        MoveState sent = walking();
        MoveState received = new MoveState();
        MoveStateCodec.read(MoveStateCodec.write(sent), received);

        CharacterMoveBlock legs = received.block(CharacterMoveBlock.TYPE);
        assertEquals(7, legs.airTicks, "not replicated to watchers, but a replay needs it");
        assertTrue(legs.jumpWasHeld, "likewise the jump edge");

        assertEquals(0L, MoveState.schema().netMask() & ~MoveState.schema().allMask());
        assertTrue(Long.bitCount(MoveState.schema().netMask())
                        < Long.bitCount(MoveState.schema().allMask()),
                "a watcher is genuinely told less than a replay needs");
    }

    /**
     * <b>Velocity is not broadcast and the orientation is</b>, and the asymmetry is the point.
     *
     * <p>Vanilla already sends {@code deltaMovement} for anything with {@code trackDeltas} and
     * {@code SimulatedBackend} reads it straight off the entity, so sending it again would be a
     * second answer that can disagree with the first.
     *
     * <p>The body's orientation has no such donor. What vanilla broadcasts is {@code yRot}, which is
     * where the entity is <b>looking</b>; the body angle is {@code yBodyRot} and it is not
     * replicated at all — each client re-derives it from the direction it watches the entity travel
     * in. That is the very behaviour this project replaces, so a receiver re-deriving it would
     * reconstruct exactly what we are trying not to do: a strafing character facing its travel
     * direction on every screen except its own. Roll has no home on an entity in any form.
     *
     * <p>Both halves are asserted, because a mutation that flipped either one would look reasonable
     * on its own and cost a whole quantity.
     */
    @Test
    void theOrientationIsBroadcastAndTheVelocityIsNot() {
        MoveState sent = walking();
        sent.roll = -31.5f;
        MoveState received = new MoveState();
        MoveStateCodec.read(MoveStateCodec.write(sent), received);
        assertTrue(received.velocity.equals(sent.velocity, 0f));
        assertEquals(sent.yaw, received.yaw, 0f);
        assertEquals(sent.pitch, received.pitch, 0f);
        assertEquals(sent.roll, received.roll, 0f, "the axis nothing else in the game carries");

        var schema = MoveState.schema();
        int found = 0;
        for (int i = 0; i < schema.size(); i++) {
            String name = schema.field(i).name();
            boolean net = (schema.netMask() & (1L << i)) != 0;
            switch (name) {
                case "velocity" -> {
                    found++;
                    assertTrue(!net, "vanilla's entity tracker already broadcasts deltaMovement; "
                            + "replicating it again would be a second source of truth");
                }
                case "yaw", "pitch", "roll" -> {
                    found++;
                    assertTrue(net, name + " is the BODY's, and vanilla broadcasts no body angle — "
                            + "a watcher that is not told it has to guess, and guessing is what this "
                            + "replaces");
                }
                default -> {
                }
            }
        }
        assertEquals(4, found, "the schema must still contain the four fields this is about");
    }

    /** A mover that never needed a block is told the block's defaults, not somebody else's state. */
    @Test
    void aBlockNobodyAllocatedArrivesAsItsDefaults() {
        MoveState bare = new MoveState();
        bare.modeId = "test:hover";

        MoveState received = new MoveState();
        MoveStateCodec.read(MoveStateCodec.write(bare), received);
        CharacterMoveBlock legs = received.peek(CharacterMoveBlock.TYPE);
        assertTrue(legs == null || !legs.grounded);
        assertTrue(received.matches(bare), "and it compares equal to the state that was sent");
    }

    /**
     * <b>A block the sender does not have clears the one the receiver does.</b>
     *
     * <p>The case that matters and the one that is easy to get wrong: leaving the receiver's own
     * block standing reconstructs a state the authority was never in — legs still grounded, a jump
     * budget still spent — and the replay from that state diverges immediately. Every other
     * assertion here would still pass.
     */
    @Test
    void aBlockTheSenderLacksIsClearedNotKept() {
        MoveState bare = new MoveState();
        bare.modeId = "test:hover";

        MoveState received = walking();
        assertTrue(received.block(CharacterMoveBlock.TYPE).grounded, "set up grounded");

        MoveStateCodec.read(MoveStateCodec.write(bare), received);

        CharacterMoveBlock legs = received.peek(CharacterMoveBlock.TYPE);
        assertTrue(legs == null || !legs.grounded, "the receiver kept a state the sender never had");
        assertTrue(legs == null || legs.jumpCount == 0);
    }

    /**
     * <b>Blocks are folded into the schema by id order, not by registration order.</b>
     *
     * <p>The mask addresses a block's fields by position, and registration order depends on which
     * mod's class happened to load first — two installations that agree on every block can disagree
     * on every index. Asserted on the ordering rather than on a round trip, because a positional
     * encoding round-trips perfectly against itself and only fails between two machines, which no
     * test on one machine can reproduce.
     */
    @Test
    void blocksAreFoldedInByIdOrderNotRegistrationOrder() {
        var sorted = com.lowdragmc.entitystudio.core.movement.MoveStateBlocks.sorted();
        var expected = new java.util.ArrayList<>(sorted);
        expected.sort(java.util.Comparator.comparing(
                com.lowdragmc.entitystudio.core.movement.MoveStateBlockType::id));
        assertEquals(expected, sorted);

        var schema = MoveState.schema();
        String previous = null;
        for (int i = 0; i < schema.size(); i++) {
            String name = schema.field(i).name();
            int dot = name.lastIndexOf('.');
            if (dot < 0) {
                continue;               // one of MoveState's own fields, which come first
            }
            String blockId = name.substring(0, dot);
            assertTrue(previous == null || previous.compareTo(blockId) <= 0,
                    "blocks must appear in id order, saw " + previous + " before " + blockId);
            previous = blockId;
        }
    }

    /**
     * A correction written against a different set of fields is dropped, not decoded.
     *
     * <p>The two ends run the same build but do not necessarily load the same classes at the same
     * moment — a block registers when its mode's class is first touched — and a correction decoded
     * one field out of step would put a jump budget into a coyote timer with nothing thrown.
     */
    @Test
    void aCorrectionWrittenAgainstAnotherShapeIsDropped() {
        byte[] correction = MoveStateCodec.write(walking());
        correction[0] = (byte) (correction[0] + 1);      // claims one more field than we have

        MoveState received = new MoveState();
        received.modeId = "test:untouched";
        assertTrue(!MoveStateCodec.read(correction, received));
        assertEquals("test:untouched", received.modeId, "nothing was written");
    }
}
