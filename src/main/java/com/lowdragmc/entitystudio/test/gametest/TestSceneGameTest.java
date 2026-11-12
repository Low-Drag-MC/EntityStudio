package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A test of ours starts with its whole scene ticking</b> ({@code GameTestInfoMixin}) — every chunk
 * {@link ESGameTestHelpers#SCENE_REACH} blocks round its structure, not only the one under it, which is all vanilla
 * waits for. A dozen blocks each way from one block always reaches into a chunk next to it.
 *
 * <p>⚠️ Alone in its batch. In a batch of fifty the grid puts other tests' structures six and seven blocks away, and
 * vanilla forces the chunks under those — most places in the grid would pass with the mixin gone. Every forced chunk
 * is let go between batches ({@code GameTestRunner}), so alone, only the mixin can have made these tick. What it
 * proves is the forcing; the wait (for chunks that take longer than the twenty ticks vanilla waits after its own) is
 * not something a test can bring about on purpose.
 */
@GameTestHolder(EntityStudio.MODID)
public final class TestSceneGameTest {

    private TestSceneGameTest() {}

    @GameTest(template = "empty", batch = "test_scene")
    @PrefixGameTestTemplate(false)
    public static void theWholeSceneTicksBeforeATestStarts(GameTestHelper helper) {
        int reach = ESGameTestHelpers.SCENE_REACH;
        for (int x = -reach; x <= reach; x += reach) {
            for (int z = -reach; z <= reach; z += reach) {
                BlockPos at = helper.absolutePos(new BlockPos(x, 0, z));
                helper.assertTrue(
                        helper.getLevel().isPositionEntityTicking(at),
                        "the chunk at (" + x + ", " + z + ") from the structure ticks entities");
            }
        }
        helper.succeed();
    }
}
