package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * <b>A request is a collection of blocks, and the point of that is that somebody else can add one.</b>
 *
 * <p>So the tests here are mostly written from the position of a third party: a block this package
 * has never heard of is declared below, and every assertion is about it surviving the trip a request
 * makes — authored, recorded, encoded, decoded, handed to the solver, replayed. That is deliberate.
 * A test that only exercised {@link CharacterIntentBlock} would pass just as happily on a
 * {@code MoveIntent} with six fixed fields, which is exactly the design this replaced.
 */
class MoveIntentTest {

    /**
     * A block nothing in {@code core} knows about — <b>the whole extension point, as a test double.</b>
     *
     * <p>Registered once, statically, exactly the way a mod would. It is deliberately not a
     * variation on the character block: it has a bool and a float and no relationship to legs.
     */
    static final class ParryBlock implements MoveIntentBlock {

        static final ESStateSchema<ParryBlock> SCHEMA = ESStateSchema.<ParryBlock>builder()
                .bool("held", ESStateField.NET, b -> b.held, (b, v) -> b.held = v)
                .f32("charge", ESStateField.NET, b -> b.charge, (b, v) -> b.charge = v)
                .build();

        static final MoveIntentBlockType<ParryBlock> TYPE =
                MoveIntentBlocks.register("estest:parry", ParryBlock::new, SCHEMA);

        boolean held;
        float charge;

        @Override
        public void copyFrom(MoveIntentBlock other) {
            ParryBlock source = (ParryBlock) other;
            held = source.held;
            charge = source.charge;
        }

        @Override
        public boolean matches(MoveIntentBlock other) {
            ParryBlock source = (ParryBlock) other;
            return held == source.held && Float.compare(charge, source.charge) == 0;
        }

        @Override
        public void reset() {
            held = false;
            charge = 0f;
        }

        @Override
        public void sanitise() {
            charge = Float.isFinite(charge) ? Math.max(0f, Math.min(1f, charge)) : 0f;
        }
    }

    /**
     * ⚠️ <b>The one that would have failed against the old design, and it is the reason for all of
     * this.</b>
     *
     * <p>A block declared outside this package is written by the same schema the character block is,
     * comes back with its values, and needed no edit to {@link MoveIntent}, to {@code MoveBatch}'s
     * encoder or to the wire format to do it.
     */
    @Test
    void aThirdPartyBlockSurvivesTheWire() {
        MoveIntent sent = new MoveIntent(41);
        sent.block(CharacterIntentBlock.TYPE).forward = 0.5f;
        ParryBlock parry = sent.block(ParryBlock.TYPE);
        parry.held = true;
        parry.charge = 0.75f;

        MoveIntent received = roundTrip(sent);

        assertEquals(0.5f, CharacterIntentBlock.of(received).forward, 1e-5f);
        ParryBlock arrived = received.peek(ParryBlock.TYPE);
        assertNotNull(arrived, "the block must survive decoding");
        assertTrue(arrived.held);
        assertEquals(0.75f, arrived.charge, 1e-5f);
    }

    /**
     * A request that carries nothing decodes as a request that asks for nothing.
     *
     * <p>Absence is not a case on the wire — every field is written every time, a block nobody
     * allocated writing its defaults — which is the decision {@code MoveStateCodec} already records.
     * What has to hold is that the two forms are <i>equivalent</i>, and that is what
     * {@link MoveIntent#matches} says.
     */
    @Test
    void anEmptyRequestRoundTripsAsEquivalent() {
        MoveIntent empty = new MoveIntent(3);
        MoveIntent received = roundTrip(empty);
        assertTrue(empty.matches(received), "defaults on the wire must read back as nothing asked");
        assertTrue(received.matches(empty), "and the comparison must not depend on which side");
    }

    /** Both are "asked for nothing", so they must compare equal however they were built. */
    @Test
    void anAbsentBlockEqualsOneHoldingItsDefaults() {
        MoveIntent absent = new MoveIntent(0);
        MoveIntent present = new MoveIntent(0);
        present.block(ParryBlock.TYPE); // allocated, untouched

        assertTrue(absent.matches(present));
        assertTrue(present.matches(absent));

        present.block(ParryBlock.TYPE).held = true;
        assertFalse(absent.matches(present), "and a value in it is a difference");
    }

