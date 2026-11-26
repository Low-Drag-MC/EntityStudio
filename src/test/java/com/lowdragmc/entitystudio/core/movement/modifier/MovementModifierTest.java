package com.lowdragmc.entitystudio.core.movement.modifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.ClimbingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FallingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateValues;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The modifier channel's rules, each one stated as the thing that would break without it. */
class MovementModifierTest {

    private static final float DT = 1f / 20f;

    private static MovementModifier.Context contextFor(MoveState state) {
        return () -> state;
    }

    /** Runs one tick of the group: flush, then derive. */
    private static SharedSettings tick(MoveState state, SharedSettings authored, SharedSettings into) {
        state.modifiers.flush(DT, contextFor(state));
        state.modifiers.deriveSettings(authored, into, state);
        return into;
    }

    // ---- the central claim: settings are derived, never written ----

    /**
     * The authored settings are never touched, so a modifier needs no cleanup. Unreal writes the mover's properties on
     * start and restores them from the class default object on end, and a rollback has to pair those up again by hand
     * ({@code RollbackModifiers}). Deriving means "stopped being applied" is the cleanup, with nothing to pair.
     */
    @Test
    void theAuthoredSettingsAreNeverWritten() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        float wasSpeed = authored.characterMovement().maxSpeed;

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 1f));
        tick(state, authored, derived);

        assertEquals(wasSpeed * 0.5f, derived.characterMovement().maxSpeed, 1e-4f, "the derived copy is slowed");
        assertEquals(
                wasSpeed,
                authored.characterMovement().maxSpeed,
                1e-4f,
                "and the authored settings are exactly as the author left them");

        // and when it is gone, deriving again simply produces the authored values
        state.modifiers.clear();
        state.modifiers.deriveSettings(authored, derived, state);
        assertEquals(wasSpeed, derived.characterMovement().maxSpeed, 1e-4f, "no cleanup was needed anywhere");
    }

    /** A cap holds over a haste whichever started first: a ceiling is applied after every scale. */
    @Test
    void aCapHoldsOverAHasteWhicheverCameFirst() {
        SharedSettings authored = SharedSettings.defaults();
        float cap = authored.characterMovement().maxSpeed * 0.8f;

        MoveState capFirst = new MoveState();
        capFirst.modifiers.queue(SpeedCapModifier.of(cap, -1f));
        tick(capFirst, authored, SharedSettings.defaults());
        capFirst.modifiers.queue(ScaledSpeedModifier.of(1.5f, -1f));
        SharedSettings afterHaste = tick(capFirst, authored, SharedSettings.defaults());

        MoveState hasteFirst = new MoveState();
        hasteFirst.modifiers.queue(ScaledSpeedModifier.of(1.5f, -1f));
        tick(hasteFirst, authored, SharedSettings.defaults());
        hasteFirst.modifiers.queue(SpeedCapModifier.of(cap, -1f));
        SharedSettings afterCap = tick(hasteFirst, authored, SharedSettings.defaults());

        assertEquals(cap, afterHaste.characterMovement().maxSpeed, 1e-4f, "the cap, though the haste came after it");
        assertEquals(cap, afterCap.characterMovement().maxSpeed, 1e-4f, "the cap, the haste before it");
    }

    /** Acceleration and braking move with the speed, or the slow reads as applying to the wrong thing. */
    @Test
    void aSlowScalesHowQuicklyTheSpeedIsReachedToo() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        float wasAccel = authored.characterMovement().acceleration;
        float wasBraking = authored.characterMovement().deceleration;

        state.modifiers.queue(ScaledSpeedModifier.of(0.25f, 1f));
        tick(state, authored, derived);

        assertEquals(wasAccel * 0.25f, derived.characterMovement().acceleration, 1e-3f);
        assertEquals(wasBraking * 0.25f, derived.characterMovement().deceleration, 1e-3f);
    }

    /**
     * A slow reaches the water and the air, not just the ground: the defect the settings collection was built to fix.
     * A modifier derives settings, so a number kept on a mode is one it cannot touch; with the swim and fly speeds on
     * {@code SwimmingMode} and {@code FlyingMode}, every movement debuff silently stopped applying in a pond or in the
     * air.
     */
    @Test
    void aSlowReachesTheSwimAndFlySpeedsToo() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        float wasSwim = authored.get(SwimmingSettings.TYPE).swimSpeed;
        float wasRise = authored.get(SwimmingSettings.TYPE).verticalSwimSpeed;
        float wasFly = authored.get(FlightSettings.TYPE).flySpeed;
        float wasClimb = authored.get(FlightSettings.TYPE).verticalSpeed;

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 1f));
        tick(state, authored, derived);

        assertEquals(wasSwim * 0.5f, derived.get(SwimmingSettings.TYPE).swimSpeed, 1e-4f, "a slowed body swims slowly");
        assertEquals(
                wasRise * 0.5f,
                derived.get(SwimmingSettings.TYPE).verticalSwimSpeed,
                1e-4f,
                "and surfaces slowly, or the slow is a sideways-only debuff");
        assertEquals(wasFly * 0.5f, derived.get(FlightSettings.TYPE).flySpeed, 1e-4f, "a slowed body flies slowly");
        assertEquals(wasClimb * 0.5f, derived.get(FlightSettings.TYPE).verticalSpeed, 1e-4f);

        assertEquals(
                wasSwim,
                authored.get(SwimmingSettings.TYPE).swimSpeed,
                1e-4f,
                "and the author's numbers are untouched, as ever");
    }

    /**
     * A slow reaches the ladder, and leaves the fall alone. The climb speeds are settings for this; air control
     * and terminal velocity are settings too, but a slow changes neither in vanilla or in Unreal.
     */
    @Test
    void aSlowReachesTheClimbSpeedsButNotTheFallingNumbers() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        ClimbingSettings ladder = authored.get(ClimbingSettings.TYPE);
        FallingSettings air = authored.get(FallingSettings.TYPE);

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 1f));
        tick(state, authored, derived);

        assertEquals(ladder.climbSpeed * 0.5f, derived.get(ClimbingSettings.TYPE).climbSpeed, 1e-4f, "sideways");
        assertEquals(
                ladder.climbUpSpeed,
                derived.get(ClimbingSettings.TYPE).climbUpSpeed,
                1e-4f,
                "not the lift: a slow does not slow a climb up, as in vanilla");
        assertEquals(
                ladder.slideSpeed,
                derived.get(ClimbingSettings.TYPE).slideSpeed,
                1e-4f,
                "the slide limit is a safety clamp, not the body's own speed, as sinking is in water");
        assertEquals(
                air.airControl, derived.get(FallingSettings.TYPE).airControl, 1e-4f, "a slow is not less steering");
        assertEquals(air.terminalVelocity, derived.get(FallingSettings.TYPE).terminalVelocity, 1e-4f);
    }

    /** And a cap is a cap wherever the body is, or it is a cap a player can step out of. */
    @Test
    void aSpeedCapHoldsInWaterInFlightAndOnALadderToo() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();

        state.modifiers.queue(SpeedCapModifier.of(1f, 1f));
        tick(state, authored, derived);

        assertEquals(1f, derived.characterMovement().maxSpeed, 1e-4f);
        assertEquals(1f, derived.get(SwimmingSettings.TYPE).swimSpeed, 1e-4f);
        assertEquals(1f, derived.get(FlightSettings.TYPE).flySpeed, 1e-4f);
        assertEquals(1f, derived.get(ClimbingSettings.TYPE).climbSpeed, 1e-4f);
    }

    /**
     * A project's own modifier reaches air control, which Unreal keeps on its falling mode and we keep in a
     * bundle for exactly this. Through the solver, so what is pinned is a body steering harder in the air rather than
     * a field holding a number.
     */
    @Test
    void aCustomModifierChangesAirControl() {
        SharedSettings authored = SharedSettings.defaults();
        float acceleration = authored.characterMovement().acceleration;
        float airControl = authored.get(FallingSettings.TYPE).airControl;

        float plain = airSpeedAfterOneTick();
        float steered = airSpeedAfterOneTick(new SetAirControl(1f));

        assertEquals(acceleration * airControl * DT, plain, 1e-4f, "the authored air control");
        assertEquals(acceleration * DT, steered, 1e-4f, "full air control: the ground's acceleration, in the air");
    }

    /** How fast a body falling through open air is going sideways after one tick of the stick forward. */
    private static float airSpeedAfterOneTick(MovementModifier... modifiers) {
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        state.block(CharacterMoveBlock.TYPE);
        for (MovementModifier modifier : modifiers) {
            state.modifiers.queue(modifier);
        }
        MoveInput forward = new MoveInput();
        forward.dt = DT;
        forward.intent.set(0f, 0f, 1f);
        MoveExecutor openAir = (delta, out) -> {
            out.reset();
            out.moved.set(delta);
        };
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        // as the mover does it: the tick's settings derived first, then the step under them
        SharedSettings settings =
                MoveSolver.deriveSettings(state, DT, SharedSettings.defaults(), scratch, contextFor(state));
        MoveSolver.step(
                state, forward, new MoveEnv(), settings, MovementModes.character(new ModeTable()), openAir, scratch);
        assertEquals(MovementModes.FALLING, state.modeId, "still in the air");
        return (float) Math.hypot(state.velocity.x, state.velocity.z);
    }

    /**
     * A modifier reaching for a bundle this mover does not carry does nothing rather than throwing. A flying sword that
     * declared no swimming numbers is a perfectly good mover, and a slow cast on it must slow whatever it does have.
     */
    @Test
    void aModifierOnAMoverWithoutThoseBundlesIsHarmless() {
        MoveState state = new MoveState();
        SharedSettings authored = new SharedSettings();
        authored.install(CharacterMovementSettings.TYPE);
        SharedSettings derived = new SharedSettings();
        float wasSpeed = authored.characterMovement().maxSpeed;

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 1f));
        tick(state, authored, derived);

        assertEquals(wasSpeed * 0.5f, derived.characterMovement().maxSpeed, 1e-4f);
        assertNull(derived.get(SwimmingSettings.TYPE), "and no bundle was conjured into existence");
    }

    // ---- lifetimes ----

    /**
     * A queued modifier becomes active at the start of the next tick, never part-way through the one that queued it;
     * otherwise it would apply to some substeps of a tick and not others, depending on how the tick was divided.
     */
    @Test
    void aQueuedModifierStartsOnTheNextTick() {
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 10f));
        assertEquals(0, state.modifiers.activeCount(), "not active the moment it is queued");
        assertEquals(1, state.modifiers.queuedCount());

        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, state.modifiers.activeCount(), "active from the next tick");
        assertEquals(0, state.modifiers.queuedCount());
    }

    /** A duration expires it, and the tick it expires on is one it no longer applies to. */
    @Test
    void aDurationEndsIt() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 3 * DT));

        for (int i = 0; i < 3; i++) {
            tick(state, authored, derived);
            assertEquals(1, state.modifiers.activeCount(), "still running at tick " + i);
            assertNotEquals(authored.characterMovement().maxSpeed, derived.characterMovement().maxSpeed, 1e-4f);
        }
        tick(state, authored, derived);
        assertEquals(0, state.modifiers.activeCount(), "gone once its duration is up");
        assertEquals(
                authored.characterMovement().maxSpeed,
                derived.characterMovement().maxSpeed,
                1e-4f,
                "and the settings are the authored ones again");
    }

    /** Unreal's "0 means exactly one tick". */
    @Test
    void aZeroDurationAppliesForExactlyOneTick() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 0f));

        tick(state, authored, derived);
        assertEquals(1, state.modifiers.activeCount(), "it gets its one tick");
        assertEquals(authored.characterMovement().maxSpeed * 0.5f, derived.characterMovement().maxSpeed, 1e-4f);

        tick(state, authored, derived);
        assertEquals(0, state.modifiers.activeCount(), "and only one");
    }

    /** A negative duration never expires — it has to be cancelled. */
    @Test
    void aNegativeDurationLastsUntilCancelled() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        int handle = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f));

        for (int i = 0; i < 100; i++) {
            tick(state, authored, derived);
        }
        assertEquals(1, state.modifiers.activeCount(), "five seconds later it is still there");

        assertTrue(state.modifiers.cancel(handle));
        tick(state, authored, derived);
        assertEquals(0, state.modifiers.activeCount());
        assertEquals(authored.characterMovement().maxSpeed, derived.characterMovement().maxSpeed, 1e-4f);
    }

    // ---- handles and tags ----

    @Test
    void aHandleCancelsExactlyItsOwn() {
        MoveState state = new MoveState();
        int slow = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("slow")));
        int other = state.modifiers.queue(ScaledSpeedModifier.of(2f, -1f).tagged(GameplayTag.of("haste")));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(2, state.modifiers.activeCount());

        assertTrue(state.modifiers.cancel(slow));
        assertEquals(1, state.modifiers.activeCount(), "the other one is untouched");
        assertFalse(state.modifiers.cancel(slow), "and cancelling it twice is not an error");
        assertTrue(state.modifiers.cancel(other));
    }

    @Test
    void aTagCancelsEveryModifierCarryingIt() {
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("curse")));
        state.modifiers.queue(ScaledSpeedModifier.of(2f, -1f).tagged(GameplayTag.of("blessing")));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(2, state.modifiers.activeCount());

        assertTrue(state.modifiers.cancelByTag(GameplayTag.of("curse"), false));
        assertEquals(1, state.modifiers.activeCount(), "only the blessing is left");
        assertFalse(state.modifiers.cancelByTag(GameplayTag.of("nosuch"), false));
    }

    /**
     * One per kind is Unreal's rule, and its own note admits the limitation. Ours narrows it by tag, so two different
     * slows both apply and two copies of the same one do not stack.
     */
    @Test
    void theSameModifierDoesNotStackButADifferentOneDoes() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        tick(state, authored, derived);
        assertEquals(1, state.modifiers.activeCount(), "the second copy of the same slow is dropped");
        assertEquals(authored.characterMovement().maxSpeed * 0.5f, derived.characterMovement().maxSpeed, 1e-4f);

        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("wound")));
        tick(state, authored, derived);
        assertEquals(2, state.modifiers.activeCount(), "a different one is a different modifier");
        assertEquals(
                authored.characterMovement().maxSpeed * 0.25f,
                derived.characterMovement().maxSpeed,
                1e-4f,
                "and two of them compose");
    }

    /**
     * The copy that does not stack is told so: no handle, rather than a fresh one naming nothing. It was handed a handle
     * that cancelled nothing and read "not active" a tick later while the slow it asked for ran on.
     */
    @Test
    void aCopyThatWouldBeDroppedIsRefusedWithNoHandle() {
        MoveState state = new MoveState();
        int first = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        assertNotEquals(MovementModifier.NO_HANDLE, first);
        assertEquals(
                MovementModifier.NO_HANDLE,
                state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud"))),
                "the same one queued beside it");
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(
                MovementModifier.NO_HANDLE,
                state.modifiers.queue(ScaledSpeedModifier.of(0.25f, 3f).tagged(GameplayTag.of("mud"))),
                "and while it runs");
        assertEquals(0, state.modifiers.queuedCount(), "nothing was queued to be dropped");
        assertTrue(state.modifiers.cancel(first), "the one there still answers to its own handle");
    }

    /** One running out at the next flush is gone by the time a new one would start, so the new one is taken. */
    @Test
    void aCopyQueuedAsTheOneThereRunsOutIsTaken() {
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, DT).tagged(GameplayTag.of("mud")));
        state.modifiers.flush(DT, contextFor(state));
        assertTrue(state.modifiers.activeAt(0).isFinished(), "the premise: it ends at the next flush");

        int next = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        assertNotEquals(MovementModifier.NO_HANDLE, next);
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, state.modifiers.activeCount());
        assertEquals(next, state.modifiers.activeAt(0).handle(), "the new one runs, under the handle given");
    }

    // ---- the other two kinds ----

    /**
     * A cap only ever lowers, and two caps give the lower of the two: the reason it is not {@link ScaledSpeedModifier}
     * with a small number. Two scales multiply, so two half-slows make a quarter, right for debuffs and wrong for
     * terrain, where two overlapping patches of mud are not four times as thick.
     */
    @Test
    void aSpeedCapLowersAndTwoCapsGiveTheLower() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        float top = authored.characterMovement().maxSpeed;

        state.modifiers.queue(SpeedCapModifier.of(top + 10f, -1f).tagged(GameplayTag.of("generous")));
        tick(state, authored, derived);
        assertEquals(top, derived.characterMovement().maxSpeed, 1e-4f, "a cap above the body's own speed does nothing");

        state.modifiers.queue(SpeedCapModifier.of(1f, -1f).tagged(GameplayTag.of("mud")));
        tick(state, authored, derived);
        assertEquals(1f, derived.characterMovement().maxSpeed, 1e-4f, "the lower cap is the one that is felt");

        state.modifiers.queue(SpeedCapModifier.of(2f, -1f).tagged(GameplayTag.of("snow")));
        tick(state, authored, derived);
        assertEquals(
                1f,
                derived.characterMovement().maxSpeed,
                1e-4f,
                "and a third, looser one does not loosen the tighter — caps do not compose upwards");
    }

    /** And it leaves acceleration alone: a cap answers "how fast", not "how quickly you get there". */
    @Test
    void aSpeedCapDoesNotTouchAcceleration() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();

        state.modifiers.queue(SpeedCapModifier.of(0.5f, -1f));
        tick(state, authored, derived);
        assertEquals(authored.characterMovement().acceleration, derived.characterMovement().acceleration, 1e-4f);
        assertEquals(authored.characterMovement().deceleration, derived.characterMovement().deceleration, 1e-4f);
    }

    /**
     * A turn rate scale is a number on Unreal's {@code TurningRate}: half turns at half the rate, and a scale of
     * nothing is a rate of nothing, which is all that stops a body turning by rate (there is no settings flag for it).
     */
    @Test
    void aTurnScaleScalesTheRateAndZeroStopsIt() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        float rate = authored.characterMovement().turningRate;

        state.modifiers.queue(ScaledTurnModifier.scaled(0.5f, -1f).tagged(GameplayTag.of("heavy")));
        tick(state, authored, derived);
        assertEquals(rate * 0.5f, derived.characterMovement().turningRate, 1e-3f, "half the rate");

        state.modifiers.queue(ScaledTurnModifier.scaled(0f, -1f).tagged(GameplayTag.of("stun")));
        tick(state, authored, derived);
        assertEquals(0f, derived.characterMovement().turningRate, 0f, "and nothing is nothing");
    }

    /** A snap is not a speed, so it has no half: the scale leaves a negative rate alone. */
    @Test
    void aTurnScaleLeavesASnappingRateAlone() {
        MoveState state = new MoveState();
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = SharedSettings.defaults();
        authored.characterMovement().turningRate = -1f;

        state.modifiers.queue(ScaledTurnModifier.scaled(0.5f, -1f));
        tick(state, authored, derived);
        assertEquals(
                -1f,
                derived.characterMovement().turningRate,
                1e-4f,
                "scaled, it would still be negative and still snap, but with a number nobody chose");
    }

    // ---- the tag, now that it is on the base ----

    /**
     * Every kind gets the tag rules without writing them, which is why the field is on the base: a kind that forgot to
     * implement {@code matches} once stacked with itself.
     */
    @Test
    void theTagRulesApplyToAKindThatNeverMentionsThem() {
        MoveState state = new MoveState();
        state.modifiers.queue(SpeedCapModifier.of(1f, -1f).tagged(GameplayTag.of("mud")));
        state.modifiers.queue(SpeedCapModifier.of(1f, -1f).tagged(GameplayTag.of("mud")));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, state.modifiers.activeCount(), "two of the same tag do not stack");

        state.modifiers.queue(SpeedCapModifier.of(2f, -1f).tagged(GameplayTag.of("snow")));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(2, state.modifiers.activeCount(), "a different tag is a different modifier");

        assertTrue(state.modifiers.cancelByTag(GameplayTag.of("mud"), false), "and the tag cancels it");
        assertEquals(1, state.modifiers.activeCount());
    }

    /** Untagged is Unreal's rule exactly: one of a kind, whatever it carries. */
    @Test
    void untaggedFallsBackToOnePerKind() {
        MoveState state = new MoveState();
        state.modifiers.queue(SpeedCapModifier.of(1f, -1f));
        state.modifiers.queue(SpeedCapModifier.of(2f, -1f));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, state.modifiers.activeCount());
        assertFalse(
                state.modifiers.cancelByTag(GameplayTag.of("debuff"), false),
                "and a cleanse by any tag leaves an untagged effect alone");
        assertEquals(1, state.modifiers.activeCount());
    }

    /**
     * The tag travels in the group's header rather than in each kind's payload, so a kind cannot forget to write it,
     * and a kind whose payload is empty still arrives tagged.
     */
    @Test
    void theTagSurvivesTheWireForAKindThatWritesNothingElse() {
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledTurnModifier.scaled(0.25f, -1f).tagged(GameplayTag.of("stun")));
        state.modifiers.flush(DT, contextFor(state));

        ESStateBytes wire = new ESStateBytes(32);
        state.modifiers.write(wire);
        MovementModifierGroup arrived = new MovementModifierGroup();
        arrived.read(ESStateBytes.reading(wire.toByteArray()));

        assertEquals(1, arrived.activeCount());
        assertEquals(GameplayTagContainer.of(GameplayTag.of("stun")), arrived.activeAt(0).gameplayTags);
        assertEquals(0.25f, ((ScaledTurnModifier) arrived.activeAt(0)).turnRateScale, 0f);
        assertTrue(state.modifiers.matches(arrived), "and the two ends agree they are the same");
    }

    /**
     * Two that differ only by tag are not the same, and nothing else would notice: the tag is not in the kinds'
     * payloads, so comparing payload bytes calls them identical. A replay that reproduced the wrong one would expire on
     * the same tick and scale the same setting, and then be cleansed by a different potion than the original.
     */
    @Test
    void twoGroupsDifferingOnlyByTagDoNotMatch() {
        MoveState mine = new MoveState();
        MoveState theirs = new MoveState();
        mine.modifiers.queue(SpeedCapModifier.of(1f, 5f).tagged(GameplayTag.of("mud")));
        theirs.modifiers.queue(SpeedCapModifier.of(1f, 5f).tagged(GameplayTag.of("snow")));
        mine.modifiers.flush(DT, contextFor(mine));
        theirs.modifiers.flush(DT, contextFor(theirs));

        assertFalse(mine.modifiers.matches(theirs.modifiers), "a different tag is a different modifier");
        theirs.modifiers.activeAt(0).gameplayTags.set(GameplayTagContainer.of(GameplayTag.of("mud")));
        assertTrue(mine.modifiers.matches(theirs.modifiers), "and the same one once the tags agree");
    }

    /** A copy carries everything the base owns, which is what a rollback restores from. */
    @Test
    void aCopyCarriesTheBaseFields() {
        SpeedCapModifier original = SpeedCapModifier.of(1.5f, 4f);
        original.tagged(GameplayTag.of("mud"));
        original.elapsed = 1.25f;
        MovementModifier copy = original.copy();

        assertEquals(1.5f, ((SpeedCapModifier) copy).maxSpeed, 1e-4f);
        assertEquals(4f, copy.duration, 1e-4f);
        assertEquals(1.25f, copy.elapsed, 1e-4f);
        assertEquals(GameplayTagContainer.of(GameplayTag.of("mud")), copy.gameplayTags);
    }

    // ---- start and end events ----

    /** They fire once each, and an end fires however the modifier left. */
    @Test
    void startAndEndFireOnceEach() {
        MoveState state = new MoveState();
        int[] starts = {0};
        int[] ends = {0};
        state.modifiers.queue(new CountingModifier(starts, ends, 2 * DT));

        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, starts[0]);
        assertEquals(0, ends[0]);
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, starts[0], "start does not fire again");
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, ends[0], "and it ended exactly once");
    }

    /** A cancelled modifier ends too, on the next flush — a frame it can be presented in. */
    @Test
    void aCancelledModifierStillEnds() {
        MoveState state = new MoveState();
        int[] starts = {0};
        int[] ends = {0};
        int handle = state.modifiers.queue(new CountingModifier(starts, ends, -1f));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, starts[0]);

        state.modifiers.cancel(handle);
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(1, ends[0], "cancelling is one of the ways it ends");
    }

    /** A modifier cancelled before it ever started never started, so it never ends either. */
    @Test
    void oneCancelledBeforeItStartedNeverFires() {
        MoveState state = new MoveState();
        int[] starts = {0};
        int[] ends = {0};
        int handle = state.modifiers.queue(new CountingModifier(starts, ends, -1f));
        assertTrue(state.modifiers.cancel(handle));
        state.modifiers.flush(DT, contextFor(state));
        assertEquals(0, starts[0]);
        assertEquals(0, ends[0]);
    }

    /**
     * Cancelling the only modifier still ends it, on the next tick. The tick skips its flush when the group has nothing
     * in it, and one waiting for its {@code onEnd} once did not count, so it waited until some other modifier was
     * queued.
     */
    @Test
    void cancellingTheOnlyModifierStillEndsItOnTheNextTick() {
        MoveState state = new MoveState();
        int[] starts = {0};
        int[] ends = {0};
        int handle = state.modifiers.queue(new CountingModifier(starts, ends, -1f));
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        // as the mover's tick asks for its settings — the call that decides whether to flush at all
        MoveSolver.deriveSettings(state, DT, SharedSettings.defaults(), scratch, contextFor(state));
        assertEquals(1, starts[0]);

        state.modifiers.cancel(handle);
        MoveSolver.deriveSettings(state, DT, SharedSettings.defaults(), scratch, contextFor(state));
        assertEquals(1, ends[0], "ended on the tick after, with nothing else in the group");
    }

    // ---- a rollback ----

    /**
     * A rollback starts what it brought in and ends what it took away, as Unreal's
     * {@code UMovementModeStateMachine::RollbackModifiers}. A survivor fires nothing, and keeps the handle its caller
     * holds: the restored copy came off the wire without one.
     */
    @Test
    void aRollbackStartsWhatItBroughtInAndEndsWhatItTookAway() {
        MovementModifiers.bootstrap();
        Lifetime.EVENTS.clear();
        MoveState state = new MoveState();
        int kept = state.modifiers.queue(new Lifetime().tagged(GameplayTag.of("kept")));
        state.modifiers.queue(new Lifetime().tagged(GameplayTag.of("lost")));
        state.modifiers.flush(DT, contextFor(state));

        // what the restore puts back: `kept` and `new`, and not `lost`
        MovementModifierGroup authority = new MovementModifierGroup();
        authority.queue(new Lifetime().tagged(GameplayTag.of("kept")));
        authority.queue(new Lifetime().tagged(GameplayTag.of("new")));
        authority.flush(DT, contextFor(state));
        ESStateBytes wire = new ESStateBytes(64);
        authority.write(wire);
        MovementModifierGroup restored = new MovementModifierGroup();
        restored.read(ESStateBytes.reading(wire.toByteArray()));
        Lifetime.EVENTS.clear();

        List<MovementModifier> before = new ArrayList<>();
        state.modifiers.startedInto(before);
        state.modifiers.copyFrom(restored);
        state.modifiers.rolledBack(before, contextFor(state));

        assertEquals(List.of("start new", "end lost"), Lifetime.EVENTS);
        assertTrue(state.modifiers.cancel(kept), "the survivor answers to the handle it was queued under");
    }

    /**
     * One cancelled just before the rollback is still one that started: Unreal's cancel only asks, and the modifier
     * sits in the active list its rollback compares until the next sub-step. Left out, a restore that put it back
     * started it a second time, and ended it once.
     */
    @Test
    void aModifierCancelledJustBeforeARollbackIsNotStartedAgain() {
        MovementModifiers.bootstrap();
        Lifetime.EVENTS.clear();
        MoveState state = new MoveState();
        int handle = state.modifiers.queue(new Lifetime().tagged(GameplayTag.of("stun")));
        state.modifiers.flush(DT, contextFor(state));
        MovementModifierGroup snapshot = new MovementModifierGroup();
        snapshot.copyFrom(state.modifiers);
        state.modifiers.cancel(handle);

        List<MovementModifier> before = new ArrayList<>();
        state.modifiers.startedInto(before);
        state.modifiers.copyFrom(snapshot);
        state.modifiers.rolledBack(before, contextFor(state));
        state.modifiers.flush(DT, contextFor(state));

        assertEquals(
                List.of("start stun"),
                Lifetime.EVENTS,
                "started once, and running: the restore brought back the one it had");
    }

    /**
     * A restore does not wind the handle counter back, or the next modifier queued takes a handle somebody from the
     * discarded timeline still holds, and their cancel ends the wrong one. Unreal's generator is static and a rollback
     * never touches it ({@code FMovementModifierHandle::GenerateHandle}).
     */
    @Test
    void aRestoreDoesNotHandOutAHandleSomebodyStillHolds() {
        MoveState state = new MoveState();
        MovementModifierGroup earlier = new MovementModifierGroup();
        earlier.copyFrom(state.modifiers);
        int held = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("first")));

        state.modifiers.copyFrom(earlier);
        int next = state.modifiers.queue(ScaledSpeedModifier.of(0.8f, -1f).tagged(GameplayTag.of("second")));

        assertNotEquals(held, next);
        assertFalse(state.modifiers.cancel(held), "so the old handle reaches nothing");
    }

    // ---- the wire ----

    /**
     * Both lists travel. A modifier queued on the tick a snapshot was taken has not started yet, and a replay that
     * dropped it would start a tick the original did not: a prediction mismatch that only shows up when somebody is
     * slowed at the exact wrong moment.
     */
    @Test
    void bothListsSurviveTheWireWithTheirClocks() {
        MovementModifiers.bootstrap();
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 5f).tagged(GameplayTag.of("mud")));
        state.modifiers.flush(DT, contextFor(state)); // that one is now active
        state.modifiers.queue(ScaledSpeedModifier.of(2f, -1f).tagged(GameplayTag.of("haste"))); // still queued

        ESStateBytes out = new ESStateBytes(128);
        state.modifiers.write(out);
        MovementModifierGroup back = new MovementModifierGroup();
        back.read(ESStateBytes.reading(out.toByteArray()));

        assertEquals(1, back.activeCount(), "the active one arrived");
        assertEquals(1, back.queuedCount(), "and so did the one that had not started");
        MovementModifier arrived = back.activeAt(0);
        assertTrue(arrived instanceof ScaledSpeedModifier scaled
                && scaled.gameplayTags.hasTagExact(GameplayTag.of("mud")));
        assertEquals(DT, arrived.elapsed, 1e-5f, "with its clock, not reset to zero");
        assertEquals(5f, arrived.duration, 1e-5f);
    }

    /**
     * A save names the kind; the wire numbers it. The numbering is whichever mods are loaded, and the next load may
     * have one more: a numbered save brought a slow back as whatever kind had taken its place. Through the state's own
     * save, as a save runs it, so the choice is the writer's and not a method only a test would call.
     */
    @Test
    void aSavedStateNamesItsModifiers() {
        MovementModifiers.bootstrap();
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, 5f).tagged(GameplayTag.of("mud")));
        state.modifiers.flush(DT, contextFor(state));
        state.modifiers.queue(SpeedCapModifier.of(1.5f, -1f).tagged(GameplayTag.of("cap")));

        var schema = MoveState.schema(List.of());
        BytesOnly disk = new BytesOnly();
        schema.save(state, schema.saveMask(), disk);
        String saved = new String(disk.bytes.get("modifiers"), StandardCharsets.UTF_8);
        assertTrue(
                saved.contains(ScaledSpeedModifier.TYPE.id()) && saved.contains(SpeedCapModifier.TYPE.id()),
                "both kinds are written by their ids");

        MoveState back = new MoveState();
        schema.load(back, schema.saveMask(), disk);
        assertEquals(1, back.modifiers.activeCount());
        assertEquals(1, back.modifiers.queuedCount());
        assertTrue(back.modifiers.activeAt(0) instanceof ScaledSpeedModifier scaled
                && scaled.gameplayTags.hasTagExact(GameplayTag.of("mud"))
                && scaled.elapsed == DT);
        assertTrue(back.modifiers.queuedAt(0) instanceof SpeedCapModifier cap
                && cap.gameplayTags.hasTagExact(GameplayTag.of("cap")));
    }

    /** A save's named values, holding only the byte arrays — all a custom field writes. */
    private static final class BytesOnly implements ESStateValues {
        final Map<String, byte[]> bytes = new HashMap<>();

        @Override
        public void putBytes(String name, byte[] value) {
            bytes.put(name, value);
        }

        @Override
        public byte[] getBytes(String name) {
            return bytes.get(name);
        }

        @Override
        public void putBool(String name, boolean value) {}

        @Override
        public boolean getBool(String name, boolean fallback) {
            return fallback;
        }

        @Override
        public void putInt(String name, int value) {}

        @Override
        public int getInt(String name, int fallback) {
            return fallback;
        }

        @Override
        public void putFloat(String name, float value) {}

        @Override
        public float getFloat(String name, float fallback) {
            return fallback;
        }

        @Override
        public void putString(String name, String value) {}

        @Override
        public String getString(String name, String fallback) {
            return fallback;
        }

        @Override
        public void putVec3(String name, float x, float y, float z) {}

        @Override
        public boolean getVec3(String name, Vector3f dest) {
            return false;
        }
    }

    /** A copy is deep — a snapshot that shared modifiers with the live state would not roll back. */
    @Test
    void aCopyIsDeep() {
        MoveState state = new MoveState();
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f));
        state.modifiers.flush(DT, contextFor(state));

        MovementModifierGroup snapshot = new MovementModifierGroup();
        snapshot.copyFrom(state.modifiers);
        ((ScaledSpeedModifier) state.modifiers.activeAt(0)).speedScale = 0.1f;

        assertEquals(0.5f, ((ScaledSpeedModifier) snapshot.activeAt(0)).speedScale, 1e-4f, "the snapshot kept its own");
    }

    /**
     * Two states that differ only in their modifiers are not the same state. {@code MoveState.matches} decides whether
     * a replay reproduced a tick, and so whether a correction is needed. It was once missed ({@code copyFrom} knew
     * about modifiers and {@code matches} did not), and quietly: a client carrying a slow the server does not compares
     * as identical, no correction is sent, and the body runs at the wrong speed for as long as the modifier lasts.
     */
    @Test
    void aStateDifferingOnlyInItsModifiersIsNotAMatch() {
        MoveState plain = new MoveState();
        MoveState slowed = new MoveState();
        assertTrue(plain.matches(slowed), "two fresh states are the same");

        slowed.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        assertFalse(plain.matches(slowed), "a queued modifier is already a difference");

        plain.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        assertTrue(plain.matches(slowed), "and the same one on both sides is not");

        // the clock counts too: one that will expire a tick earlier is a different state
        plain.modifiers.flush(DT, contextFor(plain));
        assertFalse(plain.matches(slowed), "different elapsed is a difference");
    }

    /**
     * But a handle is not part of the comparison. Handles are minted locally, so the same modifier legitimately has
     * different ones on each machine; comparing them would report a mismatch on every tick and correct for ever.
     */
    @Test
    void handlesAreNotPartOfTheComparison() {
        MoveState left = new MoveState();
        MoveState right = new MoveState();
        // drive one group's handle counter forward so the two mint different numbers
        right.modifiers.queue(ScaledSpeedModifier.of(1f, -1f).tagged(GameplayTag.of("throwaway")));
        right.modifiers.cancelByTag(GameplayTag.of("throwaway"), false);

        left.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        right.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        assertNotEquals(left.modifiers.queuedCount(), 0);
        assertTrue(left.matches(right), "the same modifier with a different local handle is still the same modifier");
    }

    /**
     * A handle survives a rollback re-queue, or the debuff cannot be removed: the case Unreal's
     * {@code OverwriteHandleIfInvalid} exists for. A replay restores a modifier from a snapshot, which does not carry
     * the local handle (handles are minted per machine). The client then re-queues its own copy, flush finds the
     * restored one already active, and unless the handle changes hands there the caller's handle matches nothing for
     * ever: {@code cancelModifier} returns false and the slow is permanent.
     *
     * <p>The mechanism once existed with no callers outside {@code copy()}, found by an audit rather than a test.
     */
    @Test
    void aHandleIsHandedOverWhenAnEquivalentIsAlreadyRunning() {
        MoveState state = new MoveState();

        // as if restored from an authority snapshot: active, and with no local handle
        MovementModifierGroup restored = new MovementModifierGroup();
        restored.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        restored.flush(DT, contextFor(state));
        ESStateBytes wire = new ESStateBytes(64);
        restored.write(wire);
        state.modifiers.read(ESStateBytes.reading(wire.toByteArray()));
        assertEquals(1, state.modifiers.activeCount());
        assertEquals(
                MovementModifier.NO_HANDLE,
                state.modifiers.activeAt(0).handle(),
                "a modifier off the wire has no local handle — that is the premise");

        // the client re-queues its own during the replay and keeps the handle it was given
        int mine = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("mud")));
        assertNotEquals(MovementModifier.NO_HANDLE, mine);
        state.modifiers.flush(DT, contextFor(state));

        assertEquals(1, state.modifiers.activeCount(), "still only one — it did not stack");
        assertEquals(
                mine,
                state.modifiers.activeAt(0).handle(),
                "and the running one answers to the handle the caller is holding");
        assertTrue(state.modifiers.cancel(mine), "so the caller can actually cancel it");
    }

    /** A count read off a packet is a number an attacker chooses. */
    @Test
    void theGroupRefusesMoreThanItsLimit() {
        MoveState state = new MoveState();
        for (int i = 0; i < MovementModifierGroup.MAX_MODIFIERS + 5; i++) {
            state.modifiers.queue(ScaledSpeedModifier.of(0.9f, -1f).tagged(GameplayTag.of("t" + i)));
        }
        assertEquals(MovementModifierGroup.MAX_MODIFIERS, state.modifiers.queuedCount());
        assertEquals(
                MovementModifier.NO_HANDLE,
                state.modifiers.queue(ScaledSpeedModifier.of(0.9f, -1f).tagged(GameplayTag.of("one_more"))),
                "and the one past the limit says so rather than being silently dropped");
    }

    /**
     * Says when it starts and ends, by tag. Into a static list, because the one a restore puts back was read off the
     * wire: made by this type's factory, not by the test.
     */
    private static final class Lifetime extends MovementModifier {
        static final List<String> EVENTS = new ArrayList<>();
        static final MovementModifierType<Lifetime> TYPE =
                MovementModifiers.register("es:test/lifetime", Lifetime::new);

        Lifetime() {
            this.duration = -1f;
        }

        @Override
        public MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(SharedSettings settings, MoveState state) {}

        @Override
        public void onStart(Context context) {
            EVENTS.add("start " + gameplayTags.write());
        }

        @Override
        public void onEnd(Context context) {
            EVENTS.add("end " + gameplayTags.write());
        }

        @Override
        public void write(ESStateOut out) {}

        @Override
        public void read(ESStateIn in) {}

        @Override
        public MovementModifier copy() {
            return copyBaseTo(new Lifetime());
        }
    }

    /** Counts its own start and end, so the event rules can be stated. */
    private static final class CountingModifier extends MovementModifier {
        static final MovementModifierType<CountingModifier> TYPE =
                MovementModifiers.register("es:test/counting", () -> new CountingModifier(new int[1], new int[1], 0f));

        private final int[] starts;
        private final int[] ends;

        CountingModifier(int[] starts, int[] ends, float duration) {
            this.starts = starts;
            this.ends = ends;
            this.duration = duration;
        }

        @Override
        public MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(SharedSettings settings, MoveState state) {}

        @Override
        public void onStart(Context context) {
            starts[0]++;
        }

        @Override
        public void onEnd(Context context) {
            ends[0]++;
        }

        @Override
        public void write(ESStateOut out) {}

        @Override
        public void read(ESStateIn in) {}

        @Override
        public MovementModifier copy() {
            CountingModifier copy = new CountingModifier(starts, ends, duration);
            copy.elapsed = elapsed;
            copy.adoptHandleIfUnset(handle());
            return copy;
        }
    }

    /** What a project writes to change air control, which no shipped modifier touches. */
    private static final class SetAirControl extends MovementModifier {
        static final MovementModifierType<SetAirControl> TYPE =
                MovementModifiers.register("es:test/set_air_control", () -> new SetAirControl(0f));

        private float airControl;

        SetAirControl(float airControl) {
            this.airControl = airControl;
            this.duration = -1f;
        }

        @Override
        public MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(SharedSettings settings, MoveState state) {
            FallingSettings air = settings.get(FallingSettings.TYPE);
            if (air != null) {
                air.airControl = airControl;
            }
        }

        @Override
        public void write(ESStateOut out) {
            out.f32(airControl);
        }

        @Override
        public void read(ESStateIn in) {
            airControl = in.f32();
        }

        @Override
        public MovementModifier copy() {
            return copyBaseTo(new SetAirControl(airControl));
        }
    }
}
