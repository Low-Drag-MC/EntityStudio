package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * <b>Folding the layers' combined answer into the mode's</b> — {@code MoveSolver.merge}, on its own.
 *
 * <p>This is the second of the two mixing steps and the one with no test of its own until a player
 * reported a bug it caused. It is worth having separately from {@code LayeredMoveGroup}'s mixing
 * because the two have <b>different inputs</b>: the group folds moves into each other, this folds
 * the result into something a movement mode proposed — so "what happens to the mode's own opinion"
 * is a question only this can answer.
 */
class MergeRulesTest {

    /**
     * ⭐⭐⭐ <b>A move that proposes no turn must not erase the mode's turn.</b>
     *
     * <p>Reported from a world: hold right, roll, and the body <b>snaps back</b> when the roll ends
     * instead of carrying on. A roll is a {@code MontageRootMotionMove}, which mixes by
     * {@code OVERRIDE_EXCEPT_VERTICAL_VELOCITY} and — by a deliberate decision of ours, doc 19
     * §6.7 — produces <b>no angular velocity at all</b>. So "every override takes the angular
     * velocity" set the turn to zero for the whole roll: the body stopped turning toward the
     * direction being held, and the facing had to catch up all at once when the roll finished.
     *
     * <p>⚠️⚠️ Unreal's rule is right <b>for Unreal</b>, and that is the lesson. Its
     * {@code FLayeredMove_AnimRootMotion} extracts an angular velocity from the root motion
     * rotation ({@code AnimRootMotionLayeredMove.cpp:110-112}), so overriding with it is overriding
     * with something. Transcribing one half of a pair is worse than transcribing neither.
     */
    @Test
    void anOverrideWithNoTurnOfItsOwnLeavesTheModesTurnAlone() {
        for (MoveMixMode override : new MoveMixMode[]{
                MoveMixMode.OVERRIDE_VELOCITY,
                MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY,
                MoveMixMode.OVERRIDE_ALL}) {
            // the mode's proposal: turning the body toward where the stick points
            ProposedMove proposed = new ProposedMove();
            proposed.angularYaw = 240f;

            // the layer: a root motion move, which moves the body and says nothing about turning
            ProposedMove layers = new ProposedMove();
            layers.velocity.set(0f, 0f, 5f);

            MoveSolver.merge(proposed, layers, override, 0.05f, false);
            assertEquals(240f, proposed.angularYaw, 1e-4f,
                    override + " must not erase a turn it never had an opinion about");
        }
    }

    /** But one that does propose a turn still overrides — the half of the rule that was right. */
    @Test
    void anOverrideWithATurnOfItsOwnStillWins() {
        ProposedMove proposed = new ProposedMove();
        proposed.angularYaw = 240f;

        ProposedMove layers = new ProposedMove();
        layers.angularYaw = -90f;
        layers.hasAngularVelocity = true;

        MoveSolver.merge(proposed, layers, MoveMixMode.OVERRIDE_VELOCITY, 0.05f, false);
        assertEquals(-90f, proposed.angularYaw, 1e-4f);
    }

    /** And an additive one adds to it, as Unreal's additive branch does with {@code +=}. */
    @Test
    void anAdditiveTurnAddsToTheModes() {
        ProposedMove proposed = new ProposedMove();
        proposed.angularYaw = 100f;

        ProposedMove layers = new ProposedMove();
        layers.angularYaw = 30f;
        layers.hasAngularVelocity = true;

        MoveSolver.merge(proposed, layers, MoveMixMode.ADDITIVE_VELOCITY, 0.05f, false);
        assertEquals(130f, proposed.angularYaw, 1e-4f);
    }