    /**
     * ⚠️ A block the source does not carry must be <b>cleared</b>, not left standing.
     *
     * <p>A recorded move is replayed by copying it back over the live one. Keeping a block the
     * replayed request never had would reproduce a button that was not held, and it would do so only
     * on the machine that had seen the earlier press — which reads as a network fault.
     */
    @Test
    void copyingClearsWhatTheSourceNeverCarried() {
        MoveIntent target = new MoveIntent(1);
        target.block(ParryBlock.TYPE).held = true;

        target.copyFrom(new MoveIntent(2));

        assertNull(target.peek(ParryBlock.TYPE), "a request without the block clears it");
        assertEquals(2, target.seq());
    }

    /** Renumbering a resend must not hand out the recorded request's own blocks. */
    @Test
    void renumberingIsADeepCopy() {
        MoveIntent recorded = new MoveIntent(10);
        recorded.block(ParryBlock.TYPE).charge = 0.25f;

        MoveIntent resent = recorded.withSeq(11);
        resent.block(ParryBlock.TYPE).charge = 0.9f;

        assertEquals(
                0.25f,
                recorded.peek(ParryBlock.TYPE).charge,
                1e-6f,
                "the recorded request is history and may not be rewritten by a resend");
        assertEquals(10, recorded.seq());
        assertEquals(11, resent.seq());
    }

    /** Sanitising is per block, so a third party's clamp runs too. */
    @Test
    void sanitisingReachesEveryBlock() {
        MoveIntent hostile = new MoveIntent(0);
        hostile.block(CharacterIntentBlock.TYPE).forward = 1e9f;
        hostile.block(ParryBlock.TYPE).charge = Float.NaN;

        hostile.sanitise();

        assertEquals(1f, hostile.peek(CharacterIntentBlock.TYPE).forward, 1e-5f);
        assertEquals(
                0f,
                hostile.peek(ParryBlock.TYPE).charge,
                0f,
                "a block whose sanitise() was never called is a hole the size of that block");
    }

    /**
     * ⚠️ <b>Every button reaches the mover.</b>
     *
     * <p>{@link MoveIntent#applyTo} used to set four named flags, so a button added later could be
     * authored, recorded and sent and then silently stop at the mover's door. {@code LOOK} is the
     * deliberate exception — the call above it is the authoritative statement of that.
     */
    @Test
    void applyingHandsOverEveryFlagAndEveryBlock() {
        MoveIntent intent = new MoveIntent(0);
        CharacterIntentBlock character = intent.block(CharacterIntentBlock.TYPE);
        character.flags = MoveFlags.SPRINT | MoveFlags.PRONE | MoveFlags.LOOK;
        character.yaw = 90f;
        character.forward = 1f;
        intent.block(ParryBlock.TYPE).held = true;

        RecordingTarget target = new RecordingTarget();
        intent.applyTo(target);

        assertTrue(MoveFlags.has(target.flags, MoveFlags.SPRINT));
        assertTrue(
                MoveFlags.has(target.flags, MoveFlags.PRONE), "the button added last must survive the last step too");
        assertFalse(
                MoveFlags.has(target.flags, MoveFlags.LOOK),
                "LOOK is said by setControlRotation, and saying it twice is two sources of truth");
        assertEquals(90f, target.controlYaw, 1e-5f);
        assertNotNull(target.received, "and the blocks have to arrive");
        assertTrue(target.received.peek(ParryBlock.TYPE).held);
    }

