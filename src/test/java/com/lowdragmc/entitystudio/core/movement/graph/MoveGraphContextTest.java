package com.lowdragmc.entitystudio.core.movement.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import java.util.Set;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The frame's layout is derived from the schemas, not written down. A hand-written table of indices once covered a
 * few of {@link CharacterMoveBlock}'s fields and none of {@link CharacterIntentBlock}'s, so a block growing a field, or
 * a mod registering a block, was invisible to every authored graph until somebody edited a second list. The property
 * here: if it is in the schema, it is a reading.
 */
class MoveGraphContextTest {

    /**
     * Without this the frame has no blocks at all and every check below reads as "the derivation does not work". A
     * block registers when its class first loads, so in a bare JUnit nothing has loaded one: the hazard
     * {@code MoveStateBlocks.bootstrap()} exists for, and which {@code EntityStudio}'s common setup does for the game.
     *
     * <p>That it can happen late is also why the layout carries a {@link MoveGraphContext#generation}: a graph
     * compiled before a block registered holds indices into a shorter frame.
     */
    @BeforeAll
    static void registerTheBlocks() {
        MoveStateBlocks.bootstrap();
        MoveIntentBlocks.bootstrap();
    }

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final Vector3f scratch = new Vector3f();

    private float[] frame() {
        float[] ctx = MoveGraphContext.newBlock();
        MoveGraphContext.fillFrame(ctx, state, input, env, settings, scratch);
        return ctx;
    }

    private float read(String reading) {
        int slot = MoveGraphContext.slotOf(reading);
        assertNotEquals(
                -1, slot, () -> "no reading is called '" + reading + "'; there are " + MoveGraphContext.readings());
        return frame()[slot];
    }

    /**
     * The character block's fields are readings, including those the hand-written table left out, each something a
     * move would plainly want to know.
     */
    @Test
    void theCharacterBlocksFieldsAreAllReadable() {
        Set<String> readings = MoveGraphContext.readings();
        for (String field : new String[] {
            "grounded",
            "groundNormal",
            "airTicks",
            "jumpWasHeld",
            "crouching",
            "sprinting",
            "prone",
            "flying",
            "flyToggleWasHeld"
        }) {
            assertTrue(
                    readings.contains("es:character." + field),
                    () -> "es:character." + field + " should be a reading; there are " + readings);
        }
    }

    /** And the intent block's, which had not one slot of its own. */
    @Test
    void theCharacterIntentBlocksFieldsAreAllReadable() {
        Set<String> readings = MoveGraphContext.readings();
        for (String field : new String[] {
            "forward", "strafe", "yaw", "pitch", "orientationX", "orientationY", "orientationZ", "flags"
        }) {
            assertTrue(
                    readings.contains("intent.es:character." + field),
                    () -> "intent.es:character." + field + " should be a reading; there are " + readings);
        }
    }

    /**
     * The two registries are separate and {@code es:character} is an id in both, so without the marker the intent
     * block's yaw and pitch would land on a state block's names and one family would quietly win.
     */
    @Test
    void aStateBlockAndAnIntentBlockOfTheSameIdDoNotCollide() {
        assertNotEquals(
                MoveGraphContext.slotOf("es:character.grounded"),
                MoveGraphContext.slotOf("intent.es:character.forward"));
        for (String reading : MoveGraphContext.readings()) {
            int slot = MoveGraphContext.slotOf(reading);
            assertTrue(
                    slot >= 0 && slot + MoveGraphContext.widthOf(reading) <= MoveGraphContext.size(),
                    () -> reading + " is outside the frame");
        }
    }

    /**
     * A move's clock: how long it has left, and how much of this slice it still runs for — two readings, since the
     * second (once called "remaining") is a slice's length, not the seconds left.
     */
    @Test
    void aMoveReadsTheTimeItHasLeftAndTheSliceItStillRuns() {
        float[] ctx = MoveGraphContext.newBlock();
        patch(ctx, 0.3f, 1f, 0.05f);
        assertEquals(0.7f, ctx[MoveGraphContext.slotOf("time_left")], 1e-6f, "a second's move 0.3 in");
        assertEquals(0.05f, ctx[MoveGraphContext.slotOf("slice_remaining")], 1e-6f, "the whole slice");
        patch(ctx, 0.98f, 1f, 0.05f);
        assertEquals(0.02f, ctx[MoveGraphContext.slotOf("time_left")], 1e-6f, "near its end");
        assertEquals(0.02f, ctx[MoveGraphContext.slotOf("slice_remaining")], 1e-6f, "the slice cut short");
        patch(ctx, 5f, -1f, 0.05f);
        assertEquals(-1f, ctx[MoveGraphContext.slotOf("time_left")], "until cancelled");
        assertEquals(-1, MoveGraphContext.slotOf("remaining"), "the old name is gone");
    }

    /** A move of {@code duration} seconds, {@code elapsed} in, patching its slots as a graph's move does. */
    private static void patch(float[] ctx, float elapsed, float duration, float dt) {
        LinearVelocityMove move = LinearVelocityMove.push(new Vector3f(), duration, MoveMixMode.ADDITIVE_VELOCITY);
        move.elapsed = elapsed;
        MoveGraphContext.patchMove(ctx, move.elapsed, move.duration, move.remaining(dt));
    }

