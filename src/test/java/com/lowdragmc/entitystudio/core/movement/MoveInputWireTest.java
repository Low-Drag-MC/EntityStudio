package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * A frame's input as the server relays it to the clients running another's physics mover (doc 61 §3.16): what it
 * carries comes back as it went, and what it does not is a decision written down here, so a field added to the input
 * fails this until somebody decides.
 */
class MoveInputWireTest {

    private static MoveInput everythingSet() {
        MoveInput input = new MoveInput();
        input.intent.set(0.25f, -0.5f, 0.75f);
        input.moveInputType = MoveInputType.VELOCITY;
        input.suggestedMovementMode = "es:flying";
        input.controlYaw = 123.5f;
        input.controlPitch = -12.25f;
        input.orientationIntent.set(0f, 0f, 1f);
        input.flags = MoveFlags.JUMP | MoveFlags.LOOK;
        input.baseYawApplied = 45f;
        MoveIntent request = new MoveIntent(7);
        CharacterIntentBlock character = request.block(CharacterIntentBlock.TYPE);
        character.forward = 1f;
        character.yaw = 90f;
        MontageMoveIntentBlock montage = request.block(MontageMoveIntentBlock.TYPE);
        montage.op = MontageMoveIntentBlock.START;
        montage.montageRef = "es:test/montage";
        montage.playRate = 1.5f;
        input.copyIntentBlocksFrom(request);
        return input;
    }

    private static MoveInput throughTheWire(MoveInput sent, MoveInput into) {
        ESStateBytes out = new ESStateBytes(64);
        sent.write(out);
        into.read(ESStateBytes.reading(out.toByteArray()));
        return into;
    }

    @Test
    void whatItCarriesComesBackAsItWent() {
        MoveInput sent = everythingSet();
        MoveInput got = throughTheWire(sent, new MoveInput());
        assertEquals(sent.intent, got.intent);
        assertEquals(sent.moveInputType, got.moveInputType);
        assertEquals(sent.suggestedMovementMode, got.suggestedMovementMode);
        assertEquals(sent.controlYaw, got.controlYaw);
        assertEquals(sent.controlPitch, got.controlPitch);
        assertEquals(sent.orientationIntent, got.orientationIntent);
        assertEquals(sent.flags, got.flags);
        assertEquals(sent.baseYawApplied, got.baseYawApplied);
        CharacterIntentBlock character = got.peekIntentBlock(CharacterIntentBlock.TYPE);
        assertNotNull(character);
        assertTrue(character.matches(sent.peekIntentBlock(CharacterIntentBlock.TYPE)));
        MontageMoveIntentBlock montage = got.peekIntentBlock(MontageMoveIntentBlock.TYPE);
        assertNotNull(montage);
        assertTrue(montage.matches(sent.peekIntentBlock(MontageMoveIntentBlock.TYPE)));
    }

    /** Read over one that held other things: nothing of those is left, a block it did not carry included. */
    @Test
    void readingLeavesNothingOfWhatWasThere() {
        MoveInput sent = new MoveInput();
        sent.intent.set(1f, 0f, 0f);
        sent.copyIntentBlocksFrom(MoveIntent.NONE);
        MoveInput got = throughTheWire(sent, everythingSet());
        assertEquals(MoveInputType.DIRECTIONAL_INTENT, got.moveInputType);
        assertEquals("", got.suggestedMovementMode);
        assertEquals(0, got.flags);
        assertEquals(0f, got.orientationIntent.length());
        assertTrue(Float.isNaN(got.baseYawApplied));
        assertNull(got.peekIntentBlock(CharacterIntentBlock.TYPE));
        assertNull(got.peekIntentBlock(MontageMoveIntentBlock.TYPE));
    }

    /** A frame not heard of runs on the last one's hold, not on what it asked once: a START run on would restart. */
    @Test
    void takenAgainItForgetsWhatItAskedOnce() {
        MoveInput input = everythingSet();
        input.forgetAskedOnce();
        assertNull(input.peekIntentBlock(MontageMoveIntentBlock.TYPE));
        assertNotNull(input.peekIntentBlock(CharacterIntentBlock.TYPE));
        assertEquals(MoveFlags.JUMP | MoveFlags.LOOK, input.flags);
    }

    /**
     * Every field of the input, sorted into what the wire carries and what it leaves out on purpose. A new one fails
     * here: carry it in {@link MoveInput#write} and {@link MoveInput#read}, or add it to the left-out with its reason.
     */
    @Test
    void everyFieldIsCarriedOrLeftOutOnPurpose() {
        Set<String> carried = Set.of(
                "intent",
                "moveInputType",
                "suggestedMovementMode",
                "controlYaw",
                "controlPitch",
                "orientationIntent",
                "flags",
                "baseYawApplied",
                "blocks");
        // the runner numbers its own frames, of one fixed step; the simulation works the edge out; never in a request;
        // the blocks' carrier on and off the wire, no part of the input
        Set<String> leftOut = Set.of("tick", "dt", "jumpJustPressed", "localEffects", "wire");
        Set<String> found = new TreeSet<>();
        for (Field field : MoveInput.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
                found.add(field.getName());
            }
        }
        Set<String> decided = new TreeSet<>(carried);
        decided.addAll(leftOut);
        assertEquals(decided, found, "a field of MoveInput the relay has not decided about");
    }
}