    /**
     * <b>The facing a producer decided crosses the wire and reaches the mover</b> — the whole of
     * how an orientation intent gets from the client's producer to the server's solver, which never
     * sees the producer or its flags.
     */
    @Test
    void theOrientationIntentSurvivesTheWireAndReachesTheMover() {
        MoveIntentBuilder builder = new MoveIntentBuilder();
        builder.reset(0f, 0f);
        builder.orientTo(0.6f, 0f, -0.8f);
        MoveIntent received = roundTrip(builder.build(4));

        RecordingTarget target = new RecordingTarget();
        received.applyTo(target);

        assertNotNull(target.orientation, "the facing was handed over");
        assertEquals(0.6f, target.orientation.x, 1e-6f);
        assertEquals(0f, target.orientation.y, 1e-6f);
        assertEquals(-0.8f, target.orientation.z, 1e-6f);
    }

    // ---- R4: the rest of Unreal's character inputs ----

    /**
     * A velocity input crosses the wire and reaches the mover as a velocity — <b>zero included</b>,
     * which is "stop" and not "nothing asked", so it may not be dropped the way an idle stick is.
     */
    @Test
    void aVelocityInputReachesTheMoverZeroIncluded() {
        MoveIntentBuilder builder = new MoveIntentBuilder();
        builder.reset(0f, 0f);
        builder.move(1f, 0f); // a stick push, which the velocity replaces
        builder.moveVelocity(2f, 0.5f, -3f);
        RecordingTarget target = new RecordingTarget();
        roundTrip(builder.build(1)).applyTo(target);
        assertNotNull(target.velocity);
        assertEquals(2f, target.velocity.x, 0f);
        assertEquals(0.5f, target.velocity.y, 0f);
        assertEquals(-3f, target.velocity.z, 0f);
        assertTrue(target.pushes.isEmpty(), "one kind of move input per request, and it won");

        MoveIntentBuilder stop = new MoveIntentBuilder();
        stop.reset(0f, 0f);
        stop.moveVelocity(0f, 0f, 0f);
        RecordingTarget stopped = new RecordingTarget();
        roundTrip(stop.build(2)).applyTo(stopped);
        assertNotNull(stopped.velocity, "a zero velocity is handed over — it means stop");
    }

    /** The suggested mode travels as a name. */
    @Test
    void aSuggestedModeReachesTheMover() {
        MoveIntentBuilder builder = new MoveIntentBuilder();
        builder.reset(0f, 0f);
        builder.suggestMode(MovementModes.FLYING);
        RecordingTarget target = new RecordingTarget();
        roundTrip(builder.build(1)).applyTo(target);
        assertEquals(MovementModes.FLYING, target.suggested);
    }

    /**
     * ⭐⭐ <b>A base-relative request means the same thing on the deck however far the deck has
     * turned by the time it is simulated.</b> Made relative against a base facing 30°, applied
     * against the same base now facing 120°: every direction in it has turned the 90° the base
     * did, and nothing else has.
     */
    @Test
    void aBaseRelativeRequestTurnsWithItsBase() {
        final BaseRef base = new BaseRef(1, 57L, 4);
        MoveIntentBuilder builder = new MoveIntentBuilder();
        builder.reset(0f, 0f);
        builder.look(0f, 0f);
        builder.move(1f, 0f); // forward along +Z, in world terms, now
        builder.orientToYaw(0f); // and facing +Z
        builder.relativeToBase(base.kind(), base.key(), base.part(), 30f);
        MoveIntent sent = roundTrip(builder.build(1));
        assertEquals(
                base,
                new BaseRef(
                        CharacterIntentBlock.of(sent).movementBaseKind,
                        CharacterIntentBlock.of(sent).movementBaseKey,
                        CharacterIntentBlock.of(sent).movementBasePart),
                "the whole reference travels");

        RecordingTarget same = new RecordingTarget();
        same.bases.put(base, 30f);
        sent.applyTo(same);
        assertEquals(0f, same.pushes.get(0).x(), 1e-5f, "undone against where it was made: +Z again");
        assertEquals(1f, same.pushes.get(0).z(), 1e-5f);

        RecordingTarget turned = new RecordingTarget();
        turned.bases.put(base, 120f); // the deck turned a quarter
        sent.applyTo(turned);
        // Minecraft's yaw: +Z turned by 90° points along −X — see Orientation
        assertEquals(-1f, turned.pushes.get(0).x(), 1e-5f, "the push turned with the deck");
        assertEquals(0f, turned.pushes.get(0).z(), 1e-5f);
        assertEquals(-1f, turned.orientation.x, 1e-5f, "and so did the facing");
        assertEquals(0f, turned.controlYaw, 1e-5f, "while the look, world space in Unreal too, did not");
    }

