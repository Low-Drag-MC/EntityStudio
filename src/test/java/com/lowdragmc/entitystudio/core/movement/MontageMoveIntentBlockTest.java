package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The montage move request as a block: it survives the wire as a block among blocks, it compares
 * and copies every field, and nothing hostile in it reaches a mover.
 */
class MontageMoveIntentBlockTest {

    @Test
    void aStartSurvivesTheWireBesideTheCharacterBlock() {
        MoveIntent sent = new MoveIntent(7);
        sent.block(CharacterIntentBlock.TYPE).forward = 1f;
        sent.block(MontageMoveIntentBlock.TYPE).start("montage/dodge.es_montage.nbt", 1.58f, 1.25f, 300);

        MoveIntent received = roundTrip(sent);

        MontageMoveIntentBlock block = received.peek(MontageMoveIntentBlock.TYPE);
        assertNotNull(block, "the block travelled");
        assertTrue(block.isStart());
        assertEquals("montage/dodge.es_montage.nbt", block.montageRef);
        assertEquals(1.58f, block.startPosition, 0f);
        assertEquals(1.25f, block.playRate, 0f);
        assertEquals(300, block.predictionKey, "the play it belongs to, which the server holds it to");
        assertEquals(1f, received.peek(CharacterIntentBlock.TYPE).forward, 0f, "and the legs still arrived");
        assertTrue(received.matches(sent), "field for field");
    }

    /** How the play mixes in rides the request too: a replay has nothing else to rebuild the move from. */
    @Test
    void aStartCarriesHowItsPlayMixesIn() {
        MoveIntent sent = new MoveIntent(9);
        sent.block(MontageMoveIntentBlock.TYPE).start("m", 0f, 1f, 3,
                new RootMotionMix(MoveMixMode.OVERRIDE_VELOCITY, RootMotionTurn.LOCKED));
        MontageMoveIntentBlock block = roundTrip(sent).peek(MontageMoveIntentBlock.TYPE);
        assertNotNull(block);
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, block.mixMode);
        assertEquals(RootMotionTurn.LOCKED, block.turn);

