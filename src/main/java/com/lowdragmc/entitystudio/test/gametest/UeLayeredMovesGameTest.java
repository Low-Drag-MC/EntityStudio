package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.LaunchMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToDynamicMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToMove;
import com.lowdragmc.entitystudio.core.movement.layered.RadialImpulseMove;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * <b>Unreal's remaining shipped layered moves on real bodies</b> — {@code MoveTo},
 * {@code MoveToDynamic}, {@code RadialImpulse} and {@code Launch}: registered, carried by a mover
 * through a real sweep, and reading a real entity where one is followed.
 *
 * <p>⚠️ In the air, above y 2: the {@code empty} template's barriers stand at y 1 and 2, and a body
 * carried into one stops against it, which makes "it arrived" true for the wrong reason.
 */
@GameTestHolder(EntityStudio.MODID)
public final class UeLayeredMovesGameTest {

    private UeLayeredMovesGameTest() {}

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /** Differences, not coordinates — GameTest runs at world coordinates where a float step is large. */
    private static void assertAt(GameTestHelper helper, String label, Vector3d expected, StudioEntity entity) {
        double off = Math.max(
                Math.abs(entity.getX() - expected.x),
                Math.max(Math.abs(entity.getY() - expected.y), Math.abs(entity.getZ() - expected.z)));
        assertTrue(helper, label + ": off by " + off, off < 1e-3);
    }

    /** ⭐ Carried along the line to its target, through the real sweep, and on its last tick. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveToCarriesABodyToItsTarget(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 4, 1));
        CharacterMovementComponent mover = entity.movement();
        ESGameTestHelpers.tick(entity);
        Vector3d from = new Vector3d(entity.getX(), entity.getY(), entity.getZ());
        Vector3d to = new Vector3d(from).add(2, 1, 1.5);
        assertTrue(helper, "queued", mover.queueLayeredMove(MoveToMove.between(from, to, 1f)));
        for (int tick = 0; tick < 20; tick++) {
            ESGameTestHelpers.tick(entity);
        }
        assertAt(helper, "at its target", to, entity);
        helper.succeed();
    }

    /** ⭐ Following a real entity: where it is on each tick is where the line ends. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveToDynamicFollowsARealEntity(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 4, 1));
        CharacterMovementComponent mover = entity.movement();
        ESGameTestHelpers.tick(entity);
        Pig pig = EntityType.PIG.create(helper.getLevel());
        pig.setNoAi(true);
        pig.setNoGravity(true);
        Vector3d from = new Vector3d(entity.getX(), entity.getY(), entity.getZ());
        pig.moveTo(from.x + 2, from.y, from.z, 0f, 0f);
        helper.getLevel().addFreshEntity(pig);

        MoveToDynamicMove move = new MoveToDynamicMove();
        move.start.set(from);
        // ⚠️ and the target too: one that is never found would otherwise leave the line ending at the
        // world's origin, millions of blocks off at GameTest coordinates — a body sent there sweeps
        // across everything in between and the server never finishes the tick
        move.target.set(from);
        move.duration = 1f;
        move.locationEntity = pig.getId();
        assertTrue(helper, "queued", mover.queueLayeredMove(move));
        for (int tick = 0; tick < 20; tick++) {
            if (tick == 10) {
                pig.setPos(from.x + 2, from.y, from.z + 2); // it walks off
            }
            ESGameTestHelpers.tick(entity);
        }
        assertAt(helper, "where the pig went", new Vector3d(from.x + 2, from.y, from.z + 2), entity);
        pig.discard();
        helper.succeed();
    }

    /** ⭐ Pushed out of the sphere; a body outside it is not touched. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRadialImpulsePushesWhatIsInsideItsRadius(GameTestHelper helper) {
        StudioEntity inside = spawnMover(helper, new BlockPos(1, 4, 1));
        StudioEntity outside = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 4, 5));
        MoverPrefabs.give(outside);
        ESGameTestHelpers.tick(inside);
        ESGameTestHelpers.tick(outside);
        // a centre one block west of the first body, three and more from the second
        double cx = inside.getX() - 1;
        double cy = inside.getY();
        double cz = inside.getZ();
        double insideX = inside.getX();
        double outsideX = outside.getX();
        inside.movement().queueLayeredMove(RadialImpulseMove.pushFrom(cx, cy, cz, 2f, 6f));
        outside.movement().queueLayeredMove(RadialImpulseMove.pushFrom(cx, cy, cz, 2f, 6f));
        ESGameTestHelpers.tick(inside);
        ESGameTestHelpers.tick(outside);

        assertEq(helper, "pushed east at its magnitude", 6f, inside.movement().state().velocity.x, 1e-3f);
        assertTrue(helper, "and moved: " + (inside.getX() - insideX), inside.getX() - insideX > 0.25);
        assertEq(
                helper, "the one outside was not pushed", 0f, outside.movement().state().velocity.x, 1e-6f);
        assertEq(helper, "nor moved", 0f, (float) (outside.getX() - outsideX), 1e-6f);
        helper.succeed();
    }

    /**
     * ⭐ Launched off the ground, into the air mode, at the launch speed. (That the mode is taken up
     * before the ground's mode runs is the unit test's to show: our walking mode leaves the ground by
     * itself under a launch this size.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLaunchPutsABodyInTheAir(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        for (int tick = 0; tick < 4; tick++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "standing to begin with", MovementModes.WALKING, mover.state().modeId);
        double y = entity.getY();
        mover.queueLayeredMove(LaunchMove.of(0f, 9f, 0f, MovementModes.FALLING));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "in the air mode", MovementModes.FALLING, mover.state().modeId);
        assertEq(helper, "at the launch speed", 9f, mover.state().velocity.y, 1e-3f);
        assertTrue(helper, "and off the ground: " + (entity.getY() - y), entity.getY() - y > 0.4);
        helper.succeed();
    }
}
