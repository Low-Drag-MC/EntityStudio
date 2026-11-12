package com.lowdragmc.entitystudio.core.movement.instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.junit.jupiter.api.Test;

/**
 * <b>What each instant effect does to a body</b>, and that it survives the wire.
 *
 * <p>The channel exists so an impulse applied by a predicting client is applied identically by the
 * server simulating the same tick — so "it encodes and decodes to the same thing" is not a
 * housekeeping test here, it is the property the feature is for.
 */
class InstantMoveEffectTest {

    /** A context that records the teleport rather than owning a body. */
    private static final class Recording implements InstantMoveEffect.Context {
        double x;
        double y;
        double z;
        boolean teleported;
        private final MoveEnv env = new MoveEnv();
        private final SharedSettings settings = SharedSettings.defaults();

        /** Set to false to stand in for a destination the body does not fit in. */
        boolean allowTeleport = true;

        @Override
        public boolean teleportTo(double x, double y, double z) {
            if (!allowTeleport) {
                return false;
            }
            this.x = x;
            this.y = y;
            this.z = z;
            this.teleported = true;
            return true;
        }

        boolean reentered;

        @Override
        public void reenterMode() {
            reentered = true;
        }

        /** The modes this stand-in body has; anything else is a mode it does not. */
        java.util.Set<String> modes = new java.util.HashSet<>(java.util.List.of(
                com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING,
                com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING,
                com.lowdragmc.entitystudio.core.movement.MovementModes.FLYING,
                com.lowdragmc.entitystudio.core.movement.MovementModes.SWIMMING));

        @Override
        public boolean hasMode(String modeId) {
            return modes.contains(modeId);
        }

        @Override
        public MoveEnv env() {
            return env;
        }

        @Override
        public SharedSettings settings() {
            return settings;
        }
    }

    private static <T extends InstantMoveEffect> T roundTrip(T effect) {
        ESStateBytes out = new ESStateBytes(32);
        effect.write(out);
        @SuppressWarnings("unchecked")
        T back = (T) effect.type().create();
        back.read(ESStateBytes.reading(out.toByteArray()));
        return back;
    }

    @Test
    void aTeleportPutsTheBodySomewhereAndMayTurnIt() {
        MoveState state = new MoveState();
        state.yaw = 10f;
        Recording context = new Recording();

        assertTrue(roundTrip(TeleportEffect.to(1.5, 64, -3.25)).apply(state, context));
        assertTrue(context.teleported);
        assertEquals(1.5, context.x, 1e-9);
        assertEquals(64, context.y, 1e-9);
        assertEquals(-3.25, context.z, 1e-9);
        assertEquals(10f, state.yaw, 1e-4f, "keepFacing leaves the facing alone");

        roundTrip(TeleportEffect.to(0, 0, 0).facing(90f)).apply(state, context);
        assertEquals(90f, state.yaw, 1e-4f, "and asking for a facing sets the STATE's, not only the body's");
    }

    /**
     * ⭐⭐ <b>A teleport that finds nowhere to land does not half-happen.</b>
     *
     * <p>Unreal's {@code TeleportTo} resolves the destination and can refuse; ours does the same,
     * and the point of the return value is this test. A teleport that turned the body and then
     * failed to move it would be exactly the partially-applied effect this whole channel exists to
     * avoid — and it would be invisible, because the facing is not where anybody looks when a
     * teleport does not happen.
     */
    @Test
    void aTeleportWithNowhereToLandChangesNothing() {
        MoveState state = new MoveState();
        state.yaw = 10f;
        Recording blocked = new Recording();
        blocked.allowTeleport = false;

        assertFalse(
                roundTrip(TeleportEffect.to(1.5, 64, -3.25).facing(90f)).apply(state, blocked),
                "it says it did not happen");
        assertFalse(blocked.teleported);
        assertEquals(10f, state.yaw, 1e-4f, "and the facing is untouched — no half-applied effect");
    }

    /**
     * ⚠️ Replaces rather than adds, which is Unreal's behaviour: a body already falling fast would
     * otherwise get a jump that barely showed, so the same button would do different things
     * depending on when it was pressed.
     */
    @Test
    void aJumpImpulseReplacesTheVerticalAndLeavesTheRest() {
        MoveState state = new MoveState();
        state.velocity.set(3f, -12f, 4f);

        assertTrue(roundTrip(JumpImpulseEffect.of(8f)).apply(state, new Recording()));
        assertEquals(8f, state.velocity.y, 1e-4f, "the fall is replaced, not added to");
        assertEquals(3f, state.velocity.x, 1e-4f, "and a running jump keeps its run");
        assertEquals(4f, state.velocity.z, 1e-4f);
    }

