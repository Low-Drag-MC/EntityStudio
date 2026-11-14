package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * What tags a body holds, and what the simulation does by them — Unreal's Mover tags:
 * each mode's own, the running features', the stance's and the external ones, and the two things the
 * simulation reads them for.
 */
class MoverTagsTest {

    private static final float DT = 1f / 20f;
    private static final GameplayTag DASH = GameplayTag.of("test.dash");

    private static MoveInput tick() {
        MoveInput input = new MoveInput();
        input.dt = DT;
        return input;
    }

    private static StateTags bound() {
        StateTags tags = new StateTags();
        tags.bind(Worlds.characterTable());
        return tags;
    }

    /** Unreal's modes carry these from their constructors; the two we add carry ours. */
    @Test
    void eachShippedModeCarriesUnrealsTags() {
        ModeTable table = Worlds.characterTable();
        assertEquals(
                GameplayTagContainer.of(MoverTags.IS_ON_GROUND),
                table.get(MovementModes.WALKING).gameplayTags(),
                "WalkingMode.cpp:24");
        assertEquals(
                GameplayTagContainer.of(
                        MoverTags.IS_IN_AIR, MoverTags.IS_FALLING, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION),
                table.get(MovementModes.FALLING).gameplayTags(),
                "FallingMode.cpp:30-32");
        assertEquals(
                GameplayTagContainer.of(MoverTags.IS_IN_AIR, MoverTags.IS_FLYING),
                table.get(MovementModes.FLYING).gameplayTags(),
                "FlyingMode.cpp:19-20");
        assertEquals(
                GameplayTagContainer.of(MoverTags.IS_SWIMMING),
                table.get(MovementModes.SWIMMING).gameplayTags(),
                "SwimmingMode.cpp:21");
        assertEquals(
                GameplayTagContainer.of(
                        MoverTags.IS_IN_AIR, MoverTags.IS_GLIDING, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION),
                table.get(MovementModes.GLIDING).gameplayTags());
        assertEquals(
                GameplayTagContainer.of(MoverTags.IS_CLIMBING),
                table.get(MovementModes.CLIMBING).gameplayTags());
    }

    /** A parent is found unless the question is exact — {@code mover} covers {@code mover.is_falling}. */
    @Test
    void aParentIsFoundUnlessExact() {
        MoveState falling = Worlds.in(MovementModes.FALLING);
        StateTags tags = bound();
        assertTrue(tags.has(falling, MoverTags.IS_FALLING, true));
        assertTrue(tags.has(falling, MoverTags.MOVER, false), "the parent, asked loosely");
        assertFalse(tags.has(falling, MoverTags.MOVER, true), "and not asked exactly");
        assertFalse(tags.has(falling, MoverTags.IS_ON_GROUND, false));
    }

    /** From outside, from a running modifier, from a running move, from the stance — each counts. */
    @Test
    void everySourceGivesTheBodyItsTags() {
        StateTags tags = bound();
        GameplayTagContainer external = new GameplayTagContainer();
        tags.external(external);
        MoveState state = Worlds.in(MovementModes.WALKING);

        GameplayTag loose = GameplayTag.of("test.loose");
        assertFalse(tags.has(state, loose, true));
        external.add(loose);
        assertTrue(tags.has(state, loose, true), "added from outside, read by reference");
        assertTrue(tags.has(state, GameplayTag.of("test"), false), "its parent, asked loosely");
        assertFalse(tags.has(state, GameplayTag.of("test"), true), "and not asked exactly");

        GameplayTag slow = GameplayTag.of("test.slow");
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(slow));
        assertFalse(tags.has(state, slow, true), "a queued modifier holds nothing yet");
        state.modifiers.flush(DT, () -> state);
        assertTrue(tags.has(state, slow, true), "a running one does");

