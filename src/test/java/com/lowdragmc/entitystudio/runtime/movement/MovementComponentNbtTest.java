package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.ClimbingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FallingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import com.lowdragmc.entitystudio.core.movement.turn.LinearTurnGenerator;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A mover's authored numbers live in three places now, and all of them are new.
 *
 * <p>The shared ones are a sub-configurable {@code SharedSettings}; the per-mode and per-transition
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
        assertInstanceOf(
                LinearTurnGenerator.class,
                reloaded.turnGenerator(),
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

    /**
     * A mode's own numbers travel under the mode's id, and are loaded back into the mode.
     *
     * <p>Gliding's steering, one of the numbers still a mode's own: a mode keeps only what no
     * modifier should touch, and the glide's terms transcribe vanilla's elytra.
     */
    @Test
    void aModesOwnNumberIsWrittenUnderItsIdAndComesBack() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        CompoundTag tag = authored.serialize();
        CompoundTag gliding = modeTags(tag).getCompound(MovementModes.GLIDING);
        assertTrue(gliding.contains("steering"), "a mode's numbers must be written under its id, got " + modeTags(tag));
        gliding.putFloat("steering", 0.75f);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);

        // ⚠️ Read back by serialising the LOADED mover, not by trusting the tag we edited: that is
        // the difference between "the bytes said 0.75" and "the mode is holding 0.75".
        assertEquals(
                0.75f,
                modeTags(loaded.serialize()).getCompound(MovementModes.GLIDING).getFloat("steering"),
                1e-4f);
    }

    /**
     * The falling and climbing numbers travel as bundles, under the bundles' ids, and come back
     * into the bundles: none of them is left on its mode.
     */
    @Test
    void theFallingAndClimbingNumbersTravelAsBundles() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        authored.settings().get(FallingSettings.TYPE).airControl = 0.75f;
        authored.settings().get(ClimbingSettings.TYPE).climbSpeed = 1.25f;
        CompoundTag tag = authored.serialize();

        assertTrue(
                settingTags(tag).getCompound(FallingSettings.TYPE.id()).contains("airControl"),
                "air control is written with its bundle, got " + settingTags(tag));
        assertTrue(settingTags(tag).getCompound(ClimbingSettings.TYPE.id()).contains("climbSpeed"));
        assertFalse(
                modeTags(tag).getCompound(MovementModes.FALLING).contains("airControl"),
                "and not on the mode, where nothing would read it");
        assertFalse(modeTags(tag).getCompound(MovementModes.CLIMBING).contains("climbSpeed"));

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);

        assertEquals(0.75f, loaded.settings().get(FallingSettings.TYPE).airControl, 1e-4f);
        assertEquals(1.25f, loaded.settings().get(ClimbingSettings.TYPE).climbSpeed, 1e-4f);
    }

    /**
     * ⭐ A settings bundle's numbers travel under the bundle's id, and changing one changes what the
     * body does.
     *
     * <p>The sprint multiplier, which used to be a field on the walking mode. ⚠️ Sprinting is set
     * on the state because {@code maxSpeed()} answers for the stance the body is actually in — as
     * Unreal's does ({@code IsCrouching() ? MaxWalkSpeedCrouched : MaxWalkSpeed}). It used to apply
     * the sprint multiplier whatever the stance, which made it a ceiling the mode could never
     * reach; this test read that value and so was the last thing holding it.
     */
    @Test
    void aSettingsBundlesNumberSurvivesTheRoundTripAndChangesTheSpeed() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        authored.state().modeId = MovementModes.WALKING;
        authored.state().block(CharacterMoveBlock.TYPE).sprinting = true;
        float before = authored.maxSpeed(); // maxSpeed * sprintMultiplier

        CompoundTag tag = authored.serialize();
        CompoundTag stance = settingTags(tag).getCompound(StanceSettings.TYPE.id());
        assertTrue(
                stance.contains("sprintMultiplier"),
                "a bundle's numbers must be written under its type id, got " + settingTags(tag));
        assertNull(
                modeTags(tag).get(StanceSettings.TYPE.id()),
                "a bundle must not land in the modes map — the ids share no namespace");
        stance.putFloat("sprintMultiplier", 4f);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);
        loaded.state().modeId = MovementModes.WALKING;
        loaded.state().block(CharacterMoveBlock.TYPE).sprinting = true;

        assertNotEquals(before, loaded.maxSpeed(), 1e-4f, "editing the number changed nothing");
        assertEquals(authored.settings().characterMovement().maxSpeed * 4f, loaded.maxSpeed(), 1e-3f);
    }

    /**
     * ⭐ A bundle a <b>transition</b> declared travels and changes the transition's decision.
     *
     * <p>Asserted by making the mover swim in a puddle it would have walked through: the authored
     * threshold is the only thing that changed. That the depth reaches the fluid rule at all is the
     * point of {@code MoveTransition.sharedSettingsClasses()} — the number lives beside the swim
     * speed, which is the feature it belongs to, and the rule that reads it declared it.
     */
    @Test
    void aBundleATransitionDeclaredChangesItsDecision() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        CompoundTag tag = authored.serialize();

        CompoundTag water = settingTags(tag).getCompound(SwimmingSettings.TYPE.id());
        assertTrue(
                water.contains("startImmersionDepth"),
                "the swim depth must travel, got " + tag.getCompound("_additional"));
        water.putFloat("startImmersionDepth", 0.05f);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);

        MoveEnv puddle = new MoveEnv();
        puddle.fluidHeight = 0.1f; // under the default 0.6, over the authored 0.05
        assertEquals(
                MovementModes.WALKING,
                modeAfterATick(authored, puddle),
                "the default threshold should have walked through it");
        assertEquals(
                MovementModes.SWIMMING,
                modeAfterATick(loaded, puddle),
                "the authored threshold should have swum in it");
    }

    /**
     * ⚠️ A bundle absent from the tag keeps its own defaults, on the same terms a mode does — this
     * is what a file written before the bundle existed looks like.
     */
    @Test
    void aBundleMissingFromTheTagKeepsItsDefaults() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        authored.settings().characterMovement().maxSpeed = 9.5f;
        CompoundTag tag = authored.serialize();
        settingTags(tag).remove(CharacterMovementSettings.TYPE.id());

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);

        assertEquals(
                new CharacterMovementComponent().settings().characterMovement().maxSpeed,
                loaded.settings().characterMovement().maxSpeed,
                1e-4f);
    }

    /**
     * The shared block travels as a sub-configurable, with no hand-written copy in between.
     *
     * <p><b>A boolean is checked beside the speed and on purpose.</b> A flag set against its
     * default that silently failed to persist comes back as the default — a plausible, playable,
     * entirely wrong character, and nothing would throw.
     */
    @Test
    void theSharedSettingsSurviveTheRoundTrip() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        authored.settings().characterMovement().maxSpeed = 9.5f;
        authored.settings().characterMovement().shouldRemainVertical = false;

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(authored.serialize());

        assertEquals(9.5f, loaded.settings().characterMovement().maxSpeed, 1e-4f);
        assertFalse(
                loaded.settings().characterMovement().shouldRemainVertical,
                "a flier that pitches must still after a round trip — the default is the other "
                        + "way, so a dropped field is a body that silently stays level");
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

    /**
     * ⭐ A rule put on a mode keeps <b>its own</b> numbers, under the mode's id — the same rule
     * class is on four modes, and each placement is set on its own.
     *
     * <p>A flag set on walking's fluid rule comes back on walking's, and not on falling's: written
     * under the rule id alone, the four placements would share one slot and the last one read would
     * set them all.
     */
    @Test
    void aModesOwnRulesNumbersComeBackOnThatModeOnly() {
        CharacterMovementComponent authored = new CharacterMovementComponent();
        fluidRuleOn(authored, MovementModes.WALKING).firstSubStepOnly = true;

        CompoundTag tag = authored.serialize();
        CompoundTag walkingRules = tag.getCompound("_additional")
                .getCompound(MovementComponent.MODE_TRANSITIONS_KEY)
                .getCompound(MovementModes.WALKING);
        assertTrue(
                walkingRules.contains(EnterFluidTransition.ID),
                "a mode's rules must be written under the mode, got " + walkingRules);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(tag);
        assertTrue(fluidRuleOn(loaded, MovementModes.WALKING).firstSubStepOnly);
        assertFalse(
                fluidRuleOn(loaded, MovementModes.FALLING).firstSubStepOnly,
                "the same rule on another mode is another placement, with numbers of its own");
    }

    /**
     * ⭐ <b>A mode's tags come back</b> — one an author added to walking's, beside Unreal's, and
     * falling's untouched. Asked of the loaded body, not of the bytes: a tag written and never read
     * back into the mode would still be in the tag.
     */
    @Test
    void aModesTagsComeBack() {
        GameplayTag strolling = GameplayTag.of("test.strolling");
        CharacterMovementComponent authored = new CharacterMovementComponent();
        authored.modes().get(MovementModes.WALKING).gameplayTags().add(strolling);

        CharacterMovementComponent loaded = new CharacterMovementComponent();
        loaded.deserialize(authored.serialize());
        loaded.state().modeId = MovementModes.WALKING;

        assertTrue(loaded.hasGameplayTag(strolling, true), "the author's own came back");
        assertTrue(loaded.hasGameplayTag(MoverTags.IS_ON_GROUND, true), "beside Unreal's");
        assertEquals(
                GameplayTagContainer.of(
                        MoverTags.IS_IN_AIR, MoverTags.IS_FALLING, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION),
                loaded.modes().get(MovementModes.FALLING).gameplayTags(),
                "and falling's are its own");
    }

    private static MoveTransition fluidRuleOn(CharacterMovementComponent mover, String modeId) {
        return mover.modes().transitionsOf(modeId).stream()
                .filter(rule -> rule.id().equals(EnterFluidTransition.ID))
                .findFirst()
                .orElseThrow();
    }

    private static CompoundTag modeTags(CompoundTag componentTag) {
        return componentTag.getCompound("_additional").getCompound(MovementComponent.MODES_KEY);
    }

    private static CompoundTag settingTags(CompoundTag componentTag) {
        return componentTag.getCompound("_additional").getCompound(MovementComponent.SETTINGS_KEY);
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
        MoveSolver.step(
                state,
                new MoveInput(),
                env,
                mover.settings(),
                mover.modes(),
                // floor everywhere: walking asks for falling the moment a sweep finds no ground, and
                // this test is about the fluid rule, not about standing on something
                (delta, out) -> {
                    out.reset();
                    out.onGround = true;
                },
                new MoveSolver.Scratch());
        return state.modeId;
    }
}
