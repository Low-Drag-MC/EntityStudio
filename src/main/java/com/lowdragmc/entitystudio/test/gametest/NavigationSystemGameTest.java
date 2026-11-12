package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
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
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Navigation data in a real level</b> (doc 50 G1): built on workers around an invoker, published, and
 * rebuilt after an edit — the whole pipeline the builder's JUnit tests cannot reach: the block table, the
 * chunk hook, the copies, the workers, the versions.
 *
 * <p>⚠️ Each test's invoker dies on its own by the time the test would time out, whatever happens to the
 * test: a test that fails half way must not leave an invoker building navigation data over its neighbours'
 * ground for the rest of the run.
 *
 * <p>⚠️ A timeout here is not much time. The test server runs its ticks as fast as it can — thousands a
 * second — while the building runs on the workers in real time: on a loaded machine 400 ticks went by in
 * under a tenth of a second with twenty builds still queued.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavigationSystemGameTest {

    /** Seconds of real time even when the ticks fly by; costs nothing when the building is quick. */
    private static final int BUILT_TIMEOUT = 12000;

    private NavigationSystemGameTest() {}

    private static void floor(GameTestHelper helper) {
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 29; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    private static NavInvoker invoke(GameTestHelper helper, NavigationSystem system) {
        return invoke(helper, system, 600);
    }

    /** An invoker at the area's middle that dies on its own {@code lifetime} ticks in. */
    private static NavInvoker invoke(GameTestHelper helper, NavigationSystem system, int lifetime) {
        ServerLevel level = helper.getLevel();
        Vec3 centre = Vec3.atCenterOf(helper.absolutePos(new BlockPos(16, 4, 16)));
        long deadline = level.getGameTime() + lifetime;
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

    /** The hazard over the cell whose feet are at {@code relative}, or 0. */
    private static int hazard(GameTestHelper helper, NavigationSystem system, BlockPos relative) {
        BlockPos at = helper.absolutePos(relative);
        NavSection section = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
        int found = section == null ? -1 : section.find(at.getX() & 15, at.getY() & 15, at.getZ() & 15);
        return found < 0 ? 0 : section.hazard(found);
    }

    private static long key(GameTestHelper helper, BlockPos relative) {
        BlockPos at = helper.absolutePos(relative);
        return NavSection.key(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
    }

    /** The relative coordinate in [{@code from}, {@code from} + 15] whose absolute one is {@code local} within its section. */
    private static int whereLocal(int origin, int from, int local) {
        for (int relative = from; relative < from + 16; relative++) {
            if (((origin + relative) & 15) == local) {
                return relative;
            }
        }
        throw new IllegalStateException();
    }

    /**
     * ⭐ <b>A course of the blocks users asked about, built and read back</b> — slab, moss carpet, fence,
     * stairs, door, ladder, water, magma — then a slab placed on the ground, and the cell under it seen to
     * rise. It waits for the whole of its invoker's range built, the most building any test here waits for,
     * and timed out so with 400 ticks under load.
     */
    @GameTest(template = "nav_area", batch = "navigation", timeoutTicks = BUILT_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void sectionsAreBuiltAroundAnInvokerAndFollowEdits(GameTestHelper helper) {
        floor(helper);
        helper.setBlock(new BlockPos(5, 2, 5), Blocks.OAK_SLAB);
        helper.setBlock(new BlockPos(7, 2, 5), Blocks.MOSS_CARPET);
        helper.setBlock(new BlockPos(9, 2, 5), Blocks.OAK_FENCE);
        helper.setBlock(new BlockPos(11, 2, 5), Blocks.OAK_STAIRS);
        helper.setBlock(
                new BlockPos(13, 2, 5),
                Blocks.OAK_DOOR
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.EAST)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(
                new BlockPos(13, 3, 5),
                Blocks.OAK_DOOR
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.EAST)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        for (int y = 2; y <= 5; y++) {
            helper.setBlock(new BlockPos(15, y, 6), Blocks.STONE);
            helper.setBlock(
                    new BlockPos(15, y, 5),
                    Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
        }
        for (int y = 2; y <= 3; y++) {
            helper.setBlock(new BlockPos(17, y, 5), Blocks.STONE);
            helper.setBlock(new BlockPos(19, y, 5), Blocks.STONE);
            helper.setBlock(new BlockPos(18, y, 4), Blocks.STONE);
            helper.setBlock(new BlockPos(18, y, 6), Blocks.STONE);
            helper.setBlock(new BlockPos(18, y, 5), Blocks.WATER);
        }
        helper.setBlock(new BlockPos(21, 1, 5), Blocks.MAGMA_BLOCK);
        // a ladder with an open trapdoor of its facing on top: the hatch
        for (int y = 2; y <= 4; y++) {
            helper.setBlock(new BlockPos(23, y, 6), Blocks.STONE);
            helper.setBlock(
                    new BlockPos(23, y, 5),
                    Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
        }
        helper.setBlock(
                new BlockPos(23, 5, 5),
                Blocks.OAK_TRAPDOOR
                        .defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, Direction.NORTH)
                        .setValue(TrapDoorBlock.OPEN, true));
        helper.setBlock(new BlockPos(25, 3, 5), Blocks.COBWEB);

        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system, BUILT_TIMEOUT);
        BlockPos placed = new BlockPos(5, 2, 9);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "still building: " + system.stats());
                    helper.assertTrue(
                            NavCell.floor(need(helper, system, new BlockPos(5, 2, 5), "slab")) == 8,
                            "standing on a bottom slab: 8/16");
                    helper.assertTrue(
                            NavCell.floor(need(helper, system, new BlockPos(7, 2, 5), "moss carpet")) == 1,
                            "standing on moss carpet: 1/16");
                    helper.assertTrue(
                            cell(helper, system, new BlockPos(9, 2, 5)) == 0L, "nobody stands inside a fence");
                    helper.assertTrue(
                            NavCell.floor(need(helper, system, new BlockPos(9, 3, 5), "fence top")) == 8,
                            "on top of a fence: half a block into the block above it");
                    helper.assertTrue(
                            NavCell.profile(need(helper, system, new BlockPos(11, 3, 5), "stairs")) != 0,
                            "standing on stairs carries their profile");
                    long door = need(helper, system, new BlockPos(13, 2, 5), "door");
                    helper.assertTrue(
                            NavCell.has(door, NavCell.DOOR)
                                    && NavCell.has(door, NavCell.BY_HAND)
                                    && NavCell.has(door, NavCell.AXIS_X),
                            "an oak door facing east, passed along x");
                    long rung = need(helper, system, new BlockPos(15, 3, 5), "ladder");
                    helper.assertTrue(
                            NavCell.has(rung, NavCell.CLIMB) && NavCell.has(rung, NavCell.NO_FLOOR),
                            "a rung with nothing under it is still a place, held on to");
                    helper.assertTrue(
                            NavCell.area(need(helper, system, new BlockPos(18, 2, 5), "water"))
                                    == NavAreas.WATER.index(),
                            "standing in water");
                    helper.assertTrue(
                            NavCell.has(need(helper, system, new BlockPos(18, 3, 5), "surface"), NavCell.SWIM),
                            "at the surface of water too deep to stand in");
                    helper.assertTrue(
                            NavCell.area(need(helper, system, new BlockPos(21, 2, 5), "magma"))
                                    == NavAreas.DAMAGE_FIRE.index(),
                            "on magma");
                    helper.assertTrue(
                            NavCell.area(need(helper, system, new BlockPos(22, 2, 5), "by magma"))
                                    == NavAreas.DANGER_FIRE.index(),
                            "next to it");
                    long hatch = need(helper, system, new BlockPos(23, 5, 5), "hatch");
                    helper.assertTrue(
                            NavCell.has(hatch, NavCell.CLIMB) && NavCell.has(hatch, NavCell.NO_FLOOR),
                            "an open trapdoor over a ladder of its facing is climbed through");
                    int web = hazard(helper, system, new BlockPos(25, 2, 5));
                    helper.assertTrue(
                            web != 0
                                    && NavCell.hazardArea(web) == NavAreas.COBWEB.index()
                                    && NavCell.hazardHeight(web) == 16,
                            "a cobweb at head height, kept for the search");
                    long plain = need(helper, system, new BlockPos(25, 2, 25), "plain ground");
                    helper.assertTrue(
                            NavCell.area(plain) == NavAreas.DEFAULT.index() && NavCell.floor(plain) == 0,
                            "ordinary ground");
                    helper.assertTrue(
                            NavCell.floor(need(helper, system, placed, "before the edit")) == 0,
                            "the ground before anything is put on it");
                })
                .thenExecute(() -> helper.setBlock(placed, Blocks.OAK_SLAB))
                .thenWaitUntil(() -> helper.assertTrue(
                        system.isSettled() && NavCell.floor(cell(helper, system, placed)) == 8,
                        "the slab placed on the ground lifts its cell to 8/16"))
                .thenExecute(() -> system.removeInvoker(invoker))
                .thenSucceed();
    }

    /**
     * <b>Sections pinned outlive the invoker they were built for</b>, for as long as they were pinned for (doc 50
     * §5.8: what a body going on through ground not built yet has seen is kept, or a dead end it turned back from looks
     * walkable again) — kept through range updates with no invoker near, built again when a block in them changes, and
     * dropped at the first range update after their time is up: pinned again for longer, kept longer (V6); pinned
     * again for less, the longer still holds (U8). Pinned by time, nothing is left behind whatever a failed step skips.
     * It waits for its own ground built, not for all navigation to settle: other tests' building — one that failed and
     * left its invokers to their deadline — is not its to wait for (seen: it timed out so, review U11).
     */
    @GameTest(template = "nav_area", batch = "navigation_pins", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void pinnedSectionsOutliveTheirInvokerUntilTheirTimeIsUp(GameTestHelper helper) {
        floor(helper);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system);
        Object owner = new Object();
        BlockPos ground = new BlockPos(16, 2, 16);
        long key = key(helper, ground);
        long[] version = new long[1];
        long[] until = new long[1];
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(ground));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.hasCompleteDataInRadius(at, 16), "building"))
                .thenExecute(() -> {
                    system.removeInvoker(invoker);
                    long now = helper.getLevel().getGameTime();
                    system.pinAround(owner, at, 16, now + 100);
                    helper.assertTrue(system.pinned(owner) > 0, "the sections round it kept");
                    // seen again later: kept longer — and seen again, kept for less: until the latest of them
                    system.pinAround(owner, at, 16, now + 140);
                    system.pinAround(owner, at, 16, now + 20);
                    until[0] = now + 140;
                })
                .thenIdle(45)
                .thenExecute(() -> {
                    NavSection kept = system.section(key);
                    helper.assertTrue(kept != null, "kept with no invoker near, two range updates on");
                    version[0] = kept.version();
                    helper.setBlock(ground, Blocks.OAK_SLAB);
                })
                .thenWaitUntil(() -> {
                    NavSection now = system.section(key);
                    helper.assertTrue(now != null && now.version() != version[0], "built again when it changed");
                })
                .thenWaitUntil(() -> helper.assertTrue(system.section(key) == null, "dropped once its time is up"))
                .thenExecute(() -> {
                    long late = helper.getLevel().getGameTime() - until[0];
                    helper.assertTrue(late >= 0, "not before: " + late);
                    // the range is looked at every second: dropped by the first look after
                    helper.assertTrue(late <= 21, "nor long after: " + late + " ticks");
                    helper.assertTrue(system.pinned(owner) == 0, "and nothing left pinned for it");
                })
                .thenSucceed();
    }

    /**
     * <b>Whether the ground round a place is all built</b> (after Unreal's {@code HasCompleteDataInRadius}, doc 50
     * §5.8): yes round the middle of what an invoker built, no where some of it was never built, and yes reaching
     * below the bottom of the world — nothing is built there, and nothing ever will be.
     */
    @GameTest(template = "nav_area", batch = "navigation_complete", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void groundRoundAPlaceIsCompleteOnlyWhenAllOfItIsBuilt(GameTestHelper helper) {
        floor(helper);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system);
        Vec3 middle = Vec3.atCenterOf(helper.absolutePos(new BlockPos(16, 2, 16)));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "building"))
                .thenExecute(() -> {
                    helper.assertTrue(system.hasCompleteDataInRadius(middle, 8), "round the middle of what was built");
                    helper.assertFalse(
                            system.hasCompleteDataInRadius(middle.add(400, 0, 0), 8), "where nothing was built");
                    helper.assertFalse(system.hasCompleteDataInRadius(middle, 80), "out past the built ground");
                    // in the GameTest server the template stands on the bottom of the world (from y −59): its lowest
                    // section built, nothing below it — placed higher, this one would not hold
                    Vec3 floor = new Vec3(middle.x, helper.getLevel().getMinBuildHeight(), middle.z);
                    helper.assertTrue(
                            system.hasCompleteDataInRadius(floor, 8),
                            "reaching below the world: nothing is" + " built there, and nothing waits to be");
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    /**
     * <b>A change that alters nothing navigation reads costs nothing</b>: a redstone wire's power is no
     * part of its info, so its section's version does not move — read in the same tick as the change, so
     * nothing else that happens to the level in between can make it look otherwise. A slab in the same
     * place does move it, which says the reading is not blind.
     */
    @GameTest(template = "nav_area", batch = "navigation_quiet", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aChangeNavigationCannotSeeCostsNothing(GameTestHelper helper) {
        floor(helper);
        BlockPos wire = new BlockPos(8, 2, 8);
        helper.setBlock(wire, Blocks.REDSTONE_WIRE);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system);
        long key = key(helper, wire);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "still building: " + system.stats());
                    helper.assertTrue(system.section(key) != null, "the wire's section is built");
                })
                .thenExecute(() -> {
                    long before = system.version(key);
                    helper.setBlock(
                            wire, Blocks.REDSTONE_WIRE.defaultBlockState().setValue(RedStoneWireBlock.POWER, 9));
                    helper.assertTrue(
                            system.version(key) == before,
                            "the wire's power changed and its section was marked to rebuild anyway");
                    helper.setBlock(wire, Blocks.OAK_SLAB);
                    helper.assertTrue(system.version(key) > before, "a slab in its place is a change");
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    /**
     * ⭐ <b>A change reaches the sections whose cells read it</b>, across section borders: magma on the last
     * column of one section makes the next section's cell beside it dangerous; a block on a section's top
     * layer is the floor of the section above; a ceiling on a section's bottom layer is the headroom of the
     * section below. Each is placed after everything has settled, and seen in the other section.
     */
    @GameTest(template = "nav_area", batch = "navigation_halo", timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void aChangeOnASectionsBorderRebuildsItsNeighbour(GameTestHelper helper) {
        floor(helper);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        // magma on the floor at the last column of a section; the cell beside it is in the next one
        int edgeX = whereLocal(origin.getX(), 4, 15);
        BlockPos magma = new BlockPos(edgeX, 1, 10);
        BlockPos beside = new BlockPos(edgeX + 1, 2, 10);
        // a lone block on the top layer of a section: what stands on it is in the section above
        int topY = whereLocal(origin.getY(), 4, 15);
        BlockPos pillar = new BlockPos(12, topY, 20);
        BlockPos onPillar = new BlockPos(12, topY + 1, 20);
        // a ceiling on the bottom layer of a section over a ledge two blocks under it in the section below
        int bottomY = whereLocal(origin.getY(), 5, 0);
        BlockPos ceiling = new BlockPos(20, bottomY, 20);
        BlockPos ledge = new BlockPos(20, bottomY - 3, 20);
        BlockPos underCeiling = new BlockPos(20, bottomY - 2, 20);
        helper.setBlock(ledge, Blocks.STONE);
        helper.setBlock(ceiling, Blocks.STONE);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "still building: " + system.stats());
                    helper.assertTrue(
                            key(helper, magma) != key(helper, beside), "the magma and its neighbour straddle a border");
                    helper.assertTrue(
                            NavCell.area(need(helper, system, beside, "beside")) == NavAreas.DEFAULT.index(),
                            "nothing near before");
                    helper.assertTrue(cell(helper, system, onPillar) == 0L, "nothing to stand on before");
                    helper.assertTrue(
                            NavCell.headroom(need(helper, system, underCeiling, "under the ceiling")) == 32,
                            "two blocks of room under the ceiling");
                })
                .thenExecute(() -> {
                    helper.setBlock(magma, Blocks.MAGMA_BLOCK);
                    helper.setBlock(pillar, Blocks.STONE);
                    helper.setBlock(ceiling, Blocks.AIR);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "still rebuilding: " + system.stats());
                    helper.assertTrue(
                            NavCell.area(need(helper, system, beside, "beside")) == NavAreas.DANGER_FIRE.index(),
                            "the magma across the border is near");
                    helper.assertTrue(
                            NavCell.floor(need(helper, system, onPillar, "on the pillar")) == 0,
                            "the pillar's top is the floor of the section above it");
                    helper.assertTrue(
                            NavCell.headroom(need(helper, system, underCeiling, "under the ceiling")) > 32,
                            "the ceiling in the section above is gone from the headroom below");
                })
                .thenExecute(() -> system.removeInvoker(invoker))
                .thenSucceed();
    }

    /**
     * <b>A chunk that stops being accessible takes its sections with it</b>, and they come back when it is
     * accessible again — what {@code ChunkMapNavMixin} reports as players come and go. Told by hand here: a
     * GameTest's chunks never leave.
     */
    @GameTest(template = "nav_area", batch = "navigation_chunks", timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void aChunkThatStopsBeingAccessibleTakesItsSectionsWithIt(GameTestHelper helper) {
        floor(helper);
        ServerLevel level = helper.getLevel();
        NavigationSystem system = NavigationSystem.of(level);
        NavInvoker invoker = invoke(helper, system);
        BlockPos ground = new BlockPos(16, 2, 16);
        BlockPos at = helper.absolutePos(ground);
        long key = key(helper, ground);
        long[] droppedAt = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "still building: " + system.stats());
                    need(helper, system, ground, "the ground");
                })
                .thenExecute(() -> {
                    NavigationSystem.chunkStatusChanged(level, at.getX() >> 4, at.getZ() >> 4, false);
                    helper.assertTrue(
                            !system.isTracked(key) && system.section(key) == null,
                            "an inaccessible chunk's sections are dropped at once");
                    droppedAt[0] = system.clock();
                    NavigationSystem.chunkStatusChanged(level, at.getX() >> 4, at.getZ() >> 4, false);
                    helper.assertTrue(system.clock() == droppedAt[0], "told twice, nothing happens twice");
                    NavigationSystem.chunkStatusChanged(level, at.getX() >> 4, at.getZ() >> 4, true);
                    helper.assertTrue(system.isTracked(key), "accessible again, it is wanted again at once");
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled(), "still rebuilding: " + system.stats());
                    helper.assertTrue(
                            system.section(key) != null && system.section(key).version() > droppedAt[0],
                            "built again, newer than anything before it");
                    need(helper, system, ground, "the ground again");
                })
                .thenExecute(() -> system.removeInvoker(invoker))
                .thenSucceed();
    }
}