        state.layered.add(LinearVelocityMove.impulse(1f, 0f, 0f).tagged(DASH));
        assertFalse(tags.has(state, DASH, true), "a queued move holds nothing yet");

        state.block(CharacterMoveBlock.TYPE).crouching = true;
        assertTrue(tags.has(state, MoverTags.IS_CROUCHING, true), "the legs' stance");
        assertTrue(
                tags.has(state, GameplayTag.of("mover.stance"), false),
                "and its parent — Unreal's stance modifier gets this backwards");
    }

    /**
     * Every source is in the collection too, and a running move's is the one to watch: Unreal's
     * layered moves answer {@code HasGameplayTag} and never add to {@code GetGameplayTags}, so a
     * montage is found by asking and missing from every tag event.
     */
    @Test
    void everySourceIsCollected() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        GameplayTag slow = GameplayTag.of("test.slow");
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(slow));
        state.modifiers.flush(DT, () -> state);
        state.layered.add(LinearVelocityMove.push(new Vector3f(1f, 0f, 0f), -1f, MoveMixMode.ADDITIVE_VELOCITY)
                .tagged(DASH));
        state.layered.generate(
                state, tick(), new MoveEnv(), SharedSettings.defaults(), new MovementMixer(), new ProposedMove());
        state.block(CharacterMoveBlock.TYPE).crouching = true;
        GameplayTagContainer collected = new GameplayTagContainer();
        bound().collect(state, collected);

        assertTrue(bound().has(state, DASH, true), "a running move's tag, asked for");
        assertTrue(collected.hasTagExact(DASH), "and collected");
        assertTrue(collected.hasTagExact(slow), "a running modifier's");
        assertTrue(collected.hasTagExact(MoverTags.IS_CROUCHING), "the stance's");
        assertTrue(collected.hasTagExact(MoverTags.IS_FALLING), "beside the mode's");
    }

    /**
     * A copy of the state holds what the original did — the copy a rollback restores and a
     * prediction runs is asked the same questions.
     */
    @Test
    void aCopiedStateHoldsTheSameTags() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        GameplayTag slow = GameplayTag.of("test.slow");
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(slow));
        state.modifiers.flush(DT, () -> state);
        state.layered.add(LinearVelocityMove.push(new Vector3f(1f, 0f, 0f), -1f, MoveMixMode.ADDITIVE_VELOCITY)
                .tagged(DASH));
        state.layered.generate(
                state, tick(), new MoveEnv(), SharedSettings.defaults(), new MovementMixer(), new ProposedMove());

        MoveState copy = state.copy();
        assertTrue(bound().has(copy, DASH, true), "the running move's");
        assertTrue(bound().has(copy, slow, true), "the running modifier's");
    }

    /** A montage's travel is root motion from a montage, whatever else it was given — Unreal's montage move. */
    @Test
    void aMontagesTravelCarriesItsTag() {
        MontageRootMotionMove montage = new MontageRootMotionMove();
        assertTrue(montage.hasGameplayTag(MoverTags.ANIM_ROOT_MOTION_MONTAGE, true));
        assertTrue(montage.hasGameplayTag(MoverTags.ANIM_ROOT_MOTION, false), "and, loosely, is root motion");
        assertFalse(montage.hasGameplayTag(MoverTags.ANIM_ROOT_MOTION, true), "but not that very tag");
        GameplayTagContainer collected = new GameplayTagContainer();
        montage.collectGameplayTags(collected);
        assertTrue(collected.hasTagExact(MoverTags.ANIM_ROOT_MOTION_MONTAGE), "and says so when collected");
    }

    /** Ending by tag: a queued feature never starts, a running one leaves at the next flush. */
    @Test
    void cancellingByTagReachesQueuedAndRunning() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(DASH));
        state.modifiers.flush(DT, () -> state);
        state.modifiers.queue(ScaledSpeedModifier.of(0.8f, -1f).tagged(DASH));
        LayeredMove running = LinearVelocityMove.push(new Vector3f(1f, 0f, 0f), -1f, MoveMixMode.ADDITIVE_VELOCITY)
                .tagged(DASH);
        state.layered.add(running);
        state.layered.generate(
                state, tick(), new MoveEnv(), SharedSettings.defaults(), new MovementMixer(), new ProposedMove());
        state.layered.add(LinearVelocityMove.impulse(0f, 1f, 0f).tagged(DASH));

        assertTrue(state.modifiers.hasTag(DASH, true) && state.layered.hasTag(DASH, true));
        assertTrue(state.modifiers.cancelByTag(GameplayTag.of("test"), false), "a parent reaches it, asked loosely");
        assertTrue(state.layered.cancelByTag(GameplayTag.of("test"), false));

        assertEquals(0, state.modifiers.queuedCount(), "the queued modifier never starts");
        assertEquals(0, state.modifiers.activeCount(), "the running one has left");
        assertTrue(running.cancelRequested, "the running move is marked for the flush");
        assertFalse(
                state.layered.hasTag(DASH, true),
                "and from the moment it is cancelled it is not a feature the body has");
        assertFalse(bound().has(state, DASH, true), "nor a tag the body holds");
        GameplayTagContainer collected = new GameplayTagContainer();
        bound().collect(state, collected);
        assertFalse(collected.hasTagExact(DASH), "nor one it is heard to hold");
    }

    /** Asked exactly, a parent reaches nothing. */
    @Test
    void anExactCancelNeedsTheVeryTag() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f).tagged(DASH));
        assertFalse(state.modifiers.cancelByTag(GameplayTag.of("test"), true));
        assertEquals(1, state.modifiers.queuedCount());
    }

    /**
     * Unreal's rule: a root motion move that would override everything keeps the mode's vertical when the state says
     * so — falling does, so gravity goes on working ({@code UMovementModeStateMachine::OnSimulationTick}, the
     * {@code Mover_SkipVerticalAnimRootMotion} downgrade).
     */
    @Test
    void rootMotionThatOverridesEverythingKeepsGravityInAFall() {
        MoveState tagged = Worlds.in(MovementModes.FALLING);
        MoveState untagged = Worlds.in(MovementModes.FALLING);
        MoveState flying = Worlds.in(MovementModes.FLYING);
        for (MoveState state : List.of(tagged, untagged, flying)) {
            state.velocity.set(0f, -5f, 0f);
        }
        tagged.layered.add(LinearVelocityMove.push(new Vector3f(3f, 0f, 0f), 1f, MoveMixMode.OVERRIDE_ALL)
                .tagged(MoverTags.ANIM_ROOT_MOTION_MONTAGE));
        untagged.layered.add(LinearVelocityMove.push(new Vector3f(3f, 0f, 0f), 1f, MoveMixMode.OVERRIDE_ALL));
        flying.layered.add(LinearVelocityMove.push(new Vector3f(3f, 0f, 0f), 1f, MoveMixMode.OVERRIDE_ALL)
                .tagged(MoverTags.ANIM_ROOT_MOTION_MONTAGE));
        // the game's leave and the body's own switch, or flight's rule takes it out of the air mode
        flying.block(CharacterMoveBlock.TYPE).flying = true;
        MoveEnv mayFly = new MoveEnv();
        mayFly.mayFly = true;

        Worlds.run(tagged, tick(), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        Worlds.run(untagged, tick(), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        Worlds.run(flying, tick(), mayFly, Worlds.characterTable(), Worlds.NOWHERE, 1);

        assertEquals(0f, untagged.velocity.y, 1e-5f, "overriding everything, the fall is gone");
        assertTrue(
                tagged.velocity.y < -5f,
                "root motion in a fall keeps the fall and adds the tick's gravity, got " + tagged.velocity.y);
        assertEquals(3f, tagged.velocity.x, 1e-4f, "and still takes the move's horizontal");
        assertEquals(MovementModes.FLYING, flying.modeId, "still flying");
        assertEquals(
                0f,
                flying.velocity.y,
                1e-5f,
                "and flight does not ask for it, so the same root motion overrides everything there");
    }

    /**
     * And as it ends: a root motion move that kept the fall while it ran keeps it when it stops,
     * even told to stop the body — our rule for a move that leaves the vertical alone, which the
     * downgrade is. Unreal replaces the whole velocity there.
     */
    @Test
    void rootMotionThatKeptTheFallKeepsItAsItEnds() {
        MoveState tagged = Worlds.in(MovementModes.FALLING);
        MoveState untagged = Worlds.in(MovementModes.FALLING);
        for (MoveState state : List.of(tagged, untagged)) {
            state.velocity.set(0f, -5f, 0f);
        }
        LinearVelocityMove taggedMove = LinearVelocityMove.push(new Vector3f(3f, 0f, 0f), DT, MoveMixMode.OVERRIDE_ALL);
        taggedMove.tagged(MoverTags.ANIM_ROOT_MOTION_MONTAGE).finish.stop();
        tagged.layered.add(taggedMove);
        LinearVelocityMove plainMove = LinearVelocityMove.push(new Vector3f(3f, 0f, 0f), DT, MoveMixMode.OVERRIDE_ALL);
        plainMove.finish.stop();
        untagged.layered.add(plainMove);

        Worlds.run(tagged, tick(), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 2);
        Worlds.run(untagged, tick(), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 2);

        assertTrue(tagged.layered.isEmpty() && untagged.layered.isEmpty(), "both have ended");
        assertTrue(tagged.velocity.y < -5f, "the fall is kept through the stop, got " + tagged.velocity.y);
        assertTrue(
                untagged.velocity.y > tagged.velocity.y,
                "while the one that overrode it all along started falling again from the stop");
    }

    /**
     * Held by a running feature, landing is not — the floor stops the fall and the body rests on it
     * in the air mode, touching it.
     */
    @Test
    void disabledLandingKeepsAFallingBodyFalling() {
        MoveState held = Worlds.in(MovementModes.FALLING);
        MoveState free = Worlds.in(MovementModes.FALLING);
        for (MoveState state : List.of(held, free)) {
            state.velocity.set(0f, -2f, 0f);
        }
        held.modifiers.queue(ScaledSpeedModifier.of(1f, -1f).tagged(MoverTags.DISABLE_LANDING));
        held.modifiers.flush(DT, () -> held);

        Worlds.run(held, tick(), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 2);
        Worlds.run(free, tick(), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 2);

        assertEquals(MovementModes.WALKING, free.modeId, "free, it lands");
        assertEquals(MovementModes.FALLING, held.modeId, "held, it does not");
        assertEquals(0f, held.velocity.y, 1e-6f, "but the floor still stops it");
        assertTrue(
                held.block(CharacterMoveBlock.TYPE).grounded,
                "and it is touching the floor it rests on, or every tick of resting is a landing");
    }

    /**
     * Added from outside, it holds nothing — ChaosMover's landing check asks the simulation's own tags
     * ({@code UChaosMoverSimulation::HasGameplayTag}), and an outside tag is not rolled back with the state, so a
     * replay would land where the tick it replays did not.
     */
    @Test
    void anOutsideDisableLandingIsNotReadByTheSimulation() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.velocity.set(0f, -2f, 0f);
        MoveEnv outside = new MoveEnv();
        outside.tags.external(GameplayTagContainer.of(MoverTags.DISABLE_LANDING));

        Worlds.run(state, tick(), outside, Worlds.characterTable(), Worlds.FLOOR, 1);

        assertEquals(MovementModes.WALKING, state.modeId, "it lands");
        assertTrue(outside.tags.has(state, MoverTags.DISABLE_LANDING, true), "though the body holds the tag");
    }
}
