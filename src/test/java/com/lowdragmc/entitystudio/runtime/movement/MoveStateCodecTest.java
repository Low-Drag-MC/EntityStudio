package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlocks;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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
        CharacterMovementComponent receiver = new CharacterMovementComponent();
        MoveStateCodec.read(MoveStateCodec.write(legged(sent)), receiver, receiver.state());
        MoveState received = receiver.state();

        CharacterMoveBlock legs = received.block(CharacterMoveBlock.TYPE);
        assertEquals(7, legs.airTicks, "not replicated to watchers, but a replay needs it");
        assertTrue(legs.jumpWasHeld, "likewise the jump edge");

        var schema = new CharacterMovementComponent().moveStateSchema();
        assertEquals(0L, schema.netMask() & ~schema.allMask());
        assertTrue(Long.bitCount(schema.netMask()) < Long.bitCount(schema.allMask()),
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

        CharacterMovementComponent target = new CharacterMovementComponent();
        MoveStateCodec.read(MoveStateCodec.write(legged(bare)), target, target.state());
        MoveState received = target.state();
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

        CharacterMovementComponent target = legged(walking());
        assertTrue(target.state().block(CharacterMoveBlock.TYPE).grounded, "set up grounded");

        // ⚠️ The SENDER is a legged mover too — it simply never allocated the block. A sender of a
        // different kind would be a different shape and the digest would refuse the message, which
        // is a different property and is asserted below.
        MoveStateCodec.read(MoveStateCodec.write(legged(bare)), target, target.state());

        CharacterMoveBlock legs = target.state().peek(CharacterMoveBlock.TYPE);
        assertTrue(legs == null || !legs.grounded, "the receiver kept a state the sender never had");
        assertTrue(legs == null || !legs.crouching);
    }

    /**
     * ⚠️⚠️ <b>A block registered after a mover's schema was built invalidates it.</b>
     *
     * <p>The failure this guards is the reason the schema is cached against a generation rather than
     * in a {@code static final}. A block registers when its declaring class is first loaded — a
     * third party's mode, the first time anything touches it — and that changes the shape every
     * mover of that kind describes. A mover holding a schema built before that point keeps writing
     * the old one, so <b>every correction after it is refused for a shape mismatch</b>, with the
     * mover, the block and the asset all looking perfectly correct.
     *
     * <p>⚠️ The block registered here is a <b>third party's</b>, declared in this file, and it is
     * one the mover keeps — otherwise the rebuilt schema would be identical to the stale one and a
     * cache that never noticed would pass. That first version of this test did exactly that, and the
     * mutation which deletes the generation check survived it.
     */
    @Test
    void aBlockRegisteredLaterInvalidatesAMoversSchema() {
        // ⚠️ The mover's schema is built and cached BEFORE the block exists. It keeps the block
        // only once the mode is told to name it, which is the closest a test on one machine can get
        // to "another mod's class loaded halfway through the session".
        LateBlockMover mover = new LateBlockMover();
        int before = mover.moveStateSchema().size();
        assertTrue(fieldNames(mover.moveStateSchema()).stream()
                        .noneMatch(n -> n.startsWith("estest:late.")),
                "nothing describes the block yet: " + fieldNames(mover.moveStateSchema()));

        LateMode.keepsTheBlock = true;
        LateBlock.register();

        assertTrue(mover.moveStateSchema().size() > before,
                "the mover's shape has to grow by the block it keeps, was " + before + " and is "
                        + mover.moveStateSchema().size());
        assertTrue(fieldNames(mover.moveStateSchema()).stream()
                        .anyMatch(n -> n.startsWith("estest:late.")),
                "and the new block's fields are in it: " + fieldNames(mover.moveStateSchema()));
    }

    /**
     * A block whose class is loaded on demand — the shape of a third party's, and the reason the
     * registry has a generation at all.
     */
    static final class LateBlock implements com.lowdragmc.entitystudio.core.movement.MoveStateBlock {

        static final ESStateSchema<LateBlock> SCHEMA = ESStateSchema.<LateBlock>builder()
                .bool("charged", com.lowdragmc.entitystudio.core.state.ESStateField.NET,
                        b -> b.charged, (b, v) -> b.charged = v)
                .build();

        static final MoveStateBlockType<LateBlock> TYPE =
                MoveStateBlocks.register("estest:late", LateBlock::new, SCHEMA);

        /** Forces this class to initialise, which is what registers it. */
        static void register() {
        }

        boolean charged;

        @Override
        public void copyFrom(com.lowdragmc.entitystudio.core.movement.MoveStateBlock other) {
            charged = ((LateBlock) other).charged;
        }

        @Override
        public boolean matches(com.lowdragmc.entitystudio.core.movement.MoveStateBlock other) {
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
     * ⚠️⚠️ <b>A mover that cannot walk has no walking state — anywhere.</b>
     *
     * <p>The question this whole shape exists to answer: "I integrate this and make a dragon's
     * mover, do I still have to carry a character's jump budget?" The schema used to fold in every
     * block anybody had registered, so the answer was yes — as defaults, but written on every
     * correction, every snapshot and every save, and counted against a 64-field ceiling shared by
     * every feature in the game.
     *
     * <p>Asserted on <b>both</b> movers, because "the dragon has no character fields" is only half
     * of it: a schema that dropped them from everybody would pass that assertion and break walking.
     */
    @Test
    void aMoverWithoutLegsCarriesNoLegState() {
        var legged = new CharacterMovementComponent().moveStateSchema();
        var hovering = new HoveringMover().moveStateSchema();

        assertTrue(fieldNames(legged).stream().anyMatch(n -> n.startsWith("es:character.")),
                "a character mover keeps the character block");
        assertTrue(fieldNames(hovering).stream().noneMatch(n -> n.startsWith("es:character.")),
                "and a mover with no mode that walks carries none of it: " + fieldNames(hovering));

        // and the saving is real rather than notional: the bytes a correction spends
        assertTrue(hovering.size() < legged.size(),
                "the shape is genuinely smaller, " + hovering.size() + " fields against "
                        + legged.size());
    }

    /**
     * <b>…and the two shapes refuse each other's corrections rather than decoding them.</b>
     *
     * <p>This is the half that makes the per-mover schema safe rather than dangerous. Two kinds of
     * mover now describe their state differently, so the thing to prove is that a message from one
     * cannot be read as the other — which is exactly what the field count and digest in front of
     * every correction are for. Without it, a dragon's correction read as a character's would put
     * one number into another's field with nothing thrown.
     */
    @Test
    void aCorrectionFromAnotherKindOfMoverIsRefused() {
        byte[] fromLegged = MoveStateCodec.write(legged(walking()));

        HoveringMover dragon = new HoveringMover();
        dragon.state().modeId = "test:untouched";
        assertTrue(!MoveStateCodec.read(fromLegged, dragon, dragon.state()),
                "a correction describing a shape this mover does not have must be refused");
        assertEquals("test:untouched", dragon.state().modeId, "and nothing written");
    }

    private static List<String> fieldNames(
            ESStateSchema<MoveState> schema) {
        var names = new ArrayList<String>();
        for (int i = 0; i < schema.size(); i++) {
            names.add(schema.field(i).name());
        }
        return names;
    }

    /**
     * A mover whose modes keep no state of their own — a lift, a cutscene rig, a dragon that only
     * ever hovers. Declared here rather than shipped, because the point is that <b>anybody</b> can
     * write one and it costs them nothing they do not use.
     */
    private static final class HoveringMover extends MovementComponent {
        @Override
        public String type() {
            return "estest_hovering";
        }

        @Override
        protected ModeTable buildModes(
                ModeTable table) {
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
        public void generateMove(MoveState state,
                                 MoveInput input,
                                 MoveEnv env,
                                 SharedSettings settings,
                                 ProposedMove out) {
            var character = settings.characterMovement();
            out.delta.set(input.intent).mul(
                    (character == null ? 0f : character.maxSpeed) * input.dt);
        }

        /** Moves the body and keeps nothing: no floor, no jump budget, no coyote timer. */
        @Override
        public void simulate(MoveState state,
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
        var sorted = MoveStateBlocks.sorted();
        var expected = new java.util.ArrayList<>(sorted);
        expected.sort(Comparator.comparing(
                MoveStateBlockType::id));
        assertEquals(expected, sorted);

        var schema = new CharacterMovementComponent().moveStateSchema();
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
        byte[] correction = MoveStateCodec.write(legged(walking()));
        correction[0] = (byte) (correction[0] + 1);      // claims one more field than we have

        CharacterMovementComponent target = new CharacterMovementComponent();
        target.state().modeId = "test:untouched";
        assertTrue(!MoveStateCodec.read(correction, target, target.state()));
        assertEquals("test:untouched", target.state().modeId, "nothing was written");
    }
}
