package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Navigation data in a real level</b> (doc 50 G1): built on workers around an invoker, published, and
 * rebuilt after an edit — the whole pipeline the builder's JUnit tests cannot reach: the block table, the
 * chunk hook, the copies, the workers, the versions.
 *
 * <p>⚠️ Each test's invoker dies on its own a few hundred ticks in, whatever happens to the test: a test
 * that fails half way must not leave an invoker building navigation data over its neighbours' ground for
 * the rest of the run.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavigationSystemGameTest {

    private NavigationSystemGameTest() {
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 29; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    private static NavInvoker invoke(GameTestHelper helper, NavigationSystem system) {
        ServerLevel level = helper.getLevel();
        Vec3 centre = Vec3.atCenterOf(helper.absolutePos(new BlockPos(16, 4, 16)));
        long deadline = level.getGameTime() + 600;
        NavInvoker invoker = NavInvoker.following(() -> centre, 40, 64, () -> level.getGameTime() < deadline);
        system.addInvoker(invoker);
        return invoker;
    }

    /** The cell whose feet are at {@code relative}, or 0. */
    private static long cell(GameTestHelper helper, NavigationSystem system, BlockPos relative) {
        BlockPos at = helper.absolutePos(relative);
        NavSection section = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
        if (section == null) {
            return 0L;
        }
        int found = section.find(at.getX() & 15, at.getY() & 15, at.getZ() & 15);
        return found < 0 ? 0L : section.cell(found);
    }

    private static long need(GameTestHelper helper, NavigationSystem system, BlockPos relative, String what) {
        long cell = cell(helper, system, relative);
        helper.assertTrue(cell != 0L, what + ": no cell at " + relative.toShortString());
        return cell;
    }

    /**
     * ⭐ <b>A course of the blocks users asked about, built and read back</b> — slab, moss carpet, fence,
     * stairs, door, ladder, water, magma — then a slab placed on the ground, and the cell under it seen to
     * rise.
     */
    @GameTest(template = "nav_area", batch = "navigation", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void sectionsAreBuiltAroundAnInvokerAndFollowEdits(GameTestHelper helper) {
        floor(helper);
        helper.setBlock(new BlockPos(5, 2, 5), Blocks.OAK_SLAB);
        helper.setBlock(new BlockPos(7, 2, 5), Blocks.MOSS_CARPET);
        helper.setBlock(new BlockPos(9, 2, 5), Blocks.OAK_FENCE);
        helper.setBlock(new BlockPos(11, 2, 5), Blocks.OAK_STAIRS);
        helper.setBlock(new BlockPos(13, 2, 5), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.EAST).setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(new BlockPos(13, 3, 5), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.EAST).setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        for (int y = 2; y <= 5; y++) {
            helper.setBlock(new BlockPos(15, y, 6), Blocks.STONE);
            helper.setBlock(new BlockPos(15, y, 5), Blocks.LADDER.defaultBlockState()
                    .setValue(LadderBlock.FACING, Direction.NORTH));
        }
        for (int y = 2; y <= 3; y++) {
            helper.setBlock(new BlockPos(17, y, 5), Blocks.STONE);
            helper.setBlock(new BlockPos(19, y, 5), Blocks.STONE);
            helper.setBlock(new BlockPos(18, y, 4), Blocks.STONE);
            helper.setBlock(new BlockPos(18, y, 6), Blocks.STONE);
            helper.setBlock(new BlockPos(18, y, 5), Blocks.WATER);
        }
        helper.setBlock(new BlockPos(21, 1, 5), Blocks.MAGMA_BLOCK);

        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system);
        BlockPos placed = new BlockPos(5, 2, 9);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "still building");
                    helper.assertTrue(NavCell.floor(need(helper, system, new BlockPos(5, 2, 5), "slab")) == 8,
                            "standing on a bottom slab: 8/16");
                    helper.assertTrue(NavCell.floor(need(helper, system, new BlockPos(7, 2, 5), "moss carpet")) == 1,
                            "standing on moss carpet: 1/16");
                    helper.assertTrue(cell(helper, system, new BlockPos(9, 2, 5)) == 0L, "nobody stands inside a fence");
                    helper.assertTrue(NavCell.floor(need(helper, system, new BlockPos(9, 3, 5), "fence top")) == 8,
                            "on top of a fence: half a block into the block above it");
                    helper.assertTrue(NavCell.profile(need(helper, system, new BlockPos(11, 3, 5), "stairs")) != 0,
                            "standing on stairs carries their profile");
                    long door = need(helper, system, new BlockPos(13, 2, 5), "door");
                    helper.assertTrue(NavCell.has(door, NavCell.DOOR) && NavCell.has(door, NavCell.BY_HAND)
                            && NavCell.has(door, NavCell.AXIS_X), "an oak door facing east, passed along x");
                    long rung = need(helper, system, new BlockPos(15, 3, 5), "ladder");
                    helper.assertTrue(NavCell.has(rung, NavCell.CLIMB) && NavCell.has(rung, NavCell.NO_FLOOR),
                            "a rung with nothing under it is still a place, held on to");
                    helper.assertTrue(NavCell.area(need(helper, system, new BlockPos(18, 2, 5), "water"))
                            == NavArea.WATER, "standing in water");
                    helper.assertTrue(NavCell.has(need(helper, system, new BlockPos(18, 3, 5), "surface"), NavCell.SWIM),
                            "at the surface of water too deep to stand in");
                    helper.assertTrue(NavCell.area(need(helper, system, new BlockPos(21, 2, 5), "magma"))
                            == NavArea.DAMAGE_FIRE, "on magma");
                    helper.assertTrue(NavCell.area(need(helper, system, new BlockPos(22, 2, 5), "by magma"))
                            == NavArea.DANGER_FIRE, "next to it");
                    long plain = need(helper, system, new BlockPos(25, 2, 25), "plain ground");
                    helper.assertTrue(NavCell.area(plain) == NavArea.DEFAULT && NavCell.floor(plain) == 0,
                            "ordinary ground");
                    helper.assertTrue(NavCell.floor(need(helper, system, placed, "before the edit")) == 0,
                            "the ground before anything is put on it");
                })
                .thenExecute(() -> helper.setBlock(placed, Blocks.OAK_SLAB))
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled()
                                && NavCell.floor(cell(helper, system, placed)) == 8,
                        "the slab placed on the ground lifts its cell to 8/16"))
                .thenExecute(() -> system.removeInvoker(invoker))
                .thenSucceed();
    }

    /**
     * <b>A change that alters nothing navigation reads costs nothing</b>: a redstone wire's power is no
     * part of its info, so its section is not rebuilt — the same published object before and after.
     */
    @GameTest(template = "nav_area", batch = "navigation_quiet", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aChangeNavigationCannotSeeCostsNothing(GameTestHelper helper) {
        floor(helper);
        BlockPos wire = new BlockPos(8, 2, 8);
        helper.setBlock(wire, Blocks.REDSTONE_WIRE);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system);
        BlockPos at = helper.absolutePos(wire);
        NavSection[] before = new NavSection[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "still building");
                    before[0] = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
                    helper.assertTrue(before[0] != null, "the wire's section is built");
                })
                .thenExecute(() -> helper.setBlock(wire, Blocks.REDSTONE_WIRE.defaultBlockState()
                        .setValue(RedStoneWireBlock.POWER, 9)))
                .thenIdle(10)
                .thenExecute(() -> {
                    NavSection after = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
                    helper.assertTrue(after == before[0], "the wire's power changed and its section was rebuilt anyway");
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }
}