    /**
     * ⭐⭐⭐ <b>Allow Turn During Root Motion: both rotations apply.</b> Unreal's
     * {@code bAllowPhysicsRotationDuringAnimRootMotion}, whose two statements are
     * <i>"{@code if (flag || !HasAnimRootMotion()) PhysicsRotation(dt);}"</i> and then
     * <i>"apply Root Motion rotation after movement is complete"</i>
     * ({@code CharacterMovementComponent.cpp:3044-3056}).
     *
     * <p>Composed rather than one winning, which is the whole ask: the player keeps steering while
     * the clip's own turn is added on top. Off — the default — the clip takes it outright.
     */
    @Test
    void allowingATurnDuringRootMotionComposesTheClipsTurnWithTheModes() {
        ProposedMove proposed = new ProposedMove();
        proposed.angularYaw = 240f;                      // the mode turning toward the stick

        ProposedMove layers = new ProposedMove();
        layers.angularYaw = -90f;                        // the clip's own turn
        layers.hasAngularVelocity = true;
        layers.angularIsRootMotion = true;

        MoveSolver.merge(proposed, layers, MoveMixMode.OVERRIDE_ALL, 0.05f, true);
        assertEquals(150f, proposed.angularYaw, 1e-4f, "both applied");
    }

    /** And off — the default — the clip owns the facing, which is what the flag opts out of. */
    @Test
    void theClipOwnsTheFacingByDefault() {
        ProposedMove proposed = new ProposedMove();
        proposed.angularYaw = 240f;

        ProposedMove layers = new ProposedMove();
        layers.angularYaw = -90f;
        layers.hasAngularVelocity = true;
        layers.angularIsRootMotion = true;

        MoveSolver.merge(proposed, layers, MoveMixMode.OVERRIDE_ALL, 0.05f, false);
        assertEquals(-90f, proposed.angularYaw, 1e-4f);
        assertFalse(SharedSettings.defaults().characterMovement().allowTurnDuringRootMotion,
                "and that default is Unreal's: \"Old default behavior\"");
    }

    /**
     * ⚠️⚠️ <b>The flag is about animation, not about overriding.</b> Unreal gates it on
     * {@code HasAnimRootMotion()}, and a move somebody authored in a movement graph that proposes a
     * turn under an override chose that override — turning it into an addition behind their back
     * would make a lock-on or a scripted spin silently blend with the walk's turning.
     */
    @Test
    void anAuthoredMovesTurnStillOverridesEvenWhenTurningIsAllowed() {
        ProposedMove proposed = new ProposedMove();
        proposed.angularYaw = 240f;

        ProposedMove layers = new ProposedMove();
        layers.angularYaw = -90f;
        layers.hasAngularVelocity = true;
        // no angularIsRootMotion: this turn did not come out of a clip

        MoveSolver.merge(proposed, layers, MoveMixMode.OVERRIDE_ALL, 0.05f, true);
        assertEquals(-90f, proposed.angularYaw, 1e-4f);
    }

    /**
     * ⚠️ The same shape one field over: a shove has no opinion about which way the character is
     * trying to go, and must not overwrite the mode's with an empty one — or the body animates as
     * though the player let go of the stick while being thrown.
     */
    @Test
    void aShoveDoesNotEraseTheModesIntent() {
        ProposedMove proposed = new ProposedMove();
        proposed.directionIntent.set(0f, 0f, 1f);
        proposed.hasDirectionIntent = true;

        ProposedMove layers = new ProposedMove();
        layers.velocity.set(8f, 0f, 0f);

        MoveSolver.merge(proposed, layers, MoveMixMode.ADDITIVE_VELOCITY, 0.05f, false);
        assertEquals(1f, proposed.directionIntent.z, 1e-5f);
    }

    /** The linear side of an except-vertical override: horizontal taken, vertical kept. */
    @Test
    void exceptVerticalKeepsTheModesVerticalVelocity() {
        ProposedMove proposed = new ProposedMove();
        proposed.velocity.set(1f, -9f, 1f);      // the mode is falling

        ProposedMove layers = new ProposedMove();
        layers.velocity.set(5f, 0f, 5f);         // root motion, which knows nothing about gravity

        MoveSolver.merge(proposed, layers, MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, 0.05f, false);
        assertEquals(5f, proposed.velocity.x, 1e-4f);
        assertEquals(-9f, proposed.velocity.y, 1e-4f, "the fall is the mode's business, not the clip's");
        assertEquals(5f, proposed.velocity.z, 1e-4f);
    }
}
