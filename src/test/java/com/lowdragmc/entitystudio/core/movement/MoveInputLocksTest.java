package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>A locked field is taken out of the request, whoever wrote it</b> — and only that field, only while locked, and a
 * button held through the lock does not fire the tick it goes (doc 57 §4.2).
 */
class MoveInputLocksTest {

    private static MoveIntentBuilder gathered() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        return out;
    }

    @Test
    void aLockedButtonIsTakenOutAndTheOthersStay() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(CharacterIntentBlock.JUMP, true);

        MoveIntentBuilder out = gathered();
        out.set(CharacterIntentBlock.JUMP, true)
                .set(CharacterIntentBlock.SPRINT, true)
                .move(1f, 0f);
        locks.clearLockedIn(out);

        CharacterIntentBlock asked = CharacterIntentBlock.of(out.build(0));
        assertFalse(asked.has(MoveFlags.JUMP), "the jump is taken out");
        assertTrue(asked.has(MoveFlags.SPRINT), "the sprint was not locked");
        assertEquals(1f, asked.forward, 1e-6f, "nor was the walk");
        assertFalse(out.wrote(CharacterIntentBlock.JUMP), "and the gather no longer says it wrote one");
    }

    @Test
    void walkingIsTheKeysPushAndAPathFollowersVelocityEachLockedOnItsOwn() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(CharacterIntentBlock.MOVE, true);
        locks.lock(CharacterIntentBlock.VELOCITY, true);

        MoveIntentBuilder keys = gathered();
        keys.move(0.5f, -0.5f);
        locks.clearLockedIn(keys);
        assertTrue(CharacterIntentBlock.of(keys.build(0)).isIdle(), "the push is gone");

        MoveIntentBuilder path = gathered();
        path.moveVelocity(3f, 0f, 4f);
        locks.clearLockedIn(path);
        CharacterIntentBlock asked = CharacterIntentBlock.of(path.build(0));
        assertEquals(MoveInputType.DIRECTIONAL_INTENT, asked.moveInputType, "a velocity request is no longer one");
        assertEquals(0f, asked.velocity.length(), 1e-6f);
    }

    @Test
    void locksStackAndTheLastReleaseFrees() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(CharacterIntentBlock.CROUCH, true);
        locks.lock(CharacterIntentBlock.CROUCH, true);
        assertEquals(2, locks.count(CharacterIntentBlock.CROUCH));

        locks.lock(CharacterIntentBlock.CROUCH, false);
        assertTrue(locks.isLocked(CharacterIntentBlock.CROUCH), "one window ending does not free the other's");
        locks.lock(CharacterIntentBlock.CROUCH, false);
        assertFalse(locks.isLocked(CharacterIntentBlock.CROUCH));

        locks.lock(CharacterIntentBlock.CROUCH, false);
        assertEquals(0, locks.count(CharacterIntentBlock.CROUCH), "a release nothing took stays at zero");
    }

    /**
     * ⭐ A jump pressed in the middle of a swing and held must not fire the tick the swing's lock goes: the simulation
     * takes the press from the held bit going up, and the lock had it down.
     */
    @Test
    void aButtonHeldThroughTheLockWaitsForItsRelease() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(CharacterIntentBlock.JUMP, true);
        locks.lock(CharacterIntentBlock.JUMP, false);
        assertTrue(locks.isWaitingForRelease(CharacterIntentBlock.JUMP));

        MoveIntentBuilder held = gathered();
        held.set(CharacterIntentBlock.JUMP, true);
        locks.clearLockedIn(held);
        assertFalse(CharacterIntentBlock.of(held.build(0)).has(MoveFlags.JUMP), "still down: still held back");

        MoveIntentBuilder released = gathered();
        released.move(1f, 0f);
        locks.clearLockedIn(released);
        assertFalse(locks.isWaitingForRelease(CharacterIntentBlock.JUMP), "let go of: forgotten");
        assertTrue(locks.isEmpty());

        MoveIntentBuilder pressed = gathered();
        pressed.set(CharacterIntentBlock.JUMP, true);
        locks.clearLockedIn(pressed);
        assertTrue(CharacterIntentBlock.of(pressed.build(0)).has(MoveFlags.JUMP), "pressed again: a jump");
    }

    /**
     * ⭐ A crouch is a level too: held through a swing, the body crouches as the swing lets go — not stands until shift
     * is pressed again.
     */
    @Test
    void aHeldLevelComesBackTheTickItsLockGoes() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(CharacterIntentBlock.CROUCH, true);
        locks.lock(CharacterIntentBlock.CROUCH, false);
        assertFalse(locks.isWaitingForRelease(CharacterIntentBlock.CROUCH));
        MoveIntentBuilder held = gathered();
        held.set(CharacterIntentBlock.CROUCH, true);
        locks.clearLockedIn(held);
        assertTrue(CharacterIntentBlock.of(held.build(0)).has(MoveFlags.SNEAK));
        assertTrue(
                CharacterIntentBlock.JUMP.waitsForRelease() && CharacterIntentBlock.TOGGLE_FLIGHT.waitsForRelease(),
                "the two the simulation acts on as they go down");
        assertFalse(CharacterIntentBlock.SPRINT.waitsForRelease()
                || CharacterIntentBlock.DESCEND.waitsForRelease()
                || CharacterIntentBlock.PRONE.waitsForRelease()
                || CharacterIntentBlock.MOVE.waitsForRelease());
    }

    /** A walk is a level, not a press: it comes back the tick its lock goes, which is what walking out of a swing is. */
    @Test
    void aPushDoesNotWaitForARelease() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(CharacterIntentBlock.MOVE, true);
        locks.lock(CharacterIntentBlock.MOVE, false);
        assertFalse(locks.isWaitingForRelease(CharacterIntentBlock.MOVE));
        assertTrue(locks.isEmpty());
    }

    @Test
    void clearingMintsNothing() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(CharacterIntentBlock.JUMP, true);
        MoveIntentBuilder untouched = gathered();
        locks.clearLockedIn(untouched);
        assertFalse(untouched.touched(), "a lock is not somebody steering");
        assertNull(untouched.peekCharacter(), "and a request nobody wrote stays one nobody wrote");
    }

    @Test
    void whatALockCanTakeOutIsWhatTheBlockSaid() {
        assertTrue(CharacterIntentBlock.MOVE.lockable());
        assertTrue(CharacterIntentBlock.VELOCITY.lockable());
        assertTrue(CharacterIntentBlock.JUMP.lockable());
        assertTrue(CharacterIntentBlock.CROUCH.lockable());
        assertTrue(CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE.lockable());
        assertFalse(CharacterIntentBlock.CONTROL_ROTATION.lockable(), "the view is the controller's look lock's");
        assertFalse(CharacterIntentBlock.ORIENTATION_INTENT.lockable(), "the facing is a turn window's");
        assertThrows(
                IllegalArgumentException.class,
                () -> new MoveInputLocks().lock(CharacterIntentBlock.CONTROL_ROTATION, true),
                "a lock that would take nothing out must not read as one that works");
    }

    /** ⭐ Another mod's block, declared with the one-line shapes, is lockable with nothing written for it. */
    @Test
    void anotherModsButtonIsLockableByDeclaringIt() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(Dash.DASH, true);

        MoveIntentBuilder out = gathered();
        out.set(Dash.DASH, true).set(Dash.POWER, 3f);
        locks.lock(Dash.POWER, true);
        locks.clearLockedIn(out);

        Dash dash = out.build(0).peek(Dash.TYPE);
        assertFalse(dash.pressed);
        assertEquals(1f, dash.power, 1e-6f, "a value goes back to its default");
    }

    /** A third party's block, as a mod would write it. */
    static final class Dash implements MoveIntentBlock {
        static final MoveIntentBlockType<Dash> TYPE = MoveIntentBlocks.register(
                "test:locks_dash",
                Dash::new,
                ESStateSchema.<Dash>builder()
                        .bool(
                                "pressed",
                                com.lowdragmc.entitystudio.core.state.ESStateField.NET,
                                d -> d.pressed,
                                (d, v) -> d.pressed = v)
                        .f32(
                                "power",
                                com.lowdragmc.entitystudio.core.state.ESStateField.NET,
                                d -> d.power,
                                (d, v) -> d.power = v)
                        .build());
        static final MoveInputField DASH = MoveInputField.button(TYPE, "dash", d -> d.pressed, (d, v) -> d.pressed = v);
        static final MoveInputField POWER = MoveInputField.value(
                TYPE, "power", MoveInputField.ValueType.FLOAT, 1f, d -> d.power, (d, v) -> d.power = v);

        boolean pressed;
        float power = 1f;

        @Override
        public void copyFrom(MoveIntentBlock other) {
            Dash o = (Dash) other;
            pressed = o.pressed;
            power = o.power;
        }

        @Override
        public boolean matches(MoveIntentBlock other) {
            return other instanceof Dash o && o.pressed == pressed && o.power == power;
        }

        @Override
        public void reset() {
            pressed = false;
            power = 1f;
        }
    }

    @Test
    void lockedListsWhatIsHeld() {
        MoveInputLocks locks = new MoveInputLocks();
        locks.lock(CharacterIntentBlock.JUMP, true);
        locks.lock(CharacterIntentBlock.MOVE, true);
        assertEquals(List.of(CharacterIntentBlock.JUMP, CharacterIntentBlock.MOVE), locks.locked());
        locks.reset();
        assertTrue(locks.isEmpty());
    }
}