    /**
     * And a base that cannot be found reads the request as world space — Unreal's
     * {@code bUsingMovementBase && MovementBase} fallback. Not "drop it": the body still walks.
     */
    @Test
    void aBaseThatCannotBeFoundReadsTheRequestAsWorldSpace() {
        MoveIntentBuilder builder = new MoveIntentBuilder();
        builder.reset(0f, 0f);
        builder.look(0f, 0f);
        builder.move(1f, 0f);
        builder.relativeToBase(0, 99L, BaseRef.NO_PART, 90f); // now forward, relative to that base, is +X
        RecordingTarget gone = new RecordingTarget();
        roundTrip(builder.build(1)).applyTo(gone);
        assertEquals(1, gone.pushes.size(), "the push still arrives");
        assertEquals(1f, gone.pushes.get(0).x(), 1e-5f, "as it was written, read in world space");
    }

    /** A request with no character block is a lift or a cutscene rig, not a broken one. */
    @Test
    void applyingARequestWithNoCharacterBlockPushesNothing() {
        MoveIntent intent = new MoveIntent(0);
        intent.block(ParryBlock.TYPE).held = true;

        RecordingTarget target = new RecordingTarget();
        intent.applyTo(target);

        assertTrue(target.pushes.isEmpty());
        assertEquals(0, target.flagWrites, "nothing about legs was said, so nothing is asserted");
        assertTrue(target.received.peek(ParryBlock.TYPE).held, "but its own block still arrives");
    }

    @Test
    void theEmptyRequestCarriesNothing() {
        assertNull(MoveIntent.NONE.peek(CharacterIntentBlock.TYPE));
        assertNull(MoveIntent.NONE.peek(ParryBlock.TYPE));
    }

    private static MoveIntent roundTrip(MoveIntent intent) {
        ESStateSchema<MoveIntent> schema = MoveIntent.schema();
        ESStateBytes out = new ESStateBytes(32);
        schema.write(intent, schema.allMask(), out);
        MoveIntent received = new MoveIntent(intent.seq());
        schema.read(received, schema.allMask(), ESStateBytes.reading(out.toByteArray()));
        return received;
    }

    /** Records what a request did to it, so the two halves of {@code applyTo} can be told apart. */
    private static final class RecordingTarget implements MoveIntent.MoveTarget {

        private float controlYaw;
        private int flags;
        private int flagWrites;
        private MoveIntent received;
        private final List<Vector3fc> pushes = new ArrayList<>();

        @Override
        public void setControlRotation(float yaw, float pitch) {
            controlYaw = yaw;
        }

        @Override
        public void setOrientationIntent(Vector3fc direction) {
            orientation = new Vector3f(direction);
        }

        private Vector3f orientation;
        private Vector3f velocity;
        private String suggested;
        /** Where each base this stand-in knows of faces; anything else cannot be found. */
        private final Map<BaseRef, Float> bases = new HashMap<>();

        @Override
        public void setVelocityInput(Vector3fc velocity) {
            this.velocity = new Vector3f(velocity);
        }

        @Override
        public void setSuggestedMovementMode(String modeId) {
            suggested = modeId;
        }

        @Override
        public float movementBaseYaw(int baseKind, long baseKey, int basePart) {
            Float yaw = bases.get(new BaseRef(baseKind, baseKey, basePart));
            return yaw == null ? Float.NaN : yaw;
        }

        @Override
        public void setIntentFlags(int flags) {
            this.flags = flags;
            flagWrites++;
        }

        @Override
        public void addInputVector(Vector3fc push) {
            pushes.add(push);
        }

        @Override
        public void receiveIntentBlocks(MoveIntent intent) {
            received = intent.copy();
        }
    }
}