    /**
     * ⭐ Into the mover's own air mode — Unreal reads {@code AirMovementModeName} off the shared
     * settings. It used to name the stock falling mode outright, so a mover whose air is a glide
     * jumped into a mode its settings never mentioned.
     */
    @Test
    void aJumpImpulseGoesIntoTheMoversOwnAirMode() {
        MoveState state = new MoveState();
        state.modeId = com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING;
        Recording context = new Recording();
        context.settings.characterMovement().airMovementMode =
                com.lowdragmc.entitystudio.core.movement.MovementModes.FLYING;

        roundTrip(JumpImpulseEffect.of(8f)).apply(state, context);

        assertEquals(com.lowdragmc.entitystudio.core.movement.MovementModes.FLYING, state.modeId);
    }

    /**
     * ⚠️ And only into a mode the body has — Unreal's state machine refuses one it does not
     * ({@code MovementModeStateMachine.cpp:166-173}). Written blind, the body was in no mode at all
     * and the solver skipped every tick of it: a jump that froze it where it stood.
     */
    @Test
    void aJumpImpulseIntoAModeTheBodyLacksLeavesTheMode() {
        MoveState state = new MoveState();
        state.modeId = com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING;
        Recording context = new Recording();
        context.modes.remove(com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING);

        roundTrip(JumpImpulseEffect.of(8f)).apply(state, context);

        assertEquals(com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING, state.modeId);
        assertEquals(8f, state.velocity.y, 1e-4f, "and still jumps");
    }

    /**
     * ⭐ A jump off a moving platform keeps the platform's velocity — Unreal's
     * ({@code BasicInstantMovementEffects.cpp:224-246}). The body used to leave the deck with only
     * its own, and the deck sailed on beneath it.
     */
    @Test
    void aJumpImpulseKeepsThePlatformsVelocity() {
        MoveState state = new MoveState();
        state.velocity.set(1f, 0f, 0f);
        Recording context = new Recording();
        context.env.baseVelocity.set(6f, 0.5f, 0f);

        roundTrip(JumpImpulseEffect.of(8f)).apply(state, context);

        assertEquals(7f, state.velocity.x, 1e-4f, "its own run and the deck's");
        assertEquals(8.5f, state.velocity.y, 1e-4f, "and the deck's rise on top of the jump");
    }

    @Test
    void applyVelocitySetsOrAdds() {
        MoveState set = new MoveState();
        set.velocity.set(5f, 5f, 5f);
        roundTrip(ApplyVelocityEffect.of(1f, 2f, 3f)).apply(set, new Recording());
        assertEquals(1f, set.velocity.x, 1e-4f);
        assertEquals(2f, set.velocity.y, 1e-4f);
        assertEquals(3f, set.velocity.z, 1e-4f);

        MoveState added = new MoveState();
        added.velocity.set(5f, 5f, 5f);
        roundTrip(ApplyVelocityEffect.of(1f, 2f, 3f).additive(true)).apply(added, new Recording());
        assertEquals(6f, added.velocity.x, 1e-4f);
        assertEquals(7f, added.velocity.y, 1e-4f);
        assertEquals(8f, added.velocity.z, 1e-4f);
    }

    /**
     * ⭐ The mode is forced <b>before</b> the impulse, and that ordering is the point of the field:
     * a launch left in the walking mode has its impulse eaten by ground friction on the same tick.
     */
    @Test
    void applyVelocityCanForceTheModeFirst() {
        MoveState state = new MoveState();
        state.modeId = "es:walking";
        roundTrip(ApplyVelocityEffect.of(0f, 9f, 0f).forcing("es:falling")).apply(state, new Recording());
        assertEquals("es:falling", state.modeId);
        assertEquals(9f, state.velocity.y, 1e-4f);

        MoveState untouched = new MoveState();
        untouched.modeId = "es:walking";
        roundTrip(ApplyVelocityEffect.of(0f, 9f, 0f)).apply(untouched, new Recording());
        assertEquals("es:walking", untouched.modeId, "and a blank mode leaves it alone");
    }

    /**
     * ⭐ <b>Changing the mode is an instant effect</b> — Unreal's own summary of this channel lists
     * "changing Movement Modes directly" as one of its uses, which is why there is no fourth
     * channel for {@code QueueNextMode}.
     */
    @Test
    void changingModeSaysWhetherAnythingChanged() {
        MoveState state = new MoveState();
        state.modeId = "es:walking";

        assertTrue(roundTrip(ChangeModeEffect.to("es:falling")).apply(state, new Recording()));
        assertEquals("es:falling", state.modeId);

        // ⚠️ Answering false for a no-op is the contract: the caller uses it to decide whether the
        // mode has to be re-read, and saying "changed" when nothing did costs that every tick.
        assertFalse(
                roundTrip(ChangeModeEffect.to("es:falling")).apply(state, new Recording()),
                "already there, and not asked to re-enter");
        assertFalse(
                roundTrip(ChangeModeEffect.to("")).apply(state, new Recording()), "and a blank id does nothing at all");
    }