        MontageMoveIntentBlock plain = new MontageMoveIntentBlock().start("m", 0f, 1f, 3);
        assertEquals(RootMotionMix.DEFAULT, plain.mix(), "a START that says nothing is Unreal's default");
        block.cancel("m");
        assertEquals(RootMotionMix.DEFAULT, block.mix(), "and a CANCEL keeps nothing of the START before it");
    }

    @Test
    void aCancelIsItsOwnShape() {
        MoveIntent sent = new MoveIntent(8);
        sent.block(MontageMoveIntentBlock.TYPE).cancel();
        MontageMoveIntentBlock block = roundTrip(sent).peek(MontageMoveIntentBlock.TYPE);
        assertNotNull(block);
        assertTrue(block.isCancel());
        assertFalse(block.isStart());
        assertEquals("", block.montageRef);

        MontageMoveIntentBlock reused = new MontageMoveIntentBlock().start("m", 0.5f, 1f, 9);
        reused.cancel("m");
        assertEquals(0, reused.predictionKey, "a CANCEL claims no play");
    }

    /** A request that never mentioned montages reads as "nothing asked", never as a null. */
    @Test
    void aRequestWithoutTheBlockAsksForNothing() {
        MoveIntent plain = new MoveIntent(1);
        plain.block(CharacterIntentBlock.TYPE).forward = 1f;
        assertNull(plain.peek(MontageMoveIntentBlock.TYPE));
        assertTrue(MontageMoveIntentBlock.of(plain).isEmpty());
        assertTrue(MontageMoveIntentBlock.of(roundTrip(plain)).isEmpty());
    }

    @Test
    void copyAndMatchCoverEveryField() {
        MontageMoveIntentBlock a = new MontageMoveIntentBlock().start("m", 0.5f, 2f, 4);
        MontageMoveIntentBlock b = new MontageMoveIntentBlock();
        assertFalse(b.matches(a));
        b.copyFrom(a);
        assertTrue(b.matches(a));
        b.playRate = -2f;
        assertFalse(b.matches(a), "the rate is part of the request");
        b.copyFrom(a);
        b.startPosition = 0.6f;
        assertFalse(b.matches(a), "and so is the position");
        b.copyFrom(a);
        b.montageRef = "n";
        assertFalse(b.matches(a), "and the asset");
        b.copyFrom(a);
        b.predictionKey = 5;
        assertFalse(b.matches(a), "and the play it belongs to");
        b.copyFrom(a);
        b.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        assertFalse(b.matches(a), "and how the play mixes in");
        b.copyFrom(a);
        b.turn = RootMotionTurn.LOCKED;
        assertFalse(b.matches(a), "and whether it may be turned");
        b.reset();
        assertTrue(b.isEmpty());
        assertTrue(b.matches(new MontageMoveIntentBlock()), "reset is the fresh block");
    }

    /**
     * Everything in the block came off the network. An op that is not one of the three asks for
     * nothing; a START with no asset would still cancel the running move, so it asks for nothing
     * too; the numbers are clamped and a NaN is discarded, because a NaN rate would poison the
     * velocity for the rest of the mover's life.
     */
    @Test
    void hostileValuesAreDisarmedOnArrival() {
        MontageMoveIntentBlock odd = new MontageMoveIntentBlock().start("m", 1e9f, 1e9f, 1);
        odd.op = 9;
        odd.sanitise();
        assertTrue(odd.isEmpty(), "an unknown op is no request");

        MontageMoveIntentBlock far = new MontageMoveIntentBlock().start("m", 1e9f, -1e9f, 1);
        far.sanitise();
        assertEquals(MontageMoveIntentBlock.MAX_POSITION, far.startPosition, 0f);
        assertEquals(-MontageMoveIntentBlock.MAX_RATE, far.playRate, 0f);
        assertTrue(far.isStart(), "clamped, still a request");

        MontageMoveIntentBlock poisoned = new MontageMoveIntentBlock().start("m", Float.NaN, Float.NaN, 1);
        poisoned.sanitise();
        assertEquals(0f, poisoned.startPosition, 0f);
        assertEquals(1f, poisoned.playRate, 0f, "a rate nobody could have meant falls back to real time");

        MontageMoveIntentBlock nameless = new MontageMoveIntentBlock().start("", 0f, 1f, 1);
        nameless.sanitise();
        assertTrue(nameless.isEmpty(), "a START naming no asset asks for nothing");

        MontageMoveIntentBlock endless = new MontageMoveIntentBlock()
                .start("x".repeat(MontageMoveIntentBlock.MAX_REF_LENGTH + 1), 0f, 1f, 1);
        endless.sanitise();
        assertTrue(endless.isEmpty(), "and neither does one whose reference cannot be one");

        // a clip played as a montage is named by the clip's reference and its recipe (DynamicMontage.ref)
        MontageMoveIntentBlock atTheCap = new MontageMoveIntentBlock()
                .start("x".repeat(MontageMoveIntentBlock.MAX_REF_LENGTH), 0f, 1f, 1);
        atTheCap.sanitise();
        assertTrue(atTheCap.isStart(), "one as long as a reference may be still asks");
        String longestClip = "file(./" + "x".repeat(256 - "file(./)".length()) + ")";
        MontageMoveIntentBlock clipAsMontage = new MontageMoveIntentBlock().start(
                new com.lowdragmc.entitystudio.core.montage.DynamicMontage(longestClip, "UpperBody", 0.25f, 0.25f, 2.5f)
                        .ref(), 0f, 1f, 1);
        clipAsMontage.sanitise();
        assertTrue(clipAsMontage.isStart(), "⭐ a clip with as long a reference as any had, played as a montage, still asks");

        MontageMoveIntentBlock cancel = new MontageMoveIntentBlock().cancel();
        cancel.sanitise();
        assertTrue(cancel.isCancel(), "a cancel needs no asset");
    }

    private static MoveIntent roundTrip(MoveIntent intent) {
        ESStateSchema<MoveIntent> schema = MoveIntent.schema();
        ESStateBytes out = new ESStateBytes(64);
        schema.write(intent, schema.allMask(), out);
        MoveIntent received = new MoveIntent(intent.seq());
        schema.read(received, schema.allMask(), ESStateBytes.reading(out.toByteArray()));
        return received;
    }
}
