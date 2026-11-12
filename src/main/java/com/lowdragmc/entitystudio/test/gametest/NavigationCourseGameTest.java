package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavLocation;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BigDripleafBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.Tilt;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Every row of doc 50 §4.4, over vanilla's own blocks</b> — G2's exit. The search's JUnit tests stand on
 * block descriptions written by hand; these put the real blocks down, let the workers build their sections and
 * ask — so a hand-written description that is not what the block table makes of the block is caught here.
 *
 * <p>Each case is a lane: a bridge a block wide along x, from x = 2 to x = 29, high enough that stepping off it
 * is a fall no body takes, so the only way along it is over what is put on it. Lanes are three apart along z.
 * A body on a bridge stands at {@code DECK + 1}.
 *
 * <p>Where a path is found, the body is also tried along its level walks against the blocks' real collision
 * ({@link Course#fits}): what the search's straight lines promise is what a body there would meet.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavigationCourseGameTest {

    private static final String BATCH = "navigation_course";
    /** The bridges' blocks; a body on one stands at {@code DECK + 1}. */
    private static final int DECK = 8;

    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final NavQueryFilter FILTER = NavQueryFilter.defaults();

    private static final NavAgent WALKER = NavAgent.HUMANOID;
    /** Cannot jump: up a block only by a stair's front or a ladder. */
    private static final NavAgent NO_JUMP = WALKER.withReach(9, 0, 48);
    /** Opens nothing and passes no door. */
    private static final NavAgent NOBODY = WALKER.withCapabilities(0);
    /** Walks through open doors; opens none. */
    private static final NavAgent PASSER = WALKER.withCapabilities(NavCapabilities.PASS_DOORS);
    /** Opens doors, not gates. */
    private static final NavAgent DOORS_ONLY = WALKER.without(NavCapabilities.OPEN_GATES);

    private static final NavAgent NO_SWIM = WALKER.without(NavCapabilities.SWIM);
    private static final NavAgent NO_CLIMB = WALKER.without(NavCapabilities.CLIMB);
    /** Under a block of room. */
    private static final NavAgent SHORT = WALKER.withSize(0.8f, 0.9f);
    /** Two blocks wide: it stands over two columns square. */
    private static final NavAgent BIG = WALKER.withSize(1.4f, 1.9f);
    /** Ticks the walker takes to walk a block. */
    private static final double WALK_TICKS = 20.0 / WALKER.walkSpeed();

    private NavigationCourseGameTest() {}

    /**
     * ⭐ <b>Floors, steps, jumps, drops, fences and a stair's back</b>: how high each floor is, what is walked,
     * what is jumped, what is fallen, and what is not passed at all.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void groundIsWhatItsBlocksSay(GameTestHelper helper) {
        // 2: floors lower and higher than a full block, each walked onto
        bridge(helper, 2, 2, 29);
        put(helper, 6, DECK + 1, 2, Blocks.MOSS_CARPET.defaultBlockState());
        put(helper, 8, DECK + 1, 2, Blocks.WHITE_CARPET.defaultBlockState());
        put(helper, 10, DECK + 1, 2, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 4));
        put(helper, 12, DECK, 2, Blocks.SOUL_SAND.defaultBlockState());
        put(helper, 14, DECK, 2, Blocks.DIRT_PATH.defaultBlockState());
        put(helper, 16, DECK, 2, Blocks.CHEST.defaultBlockState());
        put(helper, 18, DECK, 2, Blocks.STONE_SLAB.defaultBlockState());
        put(helper, 20, DECK, 2, Blocks.HONEY_BLOCK.defaultBlockState());
        put(helper, 22, DECK, 2, Blocks.MUD.defaultBlockState());
        // 5: up a block by a slab first — walked
        bridge(helper, 5, 2, 29);
        put(helper, 10, DECK + 1, 5, Blocks.STONE_SLAB.defaultBlockState());
        fill(helper, 11, DECK + 1, 5, 29, DECK + 1, 5, STONE);
        // 8: up a block at once — jumped
        bridge(helper, 8, 2, 29);
        fill(helper, 11, DECK + 1, 8, 29, DECK + 1, 8, STONE);
        // 11, 14: a fence and a wall, a block and a half high
        bridge(helper, 11, 2, 29);
        put(helper, 14, DECK + 1, 11, Blocks.OAK_FENCE.defaultBlockState());
        bridge(helper, 14, 2, 29);
        put(helper, 14, DECK + 1, 14, Blocks.COBBLESTONE_WALL.defaultBlockState());
        // 17: a stair met at its back, a full block
        bridge(helper, 17, 2, 29);
        put(
                helper,
                12,
                DECK + 1,
                17,
                Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST));
        fill(helper, 13, DECK + 1, 17, 29, DECK + 1, 17, STONE);
        // 20, 23: down three blocks, and down four
        fill(helper, 2, DECK + 3, 20, 10, DECK + 3, 20, STONE);
        bridge(helper, 20, 11, 29);
        fill(helper, 2, DECK + 4, 23, 10, DECK + 4, 23, STONE);
        bridge(helper, 23, 11, 29);
        // 26: a ceiling a block over the floor
        bridge(helper, 26, 2, 29);
        fill(helper, 12, DECK + 2, 26, 14, DECK + 2, 26, STONE);
        // 29: a block up, with a ceiling two blocks over where the jump would start
        bridge(helper, 29, 2, 29);
        fill(helper, 11, DECK + 1, 29, 29, DECK + 1, 29, STONE);
        fill(helper, 2, DECK + 3, 29, 10, DECK + 3, 29, STONE);
        // 31: a stair met at its front — the half step first
        bridge(helper, 31, 2, 29);
        put(
                helper,
                12,
                DECK + 1,
                31,
                Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST));
        fill(helper, 13, DECK + 1, 31, 29, DECK + 1, 31, STONE);

        Course course = new Course(helper, 380);
        helper.startSequence()
                .thenWaitUntil(course::settled)
                .thenExecute(() -> {
                    NavPathfinder.Result floors = course.along(WALKER, FILTER, 2, DECK + 1, DECK + 1);
                    course.expect(floors, NavPathfinder.Status.SUCCESS, "over carpets, snow, soul sand and the rest");
                    course.moves(floors, NavPath.JUMP, 0, "none of them is jumped onto");
                    course.moves(floors, NavPath.DROP, 0, "or fallen off");
                    course.fits(WALKER, floors, "over the floors");
                    course.noPointsBetween(floors, 3, 11, "the carpets and the snow are crossed in one straight line");
                    course.standsAt(6, 2, DECK + 1 + 1 / 16.0, "on moss carpet");
                    course.standsAt(8, 2, DECK + 1 + 1 / 16.0, "on carpet");
                    course.standsAt(10, 2, DECK + 1 + 6 / 16.0, "on four layers of snow");
                    course.standsAt(12, 2, DECK + 14 / 16.0, "on soul sand");
                    course.standsAt(14, 2, DECK + 15 / 16.0, "on a dirt path");
                    course.standsAt(16, 2, DECK + 14 / 16.0, "on a chest");
                    course.standsAt(18, 2, DECK + 0.5, "on a slab");
                    course.standsAt(20, 2, DECK + 15 / 16.0, "on honey");
                    course.standsAt(22, 2, DECK + 14 / 16.0, "on mud");

                    NavPathfinder.Result bySlab = course.along(WALKER, FILTER, 5, DECK + 1, DECK + 2);
                    course.expect(bySlab, NavPathfinder.Status.SUCCESS, "up a block by a slab");
                    course.moves(bySlab, NavPath.JUMP, 0, "walked, half a block at a time");
                    course.expect(
                            course.along(NO_JUMP, FILTER, 5, DECK + 1, DECK + 2),
                            NavPathfinder.Status.SUCCESS,
                            "so a body that cannot jump goes up it too");

                    NavPathfinder.Result block = course.along(WALKER, FILTER, 8, DECK + 1, DECK + 2);
                    course.expect(block, NavPathfinder.Status.SUCCESS, "up a whole block");
                    course.moves(block, NavPath.JUMP, 1, "jumped");
                    course.expect(
                            course.along(NO_JUMP, FILTER, 8, DECK + 1, DECK + 2),
                            NavPathfinder.Status.PARTIAL,
                            "not by a body that cannot jump");

                    course.expect(
                            course.along(WALKER, FILTER, 11, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "a fence's column is higher than a jump (a body could sidle past the post with a foot over "
                                    + "the edge; the search goes by whole columns)");
                    course.expect(
                            course.along(WALKER, FILTER, 14, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "and so is a wall's");

                    NavPathfinder.Result back = course.along(WALKER, FILTER, 17, DECK + 1, DECK + 2);
                    course.expect(back, NavPathfinder.Status.SUCCESS, "onto a stair from its back");
                    course.moves(back, NavPath.JUMP, 1, "jumped — its back is a full block");
                    course.expect(
                            course.along(NO_JUMP, FILTER, 17, DECK + 1, DECK + 2),
                            NavPathfinder.Status.PARTIAL,
                            "so not by a body that cannot jump");

                    NavPathfinder.Result three = course.along(WALKER, FILTER, 20, DECK + 4, DECK + 1);
                    course.expect(three, NavPathfinder.Status.SUCCESS, "down three blocks");
                    course.moves(three, NavPath.DROP, 1, "fallen, once");
                    course.expect(
                            course.along(WALKER, FILTER, 23, DECK + 5, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "four is further than the walker falls");

                    course.expect(
                            course.along(WALKER, FILTER, 26, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "a block of room is too low for the walker");
                    NavPathfinder.Result under = course.along(SHORT, FILTER, 26, DECK + 1, DECK + 1);
                    course.expect(under, NavPathfinder.Status.SUCCESS, "not for a body shorter than a block");
                    course.fits(SHORT, under, "under the ceiling");

                    course.expect(
                            course.along(WALKER, FILTER, 29, DECK + 1, DECK + 2),
                            NavPathfinder.Status.PARTIAL,
                            "no jump with its head two blocks under a ceiling");

                    NavPathfinder.Result front = course.along(NO_JUMP, FILTER, 31, DECK + 1, DECK + 2);
                    course.expect(
                            front,
                            NavPathfinder.Status.SUCCESS,
                            "up a stair from its front, by a body that cannot jump");
                    course.moves(front, NavPath.JUMP, 0, "walked, half a block at a time");
                    course.fits(NO_JUMP, front, "up the stair");
                    course.close();
                })
                .thenSucceed();
    }

    /**
     * ⭐ <b>Doors and gates by what a body can do, as vanilla asks it; what is stood on over a gap, by its
     * state</b> — trapdoors shut and open, lily pads, a big dripleaf.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void doorsAndWhatIsStoodOnOverAGap(GameTestHelper helper) {
        // 2, 5: an oak door shut, and open
        bridge(helper, 2, 2, 29);
        door(helper, Blocks.OAK_DOOR, new BlockPos(14, DECK + 1, 2), false);
        bridge(helper, 5, 2, 29);
        door(helper, Blocks.OAK_DOOR, new BlockPos(14, DECK + 1, 5), true);
        // 8, 11: a gate shut, and open
        bridge(helper, 8, 2, 29);
        put(
                helper,
                14,
                DECK + 1,
                8,
                Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.EAST));
        bridge(helper, 11, 2, 29);
        put(
                helper,
                14,
                DECK + 1,
                11,
                Blocks.OAK_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.EAST)
                        .setValue(FenceGateBlock.OPEN, true));
        // 14: an iron door
        bridge(helper, 14, 2, 29);
        door(helper, Blocks.IRON_DOOR, new BlockPos(14, DECK + 1, 14), false);
        // 17, 20: three blocks of the bridge trapdoors at its top, shut — and open
        bridge(helper, 17, 2, 29);
        bridge(helper, 20, 2, 29);
        BlockState trapdoor = Blocks.OAK_TRAPDOOR
                .defaultBlockState()
                .setValue(TrapDoorBlock.HALF, Half.TOP)
                .setValue(TrapDoorBlock.FACING, Direction.NORTH);
        fill(helper, 12, DECK, 17, 14, DECK, 17, trapdoor);
        fill(helper, 12, DECK, 20, 14, DECK, 20, trapdoor.setValue(TrapDoorBlock.OPEN, true));
        // 23, 26: a block lower, a pool across the bridge — lily pads on one, none on the other
        pool(helper, 23);
        fill(helper, 12, DECK, 23, 14, DECK, 23, Blocks.LILY_PAD.defaultBlockState());
        pool(helper, 26);
        // 29: a big dripleaf's leaves bridging the gap, put last: nothing under them, and they only check that
        // when what is under them changes
        bridge(helper, 29, 2, 11);
        bridge(helper, 29, 15, 29);
        fill(
                helper,
                12,
                DECK,
                29,
                14,
                DECK,
                29,
                Blocks.BIG_DRIPLEAF
                        .defaultBlockState()
                        .setValue(BigDripleafBlock.FACING, Direction.EAST)
                        .setValue(BlockStateProperties.TILT, Tilt.NONE));

        Course course = new Course(helper, 380);
        helper.startSequence()
                .thenWaitUntil(course::settled)
                .thenExecute(() -> {
                    NavPathfinder.Result shut = course.along(WALKER, FILTER, 2, DECK + 1, DECK + 1);
                    course.expect(shut, NavPathfinder.Status.SUCCESS, "through a shut oak door");
                    course.moves(shut, NavPath.DOOR, 1, "opened");
                    course.expect(
                            course.along(PASSER, FILTER, 2, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "not by a body that passes doors but opens none");
                    // not `fits`: the doorway is 13/16 wide and lies 3/32 off the column's centre, on the side away
                    // from the open panel — lining a 0.8-wide body up with it is the follower's (§5.5)
                    NavPathfinder.Result open = course.along(PASSER, FILTER, 5, DECK + 1, DECK + 1);
                    course.expect(open, NavPathfinder.Status.SUCCESS, "it walks through one that is open");
                    course.moves(open, NavPath.DOOR, 0, "with nothing to open");
                    course.expect(
                            course.along(NOBODY, FILTER, 5, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "a body that passes no doors does not, open or not");

                    NavPathfinder.Result gate = course.along(WALKER, FILTER, 8, DECK + 1, DECK + 1);
                    course.expect(gate, NavPathfinder.Status.SUCCESS, "through a shut gate");
                    course.moves(gate, NavPath.DOOR, 1, "opened");
                    course.expect(
                            course.along(DOORS_ONLY, FILTER, 8, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "not by a body that opens doors but not gates");
                    NavPathfinder.Result openGate = course.along(NOBODY, FILTER, 11, DECK + 1, DECK + 1);
                    course.expect(openGate, NavPathfinder.Status.SUCCESS, "an open gate has nothing to collide with");
                    course.moves(openGate, NavPath.DOOR, 0, "nothing opened");
                    course.fits(NOBODY, openGate, "through the open gate");
                    course.expect(
                            course.along(WALKER, FILTER, 14, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "an iron door opens for nobody's hand");

                    NavPathfinder.Result trapdoors = course.along(WALKER, FILTER, 17, DECK + 1, DECK + 1);
                    course.expect(trapdoors, NavPathfinder.Status.SUCCESS, "over shut trapdoors");
                    course.moves(trapdoors, NavPath.JUMP, 0, "level with the bridge: walked");
                    course.moves(trapdoors, NavPath.DROP, 0, "never fallen through");
                    course.fits(WALKER, trapdoors, "over the trapdoors");
                    course.expect(
                            course.along(WALKER, FILTER, 20, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "open ones hang down: our rule takes an open trapdoor for a panel, not a floor (vanilla's "
                                    + "pathfinder walks on them; a wide body could even balance on a panel's edge)");

                    NavPathfinder.Result pads = course.along(NO_SWIM, FILTER, 23, DECK, DECK);
                    course.expect(pads, NavPathfinder.Status.SUCCESS, "over lily pads, by a body that cannot swim");
                    course.moves(pads, NavPath.SWIM, 0, "walked on, not swum beside");
                    course.moves(pads, NavPath.DROP, 0, "not fallen off");
                    course.fits(NO_SWIM, pads, "over the lily pads");
                    course.expect(
                            course.along(NO_SWIM, FILTER, 26, DECK, DECK),
                            NavPathfinder.Status.PARTIAL,
                            "without them the water is in its way");
                    NavPathfinder.Result swum = course.along(WALKER, FILTER, 26, DECK, DECK);
                    course.expect(
                            swum,
                            NavPathfinder.Status.SUCCESS,
                            "a swimmer swims it and climbs out onto the bank a block above the water (doc 50 §4.10 ②)");
                    course.moves(swum, NavPath.SWIM, -1, "swum");

                    NavPathfinder.Result leaves = course.along(WALKER, FILTER, 29, DECK + 1, DECK + 1);
                    course.expect(leaves, NavPathfinder.Status.SUCCESS, "over a big dripleaf's flat leaves");
                    course.moves(leaves, NavPath.DROP, 0, "stood on, not fallen through");
                    course.close();
                })
                .thenSucceed();
    }

    /**
     * ⭐ <b>Ladders, vines and scaffolding both ways; water shallow and deep; what burns, slows and hurts</b>.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void climbingWaterAndWhatHurts(GameTestHelper helper) {
        // 2, 5, 8: a ladder, vines and scaffolding up four blocks to a floor at the top
        climb(helper, 2, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        climb(helper, 5, Blocks.VINE.defaultBlockState().setValue(VineBlock.EAST, true));
        climb(helper, 8, Blocks.SCAFFOLDING.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, 0));
        // 11: water in slabs along the bridge, walled in at its sides
        bridge(helper, 11, 2, 29);
        fill(
                helper,
                11,
                DECK,
                11,
                15,
                DECK,
                11,
                Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true));
        fill(helper, 11, DECK, 10, 15, DECK + 2, 10, STONE);
        fill(helper, 11, DECK, 12, 15, DECK + 2, 12, STONE);
        // 14: two blocks of water across the bridge
        bridge(helper, 14, 2, 11);
        bridge(helper, 14, 15, 29);
        fill(helper, 12, DECK - 2, 14, 14, DECK - 2, 14, STONE);
        put(helper, 11, DECK - 1, 14, STONE);
        put(helper, 15, DECK - 1, 14, STONE);
        fill(helper, 12, DECK - 1, 13, 14, DECK + 2, 13, STONE);
        fill(helper, 12, DECK - 1, 15, 14, DECK + 2, 15, STONE);
        fill(helper, 12, DECK - 1, 14, 14, DECK, 14, Blocks.WATER.defaultBlockState());
        // 17: lava across it, a block deep
        bridge(helper, 17, 2, 11);
        bridge(helper, 17, 15, 29);
        fill(helper, 12, DECK - 1, 17, 14, DECK - 1, 17, STONE);
        fill(helper, 12, DECK, 16, 14, DECK + 2, 16, STONE);
        fill(helper, 12, DECK, 18, 14, DECK + 2, 18, STONE);
        fill(helper, 12, DECK, 17, 14, DECK, 17, Blocks.LAVA.defaultBlockState());
        // 20: a cobweb on the bridge where it is two wide
        bridge(helper, 20, 2, 29);
        bridge(helper, 21, 10, 18);
        put(helper, 14, DECK + 1, 20, Blocks.COBWEB.defaultBlockState());
        // 24: a cactus beside the bridge where it is two wide — on the other side, away from 20's second row
        bridge(helper, 24, 2, 29);
        bridge(helper, 25, 10, 18);
        put(helper, 14, DECK - 1, 23, STONE);
        put(helper, 14, DECK, 23, Blocks.SAND.defaultBlockState());
        put(helper, 14, DECK + 1, 23, Blocks.CACTUS.defaultBlockState());
        // 28: a sweet berry bush on the bridge
        bridge(helper, 28, 2, 29);
        put(helper, 14, DECK, 28, Blocks.GRASS_BLOCK.defaultBlockState());
        put(
                helper,
                14,
                DECK + 1,
                28,
                Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3));
        // 31: powder snow in the bridge, over stone a block down
        bridge(helper, 31, 2, 29);
        put(helper, 14, DECK - 1, 31, STONE);
        put(helper, 14, DECK, 31, Blocks.POWDER_SNOW.defaultBlockState());

        Course course = new Course(helper, 380);
        helper.startSequence()
                .thenWaitUntil(course::settled)
                .thenExecute(() -> {
                    String[] climbs = {"a ladder", "vines", "scaffolding"};
                    for (int i = 0; i < climbs.length; i++) {
                        int z = 2 + 3 * i;
                        NavPathfinder.Result up = course.along(WALKER, FILTER, z, DECK + 1, DECK + 5);
                        course.expect(up, NavPathfinder.Status.SUCCESS, "up " + climbs[i]);
                        course.moves(up, NavPath.CLIMB, -1, "climbed");
                        course.expect(
                                course.along(NO_JUMP, FILTER, z, DECK + 1, DECK + 5),
                                NavPathfinder.Status.SUCCESS,
                                "up " + climbs[i] + " by a body that cannot jump");
                        course.expect(
                                course.along(NO_CLIMB, FILTER, z, DECK + 1, DECK + 5),
                                NavPathfinder.Status.PARTIAL,
                                "not up " + climbs[i] + " by a body that does not climb");
                        NavPathfinder.Result down = course.find(
                                WALKER, FILTER, course.at(29.5, DECK + 5, z + 0.5), course.at(2.5, DECK + 1, z + 0.5));
                        course.expect(
                                down, NavPathfinder.Status.SUCCESS, "down " + climbs[i] + ", further than a fall");
                        course.moves(down, NavPath.CLIMB, -1, "climbed down");
                    }

                    NavPathfinder.Result shallow = course.along(WALKER, FILTER, 11, DECK + 1, DECK + 1);
                    course.expect(shallow, NavPathfinder.Status.SUCCESS, "through water in slabs");
                    course.moves(shallow, NavPath.SWIM, 0, "too shallow to swim: waded");
                    course.moves(shallow, NavPath.JUMP, 0, "and walked, not jumped");
                    course.fits(WALKER, shallow, "through the shallow water");
                    course.standsAt(13, 11, DECK + 0.5, "on a slab under water");
                    NavQueryFilter dry = FILTER.toBuilder()
                            .cost(NavAreas.WATER, 1f)
                            .cost(NavAreas.WATER_BORDER, 1f)
                            .build();
                    NavPathfinder.Result free = course.along(WALKER, dry, 11, DECK + 1, DECK + 1);
                    course.expect(free, NavPathfinder.Status.SUCCESS, "and with water costing nothing extra");
                    helper.assertTrue(
                            shallow.path().cost() > free.path().cost() + 4 * 8 * WALK_TICKS,
                            "the water's cost is paid: " + shallow.path().cost() + " against "
                                    + free.path().cost());

                    course.expect(
                            course.along(NO_SWIM, FILTER, 14, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "deep water is in the way of a body that cannot swim");
                    NavPathfinder.Result deep = course.along(WALKER, FILTER, 14, DECK + 1, DECK + 1);
                    course.expect(
                            deep,
                            NavPathfinder.Status.SUCCESS,
                            "a swimmer swims it and climbs out onto the bank (doc 50 §4.10 ②)");
                    course.moves(deep, NavPath.SWIM, -1, "swum");

                    course.expect(
                            course.along(WALKER, FILTER, 17, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "lava is never crossed");
                    NavQueryFilter fireproof =
                            FILTER.toBuilder().cost(NavAreas.LAVA, 1f).build();
                    course.expect(
                            course.along(WALKER, fireproof, 17, DECK + 1, DECK + 1),
                            NavPathfinder.Status.SUCCESS,
                            "unless the filter allows it: it is the filter that keeps out of it");

                    NavPathfinder.Result web = course.along(WALKER, FILTER, 20, DECK + 1, DECK + 1);
                    course.expect(web, NavPathfinder.Status.SUCCESS, "past a cobweb");
                    course.keepsOutOf(WALKER, web, new AABB(14, DECK + 1, 20, 15, DECK + 2, 21), "around the cobweb");
                    course.fits(WALKER, web, "around the cobweb");

                    NavPathfinder.Result cactus = course.along(WALKER, FILTER, 24, DECK + 1, DECK + 1);
                    course.expect(cactus, NavPathfinder.Status.SUCCESS, "past a cactus");
                    course.keepsOutOf(
                            WALKER,
                            cactus,
                            new AABB(13, DECK + 1, 24, 16, DECK + 3, 25),
                            "not through the three blocks next to the cactus");
                    course.fits(WALKER, cactus, "around the cactus");

                    course.expect(
                            course.along(WALKER, FILTER, 28, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "a sweet berry bush hurts: never walked through");
                    NavQueryFilter thick =
                            FILTER.toBuilder().cost(NavAreas.DAMAGE_OTHER, 1f).build();
                    course.expect(
                            course.along(WALKER, thick, 28, DECK + 1, DECK + 1),
                            NavPathfinder.Status.SUCCESS,
                            "unless the filter allows it: there is ground there, it is the filter that keeps out");
                    course.expect(
                            course.along(WALKER, FILTER, 31, DECK + 1, DECK + 1),
                            NavPathfinder.Status.PARTIAL,
                            "powder snow is never walked into");
                    NavQueryFilter boots =
                            FILTER.toBuilder().cost(NavAreas.POWDER_SNOW, 1f).build();
                    course.expect(
                            course.along(WALKER, boots, 31, DECK + 1, DECK + 1),
                            NavPathfinder.Status.SUCCESS,
                            "unless the filter allows it");
                    course.close();
                })
                .thenSucceed();
    }

    /**
     * ⭐ <b>Corners and gaps, by the body's width; and a goal nobody has built</b>. A wall across open ground
     * whose two halves only meet at a corner, then opened a block and two blocks wide.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void cornersGapsAndWhatIsNotKnown(GameTestHelper helper) {
        fill(helper, 2, DECK, 2, 29, DECK, 29, STONE);
        fill(helper, 2, DECK + 1, 15, 14, DECK + 3, 15, STONE);
        fill(helper, 15, DECK + 1, 16, 29, DECK + 3, 16, STONE);

        Course course = new Course(helper, 580);
        Vec3 north = course.at(8.5, DECK + 1, 8.5);
        Vec3 south = course.at(22.5, DECK + 1, 22.5);
        // a body two wide is given by its centre: the corner its four columns share
        Vec3 bigNorth = course.at(8, DECK + 1, 8);
        Vec3 bigSouth = course.at(22, DECK + 1, 22);
        helper.startSequence()
                .thenWaitUntil(course::settled)
                .thenExecute(() -> course.expect(
                        course.find(WALKER, FILTER, north, south),
                        NavPathfinder.Status.PARTIAL,
                        "two walls meeting at a corner leave nothing to pass between"))
                // each change its own step: GameTest goes on after a failed step, and a change skipped with it would
                // make every later step fail for the wrong reason, the last of them the one reported
                .thenExecute(() -> fill(helper, 15, DECK + 1, 16, 15, DECK + 3, 16, AIR))
                .thenWaitUntil(course::settled)
                .thenExecute(() -> {
                    NavPathfinder.Result through = course.find(WALKER, FILTER, north, south);
                    course.expect(through, NavPathfinder.Status.SUCCESS, "through a gap a block wide");
                    course.fits(WALKER, through, "through the gap");
                    course.expect(
                            course.find(BIG, FILTER, bigNorth, bigSouth),
                            NavPathfinder.Status.PARTIAL,
                            "not for a body two blocks wide");
                })
                .thenExecute(() -> fill(helper, 16, DECK + 1, 16, 16, DECK + 3, 16, AIR))
                .thenWaitUntil(course::settled)
                .thenExecute(() -> {
                    NavPathfinder.Result wide = course.find(BIG, FILTER, bigNorth, bigSouth);
                    course.expect(wide, NavPathfinder.Status.SUCCESS, "it fits through two");
                    course.fits(BIG, wide, "the wide body through the wide gap");

                    // a goal in a section nobody built is not one known to have no ground: headed for as far as is
                    // known (doc 50 §5.8) — not Unreal's refusal, NO_END. (Whether the way goes on into what is not
                    // built is the maze tests' to say: the course's invoker builds 54 blocks round the deck, so no
                    // column next to it is in a section not built — review T9.)
                    Vec3 far = course.at(408.5, DECK + 1, 8.5);
                    NavPathfinder.Result toward = course.find(WALKER, FILTER, north, far);
                    course.expect(
                            toward, NavPathfinder.Status.PARTIAL, "a goal in a section nobody built is headed for");
                    helper.assertTrue(toward.metUnknown(), "and says its ground is not known");
                    course.close();
                })
                .thenSucceed();
    }

    // ---- building ----

    private static void put(GameTestHelper helper, int x, int y, int z, BlockState state) {
        helper.setBlock(new BlockPos(x, y, z), state);
    }

    private static void fill(GameTestHelper helper, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    put(helper, x, y, z, state);
                }
            }
        }
    }

    /** The bridge of lane {@code z}, from {@code x0} to {@code x1}. */
    private static void bridge(GameTestHelper helper, int z, int x0, int x1) {
        fill(helper, x0, DECK, z, x1, DECK, z, STONE);
    }

    private static void door(GameTestHelper helper, Block door, BlockPos lower, boolean open) {
        BlockState state = door.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.EAST)
                .setValue(DoorBlock.OPEN, open);
        helper.setBlock(lower, state.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(lower.above(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    /**
     * Lane {@code z} a block lower than the rest, with water a block deep across x = 12 … 14, walled in at its
     * sides by walls too high to step or jump onto — so the only way along is across the water.
     */
    private static void pool(GameTestHelper helper, int z) {
        fill(helper, 2, DECK - 1, z, 11, DECK - 1, z, STONE);
        fill(helper, 15, DECK - 1, z, 29, DECK - 1, z, STONE);
        fill(helper, 12, DECK - 2, z, 14, DECK - 2, z, STONE);
        fill(helper, 12, DECK - 1, z - 1, 14, DECK + 1, z - 1, STONE);
        fill(helper, 12, DECK - 1, z + 1, 14, DECK + 1, z + 1, STONE);
        fill(helper, 12, DECK - 1, z, 14, DECK - 1, z, Blocks.WATER.defaultBlockState());
    }

    /**
     * Lane {@code z} rising four blocks at x = 13: the bridge to x = 12, a wall at x = 13 and a floor on it to
     * x = 29; {@code climbable} up the wall's face at x = 12, from the bridge to the floor's height.
     */
    private static void climb(GameTestHelper helper, int z, BlockState climbable) {
        bridge(helper, z, 2, 12);
        fill(helper, 13, DECK + 1, z, 13, DECK + 3, z, STONE);
        fill(helper, 13, DECK + 4, z, 29, DECK + 4, z, STONE);
        fill(helper, 12, DECK + 1, z, 12, DECK + 4, z, climbable);
    }

    // ---- asking ----

    /** One course: its level's navigation, kept building around it while the test runs. */
    private static final class Course {
        private final GameTestHelper helper;
        private final NavigationSystem system;
        private final NavInvoker invoker;
        private final BlockPos origin;

        Course(GameTestHelper helper, int lifetime) {
            this.helper = helper;
            ServerLevel level = helper.getLevel();
            system = NavigationSystem.of(level);
            origin = helper.absolutePos(BlockPos.ZERO);
            Vec3 centre = at(16, DECK, 16);
            long deadline = level.getGameTime() + lifetime;
            invoker = NavInvoker.following(() -> centre, 40, 64, () -> level.getGameTime() < deadline);
            system.addInvoker(invoker);
        }

        Vec3 at(double x, double y, double z) {
            return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
        }

        void settled() {
            helper.assertTrue(system.isSettled(), "still building: " + system.stats());
        }

        void close() {
            system.removeInvoker(invoker);
        }

        NavPathfinder.Result find(NavAgent agent, NavQueryFilter filter, Vec3 from, Vec3 to) {
            return system.findPathSync(NavPathQuery.of(agent, from.x, from.y, from.z, to.x, to.y, to.z)
                    .withFilter(filter));
        }

        /** Along lane {@code z} from its start to its end, standing at {@code fromY} there and {@code toY} here. */
        NavPathfinder.Result along(NavAgent agent, NavQueryFilter filter, int z, double fromY, double toY) {
            return find(agent, filter, at(2.5, fromY, z + 0.5), at(29.5, toY, z + 0.5));
        }

        void expect(NavPathfinder.Result result, NavPathfinder.Status status, String what) {
            helper.assertTrue(
                    result.status() == status,
                    what + " — expected " + status + ", got " + result.status() + " " + describe(result.path()));
        }

        /** Exactly {@code count} moves of {@code kind} — or at least one when {@code count} is −1. */
        void moves(NavPathfinder.Result result, byte kind, int count, String what) {
            int has = result.path() == null ? 0 : result.path().count(kind);
            helper.assertTrue(
                    count < 0 ? has > 0 : has == count,
                    what + " — " + NavPath.kindName(kind) + " × " + has + " " + describe(result.path()));
        }

        /** Projecting a point just over column ({@code x}, {@code z}) puts it at {@code standY}. */
        void standsAt(int x, int z, double standY, String what) {
            NavLocation location = system.projectPoint(WALKER, FILTER, at(x + 0.5, standY + 0.25, z + 0.5), 0.4, 1);
            helper.assertTrue(
                    location != null && Math.abs(location.y() - origin.getY() - standY) < 1.0E-6,
                    what + ": stands at " + standY + ", projected to "
                            + (location == null ? "nothing" : String.valueOf(location.y() - origin.getY())));
        }

        /**
         * Along every walk of the path, sampled every eighth of a block, the body has something real to stand on
         * and meets nothing: it stands on the highest collision under its square within a step of where it stood a
         * sample before, and a box its size on that touches no block — the blocks' own shapes, not the search's
         * cells (G2 course review: looking only at level walks, a lane of bumps was hardly looked at). At least one
         * sample is checked. Not for doorways: lining a body up with a doorway is the follower's (§5.5).
         */
        void fits(NavAgent agent, NavPathfinder.Result result, String what) {
            NavPath path = result.path();
            ServerLevel level = helper.getLevel();
            // a hair narrower, as the straightening checks it: a body exactly as wide as a gap fits it
            double half = agent.width16() / 32.0 - 1.0E-3;
            double height = agent.height16() / 16.0;
            double step = agent.step16() / 16.0;
            int checked = 0;
            for (int i = 1; i < path.size(); i++) {
                if (path.kind(i) != NavPath.WALK) {
                    continue;
                }
                double dx = path.x(i) - path.x(i - 1);
                double dz = path.z(i) - path.z(i - 1);
                int samples = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) * 8));
                double stood = path.y(i - 1);
                for (int s = 0; s <= samples; s++) {
                    double x = path.x(i - 1) + dx * s / samples;
                    double z = path.z(i - 1) + dz * s / samples;
                    double floor = support(level, x, stood, z, half, step);
                    helper.assertTrue(
                            !Double.isNaN(floor),
                            what + ": nothing to stand on walking to point " + i + ", at " + relative(x, stood, z) + " "
                                    + describe(path));
                    AABB body = new AABB(
                            x - half, floor + 1.0 / 64.0, z - half, x + half, floor + height - 1.0 / 64.0, z + half);
                    helper.assertTrue(
                            level.noCollision(body),
                            what + ": the body hits a block walking to point " + i + ", standing at "
                                    + relative(x, floor, z) + " " + describe(path));
                    stood = floor;
                    checked++;
                }
            }
            helper.assertTrue(checked > 0, what + ": not one walk to check " + describe(path));
        }

        /**
         * The top of what a body's square centred at ({@code x}, {@code z}) stands on, having stood at {@code stood}:
         * the highest collision under it within a step up or down — or NaN when there is none.
         */
        private static double support(ServerLevel level, double x, double stood, double z, double half, double step) {
            AABB under = new AABB(x - half, stood - step - 1.0E-3, z - half, x + half, stood + step + 1.0E-3, z + half);
            double top = Double.NaN;
            for (VoxelShape shape : level.getBlockCollisions(null, under)) {
                for (AABB part : shape.toAabbs()) {
                    if (part.intersects(under) && part.maxY <= under.maxY) {
                        top = Double.isNaN(top) ? part.maxY : Math.max(top, part.maxY);
                    }
                }
            }
            return top;
        }

        /** No point of the path lies strictly between {@code x0} and {@code x1} along x. */
        void noPointsBetween(NavPathfinder.Result result, double x0, double x1, String what) {
            NavPath path = result.path();
            for (int i = 0; i < path.size(); i++) {
                double x = path.x(i) - origin.getX();
                helper.assertTrue(x <= x0 || x >= x1, what + " — a point at x = " + x + " " + describe(path));
            }
        }

        /** Nowhere along the path — every move, sampled every eighth of a block — is the body in {@code box}. */
        void keepsOutOf(NavAgent agent, NavPathfinder.Result result, AABB box, String what) {
            NavPath path = result.path();
            AABB inLevel = box.move(origin.getX(), origin.getY(), origin.getZ());
            double half = agent.width16() / 32.0 - 1.0E-3;
            double height = agent.height16() / 16.0;
            for (int i = 1; i < path.size(); i++) {
                double dx = path.x(i) - path.x(i - 1);
                double dy = path.y(i) - path.y(i - 1);
                double dz = path.z(i) - path.z(i - 1);
                int samples = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) * 8));
                for (int s = 0; s <= samples; s++) {
                    double x = path.x(i - 1) + dx * s / samples;
                    double y = path.y(i - 1) + dy * s / samples;
                    double z = path.z(i - 1) + dz * s / samples;
                    helper.assertTrue(
                            !new AABB(x - half, y, z - half, x + half, y + height, z + half).intersects(inLevel),
                            what + ": the body is in it on its way to point " + i + ", at " + relative(x, y, z) + " "
                                    + describe(path));
                }
            }
        }

        private String relative(double x, double y, double z) {
            return String.format(
                    Locale.ROOT, "(%.2f, %.3f, %.2f)", x - origin.getX(), y - origin.getY(), z - origin.getZ());
        }

        private String describe(NavPath path) {
            if (path == null) {
                return "(no path)";
            }
            StringBuilder text = new StringBuilder("[");
            for (int i = 0; i < path.size(); i++) {
                text.append(i == 0 ? "" : ", ")
                        .append(NavPath.kindName(path.kind(i)))
                        .append(' ')
                        .append(relative(path.x(i), path.y(i), path.z(i)));
            }
            return text.append(']').toString();
        }
    }
}
