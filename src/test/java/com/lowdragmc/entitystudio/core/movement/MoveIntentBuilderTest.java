package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * How several things asking for movement at once add up to one request.
 *
 * <p>The rules are stated on the class and each of them is a decision that could reasonably have
 * gone the other way, so each of them gets an assertion. The one that is not a matter of taste is
 * <b>where the clamp happens</b>: clamping per contribution rather than once at the end makes the
 * answer depend on the order producers ran in, and tree order is not something an author thinks
 * about while dragging objects around.
 */
class MoveIntentBuilderTest {

    @Test
    void theAnalogueHalfAddsUp() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        out.move(0.3f, 0f);
        out.move(0.4f, 0.5f);

        MoveIntent intent = out.build(7);
        assertEquals(0.7f, CharacterIntentBlock.of(intent).forward, 1e-5f);
        assertEquals(0.5f, CharacterIntentBlock.of(intent).strafe, 1e-5f);
        assertEquals(7, intent.seq());
    }

    /**
     * Two producers each asking for everything is still one unit of everything.
     *
     * <p>And the direction survives: clamping is a scale, not a truncation, so "forward and right,
     * both fully" comes out as a 45° diagonal at unit length rather than as a square corner.
     */
    @Test
    void twoFullContributionsAreOneFullRequest() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        out.move(1f, 0f);
        out.move(0f, 1f);

        MoveIntent intent = out.build(0);
        float length =
                (float) Math.hypot(CharacterIntentBlock.of(intent).forward, CharacterIntentBlock.of(intent).strafe);
        assertEquals(1f, length, 1e-5f, "clamped to the unit disc");
        assertEquals(
                CharacterIntentBlock.of(intent).forward,
                CharacterIntentBlock.of(intent).strafe,
                1e-5f,
                "and still on the diagonal");
    }

    /**
     * Clamping is at the end, so the result does not depend on which producer ran first.
     *
     * <p>Clamping each contribution would make {@code 0.8 + 0.8} come out as {@code 1.0 + 0.8}
     * normalised — a different answer from {@code 0.8 + 0.8} normalised, and a different one again
     * if the two swapped places.
     */
    @Test
    void theOrderProducersRanInDoesNotChangeTheAnswer() {
        MoveIntentBuilder first = new MoveIntentBuilder();
        first.reset(0f, 0f);
        first.move(0.8f, 0.1f);
        first.move(0.8f, 0.9f);

        MoveIntentBuilder second = new MoveIntentBuilder();
        second.reset(0f, 0f);
        second.move(0.8f, 0.9f);
        second.move(0.8f, 0.1f);

        assertEquals(
                CharacterIntentBlock.of(first.build(0)).forward,
                CharacterIntentBlock.of(second.build(0)).forward,
                1e-6f);
        assertEquals(
                CharacterIntentBlock.of(first.build(0)).strafe, CharacterIntentBlock.of(second.build(0)).strafe, 1e-6f);
    }

    /** Bits are or-ed: one producer wanting to jump is enough, and none of them can veto. */
    @Test
    void flagsAreOredAndNeverCleared() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        out.flag(MoveFlags.JUMP, true);
        out.flag(MoveFlags.JUMP, false); // "I do not want to jump" is not a veto
        out.flag(MoveFlags.SPRINT, true);

        MoveIntent intent = out.build(0);
        assertTrue(CharacterIntentBlock.of(intent).has(MoveFlags.JUMP));
        assertTrue(CharacterIntentBlock.of(intent).has(MoveFlags.SPRINT));
    }

    /**
     * The seed is the body's own facing and does not count as somebody asking.
     *
     * <p>{@code touched} is what tells a mover the difference between "nobody is steering this" and
     * "somebody is steering it and asked for nothing", and the two need different treatment: the
     * first must leave hand-pushed intent alone, the second must actively mean stop. Seeding the
     * look direction is the mover talking to itself, so it must not set the flag.
     */
    @Test
    void seedingTheFacingIsNotAContribution() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(42f, -10f);

        assertFalse(out.touched(), "a seed is not a request");
        assertEquals(42f, out.yaw(), 1e-5f, "but forward still means forward along the body");
        assertEquals(-10f, out.pitch(), 1e-5f);

        out.move(0f, 0f);
        assertTrue(out.touched(), "asking for nothing is still asking");
    }

    /** Angles are single-valued, so the last producer with an opinion wins rather than averaging. */
    @Test
    void theLastLookWins() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        out.look(90f, 10f);
        out.look(-45f, -5f);

        MoveIntent intent = out.build(0);
        assertEquals(-45f, CharacterIntentBlock.of(intent).yaw, 1e-5f);
        assertEquals(-5f, CharacterIntentBlock.of(intent).pitch, 1e-5f);
    }

    /**
     * A producer that speaks only in its own block is still steering.
     *
     * <p>Without this, a prefab whose entire input is one custom button would look unsteered, and
     * {@code gatherAndApply} would never apply the request it just built — the button would work in
     * a unit test and do nothing in the world.
     */
    @Test
    void writingOnlyACustomBlockCountsAsAContribution() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        out.block(MoveIntentTest.ParryBlock.TYPE).held = true;

        assertTrue(out.touched());
        MoveIntent intent = out.build(0);
        assertTrue(intent.peek(MoveIntentTest.ParryBlock.TYPE).held);
    }

    /**
     * ⚠️ <b>Reading the builder must not turn it into a contribution.</b>
     *
     * <p>The readers answer from the character block, which is created lazily — so a reader written
     * to go through the same accessor the writers do would mint it, and minting is what sets
     * {@code touched}. The symptom would be every mover in the world reporting itself as steered as
     * soon as anything asked it a question, which is the exact fault
     * {@code gatherAndApply}'s branch exists to avoid.
     */
    @Test
    void readingTheBuilderIsNotAContribution() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(30f, 5f);

        out.forward();
        out.strafe();
        out.yaw();
        out.pitch();
        out.flags();

        assertFalse(out.touched(), "asking is not asking for something");
        assertEquals(30f, out.yaw(), 1e-5f, "and the answer is still the seed");
        assertEquals(MoveFlags.NONE, out.flags());
    }

    /**
     * A request nobody wrote anything character-shaped into does not carry a character block.
     *
     * <p>Six fields on the wire, every tick, for a lift that has no stick — the whole reason the
     * request became a collection was to stop paying that.
     */
    @Test
    void anUntouchedBuilderMintsNoCharacterBlock() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(30f, 5f);
        assertNull(out.build(0).peek(CharacterIntentBlock.TYPE));
    }
}