    /** No two readings may overlap, whatever the registries hold: the layout is packed by hand. */
    @Test
    void everyReadingOwnsItsOwnSlots() {
        boolean[] taken = new boolean[MoveGraphContext.size()];
        for (String reading : MoveGraphContext.readings()) {
            int slot = MoveGraphContext.slotOf(reading);
            for (int i = 0; i < MoveGraphContext.widthOf(reading); i++) {
                assertTrue(!taken[slot + i], () -> reading + " overlaps another reading");
                taken[slot + i] = true;
            }
        }
    }

    /** A derived reading is not merely listed — it carries the value. */
    @Test
    void aDerivedReadingCarriesTheBlocksValue() {
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        legs.crouching = true;
        legs.sprinting = false;
        legs.airTicks = 2;
        legs.groundNormal.set(0f, 1f, 0f);
        assertEquals(1f, read("es:character.crouching"));
        assertEquals(0f, read("es:character.sprinting"));
        assertEquals(2f, read("es:character.airTicks"));
        assertEquals(1f, frame()[MoveGraphContext.slotOf("es:character.groundNormal") + 1]);
    }

    /**
     * A mover with no legs reads 0 rather than failing: a flying sword has no time in the air. It falls out of
     * {@code MoveState.schema} embedding blocks through the accessor that answers with defaults instead of creating
     * one.
     */
    @Test
    void aMoverWithoutTheBlockReadsZeroAndIsNotGivenOne() {
        assertEquals(0f, read("es:character.grounded"));
        assertEquals(0f, read("es:character.airTicks"));
        assertEquals(null, state.peek(CharacterMoveBlock.TYPE), "reading the frame must not create the block");
    }

    /**
     * How to read {@code intent}: a drawn mode has to tell a velocity from a direction, as
     * Unreal's modes branch on {@code GetMoveInputType()}.
     */
    @Test
    void theMoveInputTypeIsReadable() {
        assertEquals(0f, read("move_input_type"), "a direction");
        input.moveInputType = MoveInputType.VELOCITY;
        assertEquals(1f, read("move_input_type"), "a velocity");
    }

    /** The MoveInput fields every turning move needs. */
    @Test
    void theControlAnglesAreReadable() {
        input.flags |= MoveFlags.LOOK;
        input.controlYaw = 45f;
        input.controlPitch = -20f;
        input.orientationIntent.set(0.6f, 0f, -0.8f);
        assertEquals(45f, read("control_yaw"));
        assertEquals(-20f, read("control_pitch"));
        // a direction, three consecutive slots, each component where it belongs: a swapped pair would still read as
        // "a unit vector"
        int slot = MoveGraphContext.slotOf("orientation_intent");
        assertNotEquals(-1, slot);
        float[] frame = frame();
        assertEquals(0.6f, frame[slot]);
        assertEquals(0f, frame[slot + 1]);
        assertEquals(-0.8f, frame[slot + 2]);
    }

    /**
     * With nobody's look, the look is where the body faces now, not the facing the request was written with: a request
     * held for ticks (a body nothing steers holds its last) keeps that, and a graph turning the body to its look turned
     * a body something else had turned since back to it. As an AI controller with no focus looks where its pawn faces
     * each tick (Unreal's {@code UpdateControlRotation}).
     */
    @Test
    void withNobodysLookTheLookIsWhereTheBodyFacesNow() {
        input.controlYaw = 118f; // the facing when the held request was written
        input.controlPitch = 5f;
        state.yaw = 135f; // turned since
        state.pitch = 0f;
        assertEquals(135f, read("control_yaw"), "the body's facing now");
        assertEquals(0f, read("control_pitch"));
    }

    /**
     * Which way the body is facing, as an angle: what a turn generator drawn as a graph is about ("am I further than
     * 50° from where the camera looks" is one subtraction between this and {@code control_yaw}).
     *
     * <p>Nothing in the head provides it, and must not: these are ordinary {@code MoveState} fields, so the schema walk
     * already puts them in the frame under their own names, and {@code readings.put(field.name(), …)} runs after the
     * head, so a hand-written {@code yaw} slot is silently overwritten and never read (one was). This says the reading
     * exists, whoever provides it.
     */
    @Test
    void theBodysOwnOrientationIsReadable() {
        state.yaw = 123f;
        state.pitch = -30f;
        state.roll = 7f;
        assertEquals(123f, read("yaw"));
        assertEquals(-30f, read("pitch"));
        assertEquals(7f, read("roll"));
        // and it is the body's, not the controller's: the difference between the two is the only interesting thing
        // about either
        input.controlYaw = 45f;
        assertEquals(123f, read("yaw"));
    }

    /** What is not a number is not a reading: the mode's name and the layered group are skipped. */
    @Test
    void whatIsNotANumberIsNotAReading() {
        assertEquals(-1, MoveGraphContext.slotOf("mode"));
        assertEquals(-1, MoveGraphContext.slotOf("layered"));
    }
}
