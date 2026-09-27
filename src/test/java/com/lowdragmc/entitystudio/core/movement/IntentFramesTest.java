package com.lowdragmc.entitystudio.core.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>How the frames since the last tick become the tick's request</b> ({@link IntentFrames}) — the rule the body's
 * own handlers and every other object's writes into it are both held to.
 *
 * <p>Each assertion is a way the rule has already been, or could be, wrong: a push scaled by the frame rate, a tap
 * lost between two ticks, a tap delivered for ever, a held key dropped on a slow machine.
 */
class IntentFramesTest {

    private static MoveIntentBuilder taken(IntentFrames frames) {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        frames.drainInto(out);
        return out;
    }

    private static boolean jumps(MoveIntentBuilder out) {
        return MoveFlags.has(out.flags(), MoveFlags.JUMP);
    }

    // ---- the body's own frames ----

    /** A push is a level: three frames of half a push are half a push, not one and a half. */
    @Test
    void aPushIsTheLastFramesNotTheFramesSum() {
        IntentFrames own = new IntentFrames();
        for (int frame = 0; frame < 3; frame++) {
            own.beginFrame(0f, 0f);
            own.current().move(0.5f, 0f);
        }
        assertEquals(0.5f, taken(own).forward(), 1e-6f);
    }

    /** …while two writes in one frame are two producers, and add up, as a gather always has. */
    @Test
    void pushesInOneFrameAddUp() {
        IntentFrames own = new IntentFrames();
        own.beginFrame(0f, 0f);
        own.current().move(0.25f, 0f);
        own.current().move(0.5f, 0f);
        assertEquals(0.75f, taken(own).forward(), 1e-6f);
    }

    /** A value set in an earlier frame and not again is not the last frame's: levels are the last frame's. */
    @Test
    void aLevelIsTheLastFramesOrNothing() {
        IntentFrames own = new IntentFrames();
        own.beginFrame(0f, 0f);
        own.current().suggestMode(MovementModes.FLYING);
        own.beginFrame(0f, 0f);
        own.current().suggestMode(MovementModes.WALKING);
        assertEquals(MovementModes.WALKING, taken(own).peekCharacter().suggestedMovementMode);

        own.beginFrame(0f, 0f);
        own.current().suggestMode(MovementModes.FLYING);
        own.beginFrame(0f, 0f);
        assertFalse(taken(own).wrote(CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE), "the last frame asked nothing");
    }

    /** A tap that goes down and up between two ticks reaches the tick. */
    @Test
    void aTapBetweenTwoTicksReachesTheTick() {
        IntentFrames own = new IntentFrames();
        own.beginFrame(0f, 0f);
        own.current().flag(MoveFlags.JUMP, true);
        own.beginFrame(0f, 0f);   // let go
        assertTrue(jumps(taken(own)));
    }

    /** …once: the tick after it, with nothing pressed since, has no jump in it. */
    @Test
    void aTapIsTakenOnce() {
        IntentFrames own = new IntentFrames();
        own.beginFrame(0f, 0f);
        own.current().flag(MoveFlags.JUMP, true);
        own.beginFrame(0f, 0f);
        assertTrue(jumps(taken(own)));
        own.beginFrame(0f, 0f);
        assertFalse(jumps(taken(own)), "a new frame came, and pressed nothing");
    }

    /**
     * ⚠️ A key held in the last frame is still held on a tick no frame fell in — below 20 fps a tick can have none.
     * Read as released, a crouch stands up for a tick and goes down again.
     */
    @Test
    void aKeyHeldThroughATickWithNoFrameIsStillHeld() {
        IntentFrames own = new IntentFrames();
        own.beginFrame(0f, 0f);
        own.current().flag(MoveFlags.JUMP, true);
        assertTrue(jumps(taken(own)), "the tick with the frame");
        assertTrue(jumps(taken(own)), "and the one without, the key still down");
        own.beginFrame(0f, 0f);
        assertFalse(jumps(taken(own)), "until a frame lets it go");
    }

    /** …and the next frame does not hand on again what a tick already took from the last. */
    @Test
    void aFrameAfterATickDoesNotReplayTheLastFramesButtons() {
        IntentFrames own = new IntentFrames();
        own.beginFrame(0f, 0f);
        own.current().flag(MoveFlags.JUMP, true);
        taken(own);
        own.beginFrame(0f, 0f);   // released
        own.beginFrame(0f, 0f);
        assertFalse(jumps(taken(own)), "the press was taken by the tick before");
    }

    // ---- writes from outside ----

    /**
     * ⚠️ Another object pushing this body every frame of its own pushes it as far at any frame rate — the writes
     * are filed by the frame they arrive in, so three frames of half a push are half a push.
     */
    @Test
    void anOutsideWriterPerFrameDoesNotScaleWithTheFrameRate() {
        IntentFrames outside = new IntentFrames();
        for (int frame = 1; frame <= 3; frame++) {
            outside.at(frame, 0f, 0f).move(0.5f, 0f);
        }
        assertEquals(0.5f, taken(outside).forward(), 1e-6f);
    }

    /** Two outside writes in one frame add up, and a button any frame of them pressed is pressed. */
    @Test
    void outsideWritesCombineAsFramesDo() {
        IntentFrames outside = new IntentFrames();
        outside.at(1, 0f, 0f).flag(MoveFlags.JUMP, true);
        outside.at(2, 0f, 0f).move(0.25f, 0f);
        outside.at(2, 0f, 0f).move(0.25f, 0f);
        MoveIntentBuilder out = taken(outside);
        assertEquals(0.5f, out.forward(), 1e-6f);
        assertTrue(jumps(out));
    }

    /** Cleared after a tick takes them, outside writes are statements: nobody asking again asks nothing. */
    @Test
    void clearedOutsideWritesAreGone() {
        IntentFrames outside = new IntentFrames();
        outside.at(1, 0f, 0f).move(1f, 0f);
        outside.at(1, 0f, 0f).flag(MoveFlags.JUMP, true);
        taken(outside);
        outside.clear(0f, 0f);
        assertFalse(outside.touched());
        MoveIntentBuilder next = taken(outside);
        assertEquals(0f, next.forward(), 0f);
        assertFalse(jumps(next));
    }
}