    /**
     * A mode an effect put the body in was <b>asked for</b> ({@link MoveState#modeRequested}), which
     * is what lets flight entered this way stay without the game's leave to fly — and a velocity that
     * names no mode leaves the mark as it found it.
     */
    @Test
    void aModeAnEffectPutsTheBodyInIsOneItAskedFor() {
        MoveState state = new MoveState();
        state.modeId = "es:walking";
        roundTrip(ChangeModeEffect.to("es:flying")).apply(state, new Recording());
        assertTrue(state.modeRequested, "queued");

        MoveState forced = new MoveState();
        forced.modeId = "es:walking";
        roundTrip(ApplyVelocityEffect.of(0f, 9f, 0f).forcing("es:falling")).apply(forced, new Recording());
        assertTrue(forced.modeRequested, "forced along with a velocity");

        MoveState pushed = new MoveState();
        pushed.modeId = "es:walking";
        roundTrip(ApplyVelocityEffect.of(0f, 9f, 0f)).apply(pushed, new Recording());
        assertFalse(pushed.modeRequested, "a push alone asks for no mode");

        // ⚠️ and asking for the mode the body is already in asks for it all the same: flight a
        // rule let it into is flight the game now means it to keep
        MoveState already = new MoveState();
        already.modeId = "es:flying";
        assertFalse(roundTrip(ChangeModeEffect.to("es:flying")).apply(already, new Recording()), "nothing changed");
        assertTrue(already.modeRequested, "but it is there by request now");

        MoveState forcedAgain = new MoveState();
        forcedAgain.modeId = "es:flying";
        roundTrip(ApplyVelocityEffect.of(0f, 9f, 0f).forcing("es:flying")).apply(forcedAgain, new Recording());
        assertTrue(forcedAgain.modeRequested, "forced where it already was");
    }

    /**
     * ⚠️⚠️ <b>A mode the body does not have is ignored</b>, as Unreal's {@code QueueNextMode}
     * ignores an unregistered one. Written, it froze the body: the solver finds no mode of that name
     * and returns from every tick — and a request can suggest a mode now, so a client could do it
     * to its own body on purpose.
     *
     * <p>And said, as Unreal says it ({@code MovementModeStateMachine.cpp:172}): ignored in silence, a mode
     * name that does not match is indistinguishable from one that was never asked for.
     */
    @Test
    void aModeTheBodyDoesNotHaveIsIgnoredAndSaidSo() {
        WarnOnce.forget();
        MoveState state = new MoveState();
        state.modeId = "es:walking";

        assertFalse(ChangeModeEffect.to("mymod:no_such_mode").apply(state, new Recording()));
        assertEquals("es:walking", state.modeId, "still walking, not in no mode at all");
        assertTrue(WarnOnce.said(ChangeModeEffect.UNREGISTERED_MODE), "and it said so");

        WarnOnce.forget();
        MoveState pushed = new MoveState();
        pushed.modeId = "es:walking";
        roundTrip(ApplyVelocityEffect.of(0f, 9f, 0f).forcing("mymod:no_such_mode"))
                .apply(pushed, new Recording());
        assertEquals("es:walking", pushed.modeId, "nor by a velocity that forces it");
        assertFalse(pushed.modeRequested);
        assertEquals(9f, pushed.velocity.y, 1e-4f, "which still pushes");
        assertTrue(WarnOnce.said(ChangeModeEffect.UNREGISTERED_MODE), "and that said so too");
    }

    /**
     * ⚠️⚠️ Re-entering has to be <b>said out loud</b>, because the hooks are fired from a
     * before/after comparison of the id and a re-entry is invisible to that by definition.
     */
    @Test
    void reenteringAsksForTheHooksExplicitly() {
        MoveState state = new MoveState();
        state.modeId = "es:walking";

        Recording plain = new Recording();
        ChangeModeEffect.to("es:walking").apply(state, plain);
        assertFalse(plain.reentered, "no re-entry was asked for");

        Recording asked = new Recording();
        assertTrue(roundTrip(ChangeModeEffect.to("es:walking").reentering(true)).apply(state, asked));
        assertTrue(asked.reentered, "and one that was, was");
    }

    /** A queue applies in order and empties itself — an effect lives exactly one tick. */
    @Test
    void applyingAQueueConsumesIt() {
        InstantEffectQueue queue = new InstantEffectQueue();
        queue.add(ApplyVelocityEffect.of(1f, 0f, 0f));
        queue.add(ApplyVelocityEffect.of(0f, 0f, 5f).additive(true));

        MoveState state = new MoveState();
        assertTrue(queue.applyAll(state, new Recording()));
        assertEquals(1f, state.velocity.x, 1e-4f, "the first ran");
        assertEquals(5f, state.velocity.z, 1e-4f, "then the second, on the first's result");
        assertTrue(queue.isEmpty(), "and it is gone");
        assertFalse(queue.applyAll(state, new Recording()), "a second tick has nothing to do");
    }
}
