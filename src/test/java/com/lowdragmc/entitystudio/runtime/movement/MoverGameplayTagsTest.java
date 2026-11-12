package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>The mover's tag API</b> — Unreal's {@code UMoverComponent} tag functions and events (R10): what
 * the body holds, the loose tags added from outside, ending features by tag, and being told when a tag
 * comes or goes.
 */
class MoverGameplayTagsTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    private static final GameplayTag DASH = GameplayTag.of("test.dash");

    /** A floor at the feet: going down is refused, going up is free. */
    private static final MoveExecutor FLOOR = (delta, out) -> {
        out.reset();
        out.moved.set(delta.x, Math.max(delta.y, 0f), delta.z);
        out.onGround = delta.y < 0f;
        out.verticalCollision = delta.y < 0f;
    };

    private static MoveInput tick() {
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        return input;
    }

    /** Standing, one tick in, so walking has been entered. */
    private static CharacterMovementComponent standing() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.modes();
        mover.state().modeId = MovementModes.WALKING;
        mover.state().block(CharacterMoveBlock.TYPE).land(1f);
        mover.solve(tick(), FLOOR);
        return mover;
    }

    /** What a listener hears, in order. */
    private static List<String> listen(MovementComponent mover) {
        List<String> heard = new ArrayList<>();
        mover.addGameplayTagListener(new MovementComponent.GameplayTagListener() {
            @Override
            public void onGameplayTagAdded(
                    MovementComponent m,
                    GameplayTag tag,
                    MovementComponent.MoverEventContext context,
                    boolean external) {
                heard.add("+" + tag.name() + (external ? " ext" : "") + (context.causedByRollback() ? " rb" : ""));
            }

            @Override
            public void onGameplayTagRemoved(
                    MovementComponent m,
                    GameplayTag tag,
                    MovementComponent.MoverEventContext context,
                    boolean external) {
                heard.add("-" + tag.name() + (external ? " ext" : "") + (context.causedByRollback() ? " rb" : ""));
            }
        });
        return heard;
    }

    /** Unreal's {@code IsOnGround}, {@code IsFalling} and {@code CanActorJump} are the tags, asked exactly. */
    @Test
    void theCharacterQuestionsAreTheTags() {
        CharacterMovementComponent mover = standing();
        assertTrue(mover.hasGameplayTag(MoverTags.IS_ON_GROUND, true));
        assertTrue(mover.canActorJump(), "CanActorJump is IsOnGround");
        assertFalse(mover.isFalling());

        mover.addGameplayTag(MoverTags.IS_FALLING);
        assertTrue(mover.isFalling(), "from any source — here one added from outside");
        assertTrue(mover.getGameplayTags().hasTagExact(MoverTags.IS_FALLING));
        mover.removeGameplayTag(MoverTags.IS_FALLING);
        assertFalse(mover.isFalling());
    }

    /**
     * Tag events once the tick has settled: the ones going first, then the ones arriving — Unreal's
     * order ({@code MoverComponent.cpp:2786-2837}).
     */
    @Test
    void leavingTheGroundIsHeardAsTagsGoingAndComing() {
        CharacterMovementComponent mover = standing();
        List<String> heard = listen(mover);

        mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        mover.solve(tick(), FLOOR);
        mover.dispatchTagChanges();

        assertEquals(
                List.of(
                        "-mover.is_on_ground",
                        "+mover.is_in_air",
                        "+mover.is_falling",
                        "+mover.skip_vertical_anim_root_motion"),
                heard);
    }

    /** Nothing changes, nothing is said. */
    @Test
    void aQuietTickIsSilent() {
        CharacterMovementComponent mover = standing();
        List<String> heard = listen(mover);
        mover.solve(tick(), FLOOR);
        mover.dispatchTagChanges();
        assertEquals(List.of(), heard);
    }

    /**
     * Added from outside, announced at once and marked external — unless the simulation already
     * gives the body that tag, in which case nothing changed as far as anybody can tell
     * ({@code MoverComponent.cpp:745-801}).
     */
    @Test
    void anExternalTagIsAnnouncedAtOnceUnlessAlreadyHeld() {
        CharacterMovementComponent mover = standing();
        List<String> heard = listen(mover);

        mover.addGameplayTag(DASH);
        mover.addGameplayTag(DASH); // not counted
        mover.addGameplayTag(MoverTags.IS_ON_GROUND); // walking already gives it
        mover.removeGameplayTag(DASH);
        mover.removeGameplayTag(MoverTags.IS_ON_GROUND); // and still gives it

        assertEquals(List.of("+test.dash ext", "-test.dash ext"), heard);
    }

    /**
     * ⚠️ A round after a correction is marked, so a listener can tell the server taking back what
     * this copy predicted from anything new. Unreal's non-Chaos backends never set it.
     */
    @Test
    void aRoundAfterACorrectionIsMarked() {
        CharacterMovementComponent mover = standing();
        List<String> heard = listen(mover);
        mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        mover.solve(tick(), FLOOR);
        mover.dispatchTagChanges();
        heard.clear();

        // the server says it never left the ground: the state goes back and the rollback is told
        mover.state().modeId = MovementModes.WALKING;
        mover.notifySimulationRollback(2);
        mover.dispatchTagChanges();

        assertTrue(heard.contains("+mover.is_on_ground rb"), "heard " + heard);
        assertTrue(heard.contains("-mover.is_falling rb"), "heard " + heard);

        // and only that round: the next change, with no correction behind it, is news
        heard.clear();
        mover.state().modeId = MovementModes.FALLING;
        mover.dispatchTagChanges();
        assertTrue(heard.contains("-mover.is_on_ground") && heard.contains("+mover.is_falling"), "heard " + heard);
    }

    /**
     * The other way round from {@link #anExternalTagIsAnnouncedAtOnceUnlessAlreadyHeld}: a tag held
     * from outside is not announced when the simulation starts giving it too, nor as going when it
     * stops — it was held all along.
     */
    @Test
    void aTagHeldFromOutsideIsNotAnnouncedByTheSimulation() {
        CharacterMovementComponent mover = standing();
        mover.addGameplayTag(MoverTags.IS_FALLING);
        List<String> heard = listen(mover);

        mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        mover.solve(tick(), FLOOR);
        mover.dispatchTagChanges();
        assertTrue(heard.contains("+mover.is_in_air"), "the air arrives, heard " + heard);
        assertFalse(heard.contains("+mover.is_falling"), "the fall was already held, heard " + heard);

        for (int i = 0; i < 60 && !MovementModes.WALKING.equals(mover.state().modeId); i++) {
            mover.solve(tick(), FLOOR);
        }
        mover.dispatchTagChanges();
        assertTrue(heard.contains("-mover.is_in_air"), "landed, heard " + heard);
        assertFalse(heard.contains("-mover.is_falling"), "and the fall is still held, heard " + heard);
    }

    /**
     * ⚠️ A listener that takes itself off while being told — a script switching itself off on the
     * air tag — does not cost the one after it the event.
     */
    @Test
    void aListenerLeavingDuringARoundDoesNotSilenceTheNext() {
        CharacterMovementComponent mover = standing();
        List<String> heard = new ArrayList<>();
        MovementComponent.GameplayTagListener leaving = new MovementComponent.GameplayTagListener() {
            @Override
            public void onGameplayTagAdded(
                    MovementComponent m,
                    GameplayTag tag,
                    MovementComponent.MoverEventContext context,
                    boolean external) {
                m.removeGameplayTagListener(this);
            }
        };
        mover.addGameplayTagListener(leaving);
        mover.addGameplayTagListener(new MovementComponent.GameplayTagListener() {
            @Override
            public void onGameplayTagAdded(
                    MovementComponent m,
                    GameplayTag tag,
                    MovementComponent.MoverEventContext context,
                    boolean external) {
                heard.add(tag.name());
            }
        });

        mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        mover.solve(tick(), FLOOR);
        mover.dispatchTagChanges();

        assertTrue(heard.contains("mover.is_in_air"), "heard " + heard);
    }

    /**
     * ⚠️ Unreal's order: the body's new set is in place before anybody is told, so a listener that
     * puts a tag on from outside as the simulation takes it off — coyote time on leaving the ground —
     * is announced as putting it on, and later as taking it off.
     */
    @Test
    void aTagPutOnFromOutsideDuringARoundIsJudgedAgainstTheNewSet() {
        CharacterMovementComponent mover = standing();
        List<String> heard = listen(mover);
        mover.addGameplayTagListener(new MovementComponent.GameplayTagListener() {
            @Override
            public void onGameplayTagRemoved(
                    MovementComponent m,
                    GameplayTag tag,
                    MovementComponent.MoverEventContext context,
                    boolean external) {
                if (!external && tag == MoverTags.IS_ON_GROUND) {
                    m.addGameplayTag(MoverTags.IS_ON_GROUND);
                }
            }
        });

        mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        mover.solve(tick(), FLOOR);
        mover.dispatchTagChanges();
        mover.removeGameplayTag(MoverTags.IS_ON_GROUND);

        assertEquals(
                List.of(
                        "-mover.is_on_ground",
                        "+mover.is_on_ground ext",
                        "+mover.is_in_air",
                        "+mover.is_falling",
                        "+mover.skip_vertical_anim_root_motion",
                        "-mover.is_on_ground ext"),
                heard);
    }

    /**
     * A move scheduled for a later frame is a feature too — Unreal's scheduled moves wait in the queue
     * its {@code CancelFeaturesWithTag} and {@code HasFeaturesWithTag} walk.
     */
    @Test
    void aScheduledMoveIsFoundAndCancelledByTag() {
        CharacterMovementComponent mover = standing();
        CharacterMovementComponent control = standing();
        for (CharacterMovementComponent body : List.of(mover, control)) {
            assertTrue(body.scheduleLayeredMove(
                    LinearVelocityMove.impulse(0f, 6f, 0f).tagged(DASH)));
        }
        assertTrue(mover.hasFeaturesWithTag(DASH, true), "waiting for its frame, it is found");

        assertTrue(mover.cancelFeaturesWithTag(DASH, true));
        assertFalse(mover.hasFeaturesWithTag(DASH, true));
        float rose = 0f;
        float controlRose = 0f;
        for (int frame = 1; frame <= 12; frame++) {
            for (CharacterMovementComponent body : List.of(mover, control)) {
                MoveInput input = tick();
                input.tick = frame;
                body.solve(input, FLOOR);
            }
            rose = Math.max(rose, mover.state().velocity.y);
            controlRose = Math.max(controlRose, control.state().velocity.y);
        }
        assertTrue(controlRose > 1f, "left alone, it runs on its frame, rising " + controlRose);
        assertEquals(0f, rose, 1e-6f, "cancelled, it never does");
    }

    /** ⚠️ Not on a proxy: its state is the server's, and what it cancelled comes back with the next. */
    @Test
    void aProxyDoesNotCancel() {
        CharacterMovementComponent mover = standing();
        mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(DASH));
        mover.solve(tick(), FLOOR);
        mover.setRole(MovementRole.SIMULATED);

        assertFalse(mover.cancelFeaturesWithTag(DASH, true));
        assertEquals(1, mover.state().modifiers.activeCount());
    }

    /** Ending by tag: a layered move and a modifier alike; never the mode. */
    @Test
    void cancellingFeaturesWithATagEndsMovesAndModifiers() {
        GameplayTag slow = GameplayTag.of("test.slow");
        CharacterMovementComponent mover = standing();
        mover.queueLayeredMove(LinearVelocityMove.impulse(1f, 0f, 0f).tagged(DASH));
        assertTrue(mover.hasFeaturesWithTag(DASH, true), "a queued move counts for Has Features");
        mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(slow));
        assertTrue(mover.hasFeaturesWithTag(slow, true), "and a queued modifier");
        assertFalse(mover.hasGameplayTag(DASH, true), "but a queued feature gives the body nothing");

        assertTrue(mover.cancelFeaturesWithTag(GameplayTag.of("test"), false));
        assertFalse(mover.hasFeaturesWithTag(DASH, true));
        assertFalse(mover.hasFeaturesWithTag(slow, true));
        assertFalse(mover.cancelFeaturesWithTag(MoverTags.IS_ON_GROUND, true), "never the mode");
        assertEquals(MovementModes.WALKING, mover.state().modeId);
    }

    /**
     * ⚠️ Running ones too, and at once: a move's cancel waits for the next flush, but whoever
     * cancelled it asking straight after must hear it gone — the same answer a modifier gives, which
     * leaves on the spot.
     */
    @Test
    void aRunningFeatureIsGoneTheMomentItIsCancelled() {
        CharacterMovementComponent mover = standing();
        mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(DASH));
        mover.queueLayeredMove(LinearVelocityMove.push(
                        new org.joml.Vector3f(1f, 0f, 0f),
                        -1f,
                        com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.ADDITIVE_VELOCITY)
                .tagged(DASH));
        mover.solve(tick(), FLOOR);
        assertTrue(mover.hasGameplayTag(DASH, true), "both running, so the body holds the tag");

        assertTrue(mover.cancelFeaturesWithTag(DASH, true));
        assertFalse(mover.hasFeaturesWithTag(DASH, true), "no feature carries it any more");
        assertFalse(mover.hasGameplayTag(DASH, true), "and the body no longer holds it");
    }
}
