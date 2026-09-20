package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.turn.LinearTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A mover's authored numbers live in three places now, and all of them are new.
 *
 * <p>The shared ones are a sub-configurable {@code MoveSettings}; the per-mode and per-transition
 * ones are written by {@code MovementComponent.serializeAdditionalNBT}, keyed by id, because both
 * hang off a table rather than off a field the annotation parser could find. None of these paths
 * existed before — every number used to be a plain field on {@code CharacterMovementComponent}
 * copied into the solver struct — so all of them are pinned here.
 *
 * <p>Asserted through behaviour rather than by reading the field back: the failure that matters is
 * "the author changed a number and the mover did not", and a test that only checks a field survived
 * the trip still passes when nothing reads it.
 */
class MovementComponentNbtTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /**
     * <b>A mode's turn generator survives the round trip, kind and dials both.</b>
     *
     * <p>⚠️⚠️⚠️ The first version of this field broke <b>every</b> test in this class with
     * {@code "No payload found for class TurnGenerator"} — a {@code @Configurable} field of a type
     * LDLib2 has no accessor for takes the whole component's serialisation down with it, not just
     * its own row. That is why the accessor exists ({@code ESAccessors}) and why this test does not
     * stop at "the tag contains something": a generator that wrote its id and lost its numbers
     * would leave a character turning at somebody else's speed, silently.
     */
    @Test
    void aModesTurnGeneratorSurvivesTheRoundTrip() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        WalkingMode walking = (WalkingMode) authored.modes().get(MovementModes.WALKING);
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = 42f;
        linear.pitchRate = 7f;
        walking.setTurnGenerator(linear);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(authored.serialize());

        WalkingMode reloaded = (WalkingMode) loaded.modes().get(MovementModes.WALKING);
        assertInstanceOf(LinearTurnGenerator.class, reloaded.turnGenerator(),
                "the KIND has to come back, or a damped turn silently becomes a linear one");
        LinearTurnGenerator back = (LinearTurnGenerator) reloaded.turnGenerator();
        assertEquals(42f, back.headingRate, 1e-4f);
        assertEquals(7f, back.pitchRate, 1e-4f);
    }

    /** ⚠️ And an empty slot comes back empty, which is "turn by the mover's own rate". */
    @Test
    void aModeWithNoTurnGeneratorLoadsWithoutOne() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(authored.serialize());
        assertNull(((WalkingMode) loaded.modes().get(MovementModes.WALKING)).turnGenerator());
    }

    /** Walking's sprint multiplier is the mode's own — it has to travel under the mode's id. */
    @Test
    void aModesOwnNumberSurvivesTheRoundTrip() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        authored.state().modeId = MovementModes.WALKING;
        // ⚠️ Sprinting, because the number this test edits is the sprint multiplier and
        // {@code maxSpeed()} answers for the stance the body is actually in — as Unreal's does
        // ({@code IsCrouching() ? MaxWalkSpeedCrouched : MaxWalkSpeed}). It used to apply the
        // sprint multiplier whatever the stance, which made it a ceiling the mode could never
        // reach; this test read that value and so was the last thing holding it.
        authored.state().block(CharacterMoveBlock.TYPE).sprinting = true;
        float before = authored.maxSpeed();   // maxWalkSpeed * sprintMultiplier

        CompoundTag tag = authored.serialize();
        CompoundTag walking = modeTags(tag).getCompound(MovementModes.WALKING);
        assertTrue(walking.contains("sprintMultiplier"),
                "a mode's numbers must be written under its id, got " + modeTags(tag));
        walking.putFloat("sprintMultiplier", 4f);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);
        loaded.state().modeId = MovementModes.WALKING;
        loaded.state().block(CharacterMoveBlock.TYPE).sprinting = true;

        assertNotEquals(before, loaded.maxSpeed(), 1e-4f, "editing the mode's number changed nothing");
        assertEquals(authored.settings().maxWalkSpeed * 4f, loaded.maxSpeed(), 1e-3f);
    }

    /**
     * A transition's numbers travel too, and in their own map.
     *
     * <p>Asserted by making the mover swim in a puddle it would have walked through: the authored
     * threshold is the only thing that changed.
     */
    @Test
    void aTransitionsOwnNumberSurvivesTheRoundTripAndChangesTheDecision() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        CompoundTag tag = authored.serialize();

        CompoundTag rule = tag.getCompound("_additional")
                .getCompound(MovementComponent.TRANSITIONS_KEY)
                .getCompound(EnterFluidTransition.ID);
        assertTrue(rule.contains("swimDepth"),
                "a transition's numbers must be written under its id, got "
                        + tag.getCompound("_additional"));
        assertNull(modeTags(tag).get(EnterFluidTransition.ID),
                "a transition must not land in the modes map — the ids share no namespace");
        rule.putFloat("swimDepth", 0.05f);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);

        MoveEnv puddle = new MoveEnv();
        puddle.fluidHeight = 0.1f;   // under the default 0.6, over the authored 0.05
        assertEquals(MovementModes.WALKING, modeAfterATick(authored, puddle),
                "the default threshold should have walked through it");
        assertEquals(MovementModes.SWIMMING, modeAfterATick(loaded, puddle),
                "the authored threshold should have swum in it");
    }

    /**
     * The shared block travels as a sub-configurable, with no hand-written copy in between.
     *
     * <p><b>The leash is checked separately from the speed and on purpose.</b> Its default is 50 and
     * a strafing character is authored with 0, so a field that silently failed to persist would come
     * back as the default — which is a plausible, playable, entirely wrong character: the body
     * refuses to lock to the camera, the strafe axis stays at zero, and the sideways half of the 2D
     * blend space the same prefab shipped with is never sampled. Nothing would throw, and the bug
     * report would be about the blend space.
     */
    @Test
    void theSharedSettingsSurviveTheRoundTrip() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        authored.settings().maxWalkSpeed = 9.5f;
        authored.settings().orientToMovement = false;
        authored.settings().turnBody = false;

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(authored.serialize());

        assertEquals(9.5f, loaded.settings().maxWalkSpeed, 1e-4f);
        assertFalse(loaded.settings().orientToMovement,
                "a strafing character faces its camera, and must still after a round trip — the "
                        + "default is the other way, so a dropped field is a silent pirouette");
        assertFalse(loaded.settings().turnBody);
    }

    /**
     * Something absent from the tag keeps its own default rather than being zeroed.
     *
     * <p>This is what a file written before the mode existed looks like, and the alternative —
     * treating absent as zero — gives a mover a sprint multiplier of 0, which reads as "cannot move
     * while sprinting" and nothing reports it.
     */
    @Test
    void aModeMissingFromTheTagKeepsItsDefaults() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        CompoundTag tag = authored.serialize();
        modeTags(tag).remove(MovementModes.WALKING);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);
        loaded.state().modeId = MovementModes.WALKING;

        authored.state().modeId = MovementModes.WALKING;
        assertEquals(authored.maxSpeed(), loaded.maxSpeed(), 1e-4f);
    }

    private static CompoundTag modeTags(CompoundTag componentTag) {
        return componentTag.getCompound("_additional").getCompound(MovementComponent.MODES_KEY);
    }

    /**
     * Runs the table's transitions against {@code env} and reports the mode that results.
     *
     * <p>Through the real solver rather than by calling {@code evaluate} directly, because the thing
     * worth pinning is that a table-level rule reaches the state at all — a transition list nobody
     * consulted would still return the right answer when asked.
     */
    private static String modeAfterATick(CharacterMovementComponent mover, MoveEnv env) {
        MoveState state = mover.state();
        state.modeId = MovementModes.WALKING;
        com.lowdragmc.entitystudio.core.movement.MoveSolver.step(state, new MoveInput(), env,
                mover.settings(), mover.modes(),
                // floor everywhere: walking asks for falling the moment a sweep finds no ground, and
                // this test is about the fluid rule, not about standing on something
                (delta, out) -> {
                    out.reset();
                    out.onGround = true;
                },
                new com.lowdragmc.entitystudio.core.movement.MoveSolver.Scratch());
        return state.modeId;
    }
}
