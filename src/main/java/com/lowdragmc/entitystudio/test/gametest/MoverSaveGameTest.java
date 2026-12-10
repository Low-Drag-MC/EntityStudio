package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.MountStates;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * What a mover's state marks {@code SAVE} comes back from a save — through the entity's own save data, the way a
 * chunk unloading and loading again takes it.
 *
 * <p>For two months none of it did: the component embedded the state with {@code NET} alone, the embed ANDs its flags
 * into every field's, and every {@code SAVE} bit came out zero. Tests that wrote the state's own schema straight to
 * bytes, which is not the path a save takes, stayed green.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoverSaveGameTest {

    private MoverSaveGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoversSavedStateComesBackFromTheEntitysSaveData(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MovementComponent mover = MoverPrefabs.give(entity);
        assertTrue(helper, "the body has a mover", mover != null);
        ESGameTestHelpers.tick(entity);

        // through the mover's own calls, which take a tick to land
        assertTrue(
                helper, "slowed", mover.queueModifier(ScaledSpeedModifier.of(0.5f, 30f)) != MovementModifier.NO_HANDLE);
        LinearVelocityMove dash = new LinearVelocityMove();
        dash.velocity.set(0.25f, 0f, 0f);
        dash.duration = 30f;
        dash.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        assertTrue(helper, "dashing", mover.queueLayeredMove(dash));
        assertTrue(helper, "lighter", mover.setGravityOverride(true, new Vector3f(0f, -3f, 0f)));
        ESGameTestHelpers.tick(entity);

        // and straight onto the state, the moment before the save: what a dragon banking or a body on a wall looks like
        MoveState state = mover.state();
        state.yaw = 73f;
        state.pitch = 12f;
        state.roll = -8f;
        // falling and drifting: nothing reads vanilla's saved motion back into the mover
        state.velocity.set(1.5f, -4f, 2.25f);
        state.gravity.setUp(true, new Vector3f(1f, 0f, 0f));
        state.block(CharacterMoveBlock.TYPE).flying = true;
        float dashElapsed = onlyLayered(state).elapsed;
        float slowElapsed = state.modifiers.find(ScaledSpeedModifier.class).elapsed;
        // and a montage's travel, which follows a montage a save does not keep: on the wire, never on disk
        MontageRootMotionMove attack = new MontageRootMotionMove();
        attack.montageRef = "estest:attack";
        attack.duration = 30f;
        assertTrue(helper, "attacking", state.layered.add(attack));
        assertEq(helper, "two moves on the body", 2, state.layered.size());

        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        assertTrue(
                helper,
                "the entity saved some state",
                !ESGameTestHelpers.savedState(saved).isEmpty());
        entity.discard();

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        loaded.load(saved);
        ESLevelRuntime.tick(loaded); // builds the tree the save is poured into
        MountStates.applyPending(loaded); // the next tick's first act, which is when the save is poured in
        MovementComponent back = ESEntityRuntime.mover(loaded);
        assertTrue(helper, "the loaded body has a mover", back != null && back != mover);
        MoveState restored = back.state();

        assertEq(helper, "yaw", 73f, restored.yaw, 1e-6f);
        assertEq(helper, "pitch", 12f, restored.pitch, 1e-6f);
        assertEq(helper, "roll", -8f, restored.roll, 1e-6f);
        assertEq(helper, "velocity", new Vector3f(1.5f, -4f, 2.25f), new Vector3f(restored.velocity));
        assertTrue(helper, "gravity overridden", restored.gravity.hasGravity());
        assertEq(helper, "to what it was", new Vector3f(0f, -3f, 0f), new Vector3f(restored.gravity.gravity()));
        assertTrue(helper, "up overridden", restored.gravity.hasUp());
        assertEq(helper, "to what it was", new Vector3f(1f, 0f, 0f), new Vector3f(restored.gravity.up()));
        CharacterMoveBlock legs = restored.peek(CharacterMoveBlock.TYPE);
        assertTrue(helper, "still flying", legs != null && legs.flying);

        // onlyLayered: the montage's travel did not come back, the dash did
        LayeredMove move = onlyLayered(restored);
        assertTrue(helper, "the dash is the same kind, found by name: " + move, move instanceof LinearVelocityMove);
        assertEq(
                helper,
                "its velocity",
                new Vector3f(0.25f, 0f, 0f),
                new Vector3f(((LinearVelocityMove) move).velocity));
        assertEq(helper, "how long it lasts", 30f, move.duration, 1e-6f);
        assertEq(helper, "how far into it the body was", dashElapsed, move.elapsed, 1e-6f);

        ScaledSpeedModifier slow = restored.modifiers.find(ScaledSpeedModifier.class);
        assertTrue(helper, "the slow came back", slow != null);
        assertEq(helper, "as slow", 0.5f, slow.speedScale, 1e-6f);
        assertEq(helper, "how far into it the body was", slowElapsed, slow.elapsed, 1e-6f);

        // and the first tick it runs keeps them: nothing reseeds a loaded body as if it had just been built
        ESGameTestHelpers.tick(loaded);
        assertEq(helper, "facing after a tick", 73f, back.state().yaw, 1e-3f);
        assertTrue(helper, "still slowed after a tick", back.state().modifiers.find(ScaledSpeedModifier.class) != null);
        assertEq(helper, "still dashing after a tick", 1, back.state().layered.size());
        helper.succeed();
    }

    private static LayeredMove onlyLayered(MoveState state) {
        List<LayeredMove> moves = state.layered.moves();
        if (moves.size() != 1) {
            throw new GameTestAssertException("one layered move, got " + moves);
        }
        return moves.getFirst();
    }
}
