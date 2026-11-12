package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A mode put on a live mover, run in a world, and taken off again</b> — Unreal's
 * {@code AddMovementModeFromObject} and {@code RemoveMovementMode} on something that is actually
 * ticking.
 *
 * <p>The unit tests pin the bookkeeping. What only a world shows is the other half: that a mode
 * added after the mover was built is one the tick really runs — sampled, swept and landed through
 * {@code Entity.move} — and that taking away the mode a body is in leaves a body that goes on moving,
 * rather than one the solver skips every tick of while it hangs in the air.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RuntimeModesGameTest {

    private RuntimeModesGameTest() {}

    /** Rises at one block a second through whatever the world allows, and nothing else. */
    private static final class Lift implements MovementMode {
        static final String ID = "test:lift";

        @Override
        public String id() {
            return ID;
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.velocity.set(0f, 1f, 0f);
            out.delta.set(out.velocity).mul(input.dt);
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult sweep) {
            sweep.reset();
            executor.sweep(proposed.delta, sweep);
            state.velocity.set(proposed.velocity);
        }
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aModeAddedAtRuntimeRunsAndRemovingItLetsTheBodyFall(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        CharacterMovementComponent movement = entity.movement();
        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "on its feet first", MovementModes.WALKING, movement.modeId());

        assertTrue(helper, "the mode went on", movement.addMovementMode(new Lift()));
        assertTrue(helper, "and the body can be sent into it", movement.queueNextMode(Lift.ID));
        double before = entity.getY();
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the body is in the added mode", Lift.ID, movement.modeId());
        double rose = entity.getY() - before;
        // a tick for the change to land, then nine at 1/20 block: ~0.45
        assertTrue(helper, "and the added mode is what moved it, rose " + rose, rose > 0.3 && rose < 0.6);

        assertTrue(helper, "the mode came off", movement.removeMovementMode(Lift.ID));
        assertEq(
                helper,
                "and the body is in the starting mode, not in the one that is gone",
                MovementModes.FALLING,
                movement.modeId());
        double top = entity.getY();
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);
        }
        // ⚠️ The failure this is for does not throw: a body left in a mode that is no longer there
        // is skipped by the solver every tick, and hangs where it was.
        assertTrue(
                helper,
                "it fell back to the floor instead of hanging, " + (top - entity.getY()) + " down",
                top - entity.getY() > 0.3);
        assertEq(helper, "and walks again", MovementModes.WALKING, movement.modeId());
        helper.succeed();
    }
}
