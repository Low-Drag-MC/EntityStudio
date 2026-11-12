package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.FloorCheckResult;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The floor a real body stands on, as its blackboard has it</b> — Unreal's
 * {@code TryGetFloorCheckHitResult}, on a mover walking on real blocks, jumping off them and landing
 * again.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoverBlackboardGameTest {

    private MoverBlackboardGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFloorIsFoundStoodOnLeftAndFoundAgain(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        CharacterMovementComponent movement = entity.movement();
        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(entity);
        }

        FloorCheckResult floor = new FloorCheckResult();
        assertTrue(
                helper,
                "standing, so the floor is known",
                movement.isGrounded() && movement.tryGetFloorCheckHitResult(floor));
        assertTrue(helper, "a walkable one, facing up", floor.walkableFloor && floor.normal.y > 0.99f);
        assertEq(helper, "where the body stands on it", entity.getY(), floor.y, 1e-6);

        // ⚠️ Walked on, not only landed on: the landing leaves a floor too, so a walk that never
        // wrote one would pass every check above. Walking keeps it under the body as it goes.
        double startZ = floor.z;
        for (int i = 0; i < 5; i++) {
            movement.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        movement.tryGetFloorCheckHitResult(floor);
        assertTrue(helper, "walked " + (entity.getZ() - startZ) + " along it", entity.getZ() - startZ > 0.2);
        assertEq(helper, "and the floor walked with it", entity.getZ(), floor.z, 1e-6);

        movement.setJumpHeld(true);
        ESGameTestHelpers.tick(entity);
        movement.setJumpHeld(false);
        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "in the air, so no floor: " + movement.modeId(), !movement.tryGetFloorCheckHitResult(floor));

        for (int i = 0; i < 30 && !movement.isGrounded(); i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(
                helper,
                "landed, and found it again",
                movement.isGrounded() && movement.tryGetFloorCheckHitResult(floor));
        helper.succeed();
    }
}
