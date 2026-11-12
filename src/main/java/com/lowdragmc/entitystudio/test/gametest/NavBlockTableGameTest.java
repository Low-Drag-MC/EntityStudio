package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavBlockInfo;
import com.lowdragmc.entitystudio.core.navigation.NavEntryProfiles;
import com.lowdragmc.entitystudio.runtime.navigation.NavBlockTable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.pathfinder.PathType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the navigation block table makes of real block states</b> (doc 50 §4.4) — the vanilla
 * classification, with the registry and the tags a server has.
 *
 * <p>The builder's rules over these infos are {@code NavSectionBuilderTest}'s; this is the other half:
 * that a stair's front is two half steps, that moss carpet is a sixteenth, that a shut oak door opens by
 * hand and an iron one does not.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavBlockTableGameTest {

    private static final String BATCH = "nav_block_table";

    private NavBlockTableGameTest() {}

    private static long info(BlockState state) {
        return NavBlockTable.info(state);
    }

    private static void is(GameTestHelper helper, boolean condition, String what) {
        helper.assertTrue(condition, what);
    }

    private static NavBlockTable table(GameTestHelper helper) {
        NavBlockTable table = NavBlockTable.current();
        helper.assertTrue(table != null, "the table is built when the server's data loads");
        return table;
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void floorsAreTheirCollisionTops(GameTestHelper helper) {
        table(helper);
        long stone = info(Blocks.STONE.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(stone) == NavBlockInfo.SOLID && NavBlockInfo.has(stone, NavBlockInfo.FULL),
                "stone is a full solid");
        long slab = info(Blocks.OAK_SLAB.defaultBlockState());
        is(helper, NavBlockInfo.top(slab) == 8 && NavBlockInfo.isFloorInside(slab), "a bottom slab: a floor at 8/16");
        long topSlab = info(Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
        is(
                helper,
                NavBlockInfo.bottom(topSlab) == 8 && NavBlockInfo.obstructionBottom(topSlab) == 8,
                "a top slab: a ceiling from 8/16");
        long doubleSlab = info(Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE));
        is(helper, NavBlockInfo.has(doubleSlab, NavBlockInfo.FULL), "a double slab is a full block");
        long moss = info(Blocks.MOSS_CARPET.defaultBlockState());
        is(helper, NavBlockInfo.top(moss) == 1 && NavBlockInfo.isFloorInside(moss), "moss carpet: a sixteenth");
        long carpet = info(Blocks.WHITE_CARPET.defaultBlockState());
        is(helper, NavBlockInfo.top(carpet) == 1, "carpet: a sixteenth");
        is(helper, NavBlockInfo.top(info(Blocks.SOUL_SAND.defaultBlockState())) == 14, "soul sand: 14/16");
        is(helper, NavBlockInfo.top(info(Blocks.FARMLAND.defaultBlockState())) == 15, "farmland: 15/16");
        is(helper, NavBlockInfo.top(info(Blocks.DIRT_PATH.defaultBlockState())) == 15, "dirt path: 15/16");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void snowLayersAreStepsOfTwoSixteenths(GameTestHelper helper) {
        table(helper);
        long one = info(Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1));
        is(helper, !NavBlockInfo.has(one, NavBlockInfo.COLLIDES), "one layer collides with nothing");
        for (int layers = 2; layers <= 8; layers++) {
            long snow = info(Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers));
            is(helper, NavBlockInfo.top(snow) == (layers - 1) * 2, layers + " layers: " + (layers - 1) * 2 + "/16");
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>The stair: two half steps from its front, one whole step from its back or sides</b> — what makes
     * a staircase walkable rather than hopped (doc 50 §4.9 ①).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aStairIsWalkedUpFromItsFrontOnly(GameTestHelper helper) {
        NavBlockTable table = table(helper);
        NavEntryProfiles profiles = table.profiles();
        // facing north: the high half at the north, the step at the south — climbed walking north
        long stairs = info(Blocks.OAK_STAIRS.defaultBlockState());
        int profile = NavBlockInfo.profile(stairs);
        is(helper, NavBlockInfo.top(stairs) == 16 && profile != 0, "a stair is 16 high with a profile");
        is(
                helper,
                profiles.entryLow(profile, NavEntryProfiles.SOUTH) == 8
                        && profiles.maxInnerRise(profile, NavEntryProfiles.SOUTH) == 8,
                "from the south (its front): half a block, then half a block");
        is(
                helper,
                profiles.entryLow(profile, NavEntryProfiles.NORTH) == 0,
                "from the north (its back): the whole height at once");
        is(helper, profiles.maxInnerRise(profile, NavEntryProfiles.NORTH) == 0, "and nothing more after it");
        is(
                helper,
                profiles.entryLow(profile, NavEntryProfiles.EAST) == 0
                        && profiles.maxInnerRise(profile, NavEntryProfiles.EAST) == 0
                        && profiles.entryLow(profile, NavEntryProfiles.WEST) == 0
                        && profiles.maxInnerRise(profile, NavEntryProfiles.WEST) == 0,
                "from a side the edge already holds the high half: a whole step, as from the back");
        long east = info(
                Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        int turned = NavBlockInfo.profile(east);
        is(
                helper,
                profiles.entryLow(turned, NavEntryProfiles.WEST) == 8
                        && profiles.maxInnerRise(turned, NavEntryProfiles.WEST) == 8
                        && profiles.entryLow(turned, NavEntryProfiles.SOUTH) == 0,
                "facing east, the front is its west side");
        long upsideDown = info(Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HALF, Half.TOP));
        is(helper, NavBlockInfo.profile(upsideDown) == 0, "an upside-down stair is flat on top");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void fencesWallsAndGatesAreOneAndAHalfHigh(GameTestHelper helper) {
        table(helper);
        long fence = info(Blocks.OAK_FENCE.defaultBlockState());
        is(helper, NavBlockInfo.kind(fence) == NavBlockInfo.FENCE && NavBlockInfo.top(fence) == 24, "a fence: 24/16");
        long wall = info(Blocks.COBBLESTONE_WALL.defaultBlockState());
        is(helper, NavBlockInfo.kind(wall) == NavBlockInfo.FENCE && NavBlockInfo.top(wall) == 24, "a wall: 24/16");
        long shut = info(Blocks.OAK_FENCE_GATE.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(shut) == NavBlockInfo.GATE && NavBlockInfo.supportTop(shut) == 24,
                "a shut gate: a 24/16 barrier");
        long open = info(Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.OPEN, true));
        is(
                helper,
                NavBlockInfo.has(open, NavBlockInfo.OPEN) && !NavBlockInfo.has(open, NavBlockInfo.COLLIDES),
                "an open gate collides with nothing");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void doorsAndTrapdoorsKnowTheirState(GameTestHelper helper) {
        table(helper);
        long oak = info(Blocks.OAK_DOOR.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(oak) == NavBlockInfo.DOOR
                        && NavBlockInfo.has(oak, NavBlockInfo.BY_HAND)
                        && !NavBlockInfo.has(oak, NavBlockInfo.OPEN),
                "a shut oak door opens by hand");
        is(helper, NavBlockInfo.isBodyPassable(oak), "and a body may be in it — whether it may pass is per agent");
        long iron = info(Blocks.IRON_DOOR.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(iron) == NavBlockInfo.DOOR && !NavBlockInfo.has(iron, NavBlockInfo.BY_HAND),
                "an iron door does not");
        long openDoor = info(Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.OPEN, true));
        is(helper, NavBlockInfo.has(openDoor, NavBlockInfo.OPEN), "an open door says so");
        long east = info(Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST));
        long west = info(Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.WEST));
        long north = info(Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH));
        // only the axis it is gone through along is kept (its openable's, doc 50 §5.10): east and west alike
        is(
                helper,
                NavBlockInfo.facing(east) == Direction.EAST.get2DDataValue()
                        && NavBlockInfo.facing(west) == Direction.EAST.get2DDataValue()
                        && NavBlockInfo.facing(north) == Direction.SOUTH.get2DDataValue(),
                "and the axis it is gone through along");
        long shutBottom = info(Blocks.OAK_TRAPDOOR.defaultBlockState());
        is(
                helper,
                NavBlockInfo.top(shutBottom) == 3 && NavBlockInfo.isFloorInside(shutBottom),
                "a shut bottom trapdoor: a floor at 3/16");
        long shutTop = info(Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.HALF, Half.TOP));
        is(helper, NavBlockInfo.obstructionBottom(shutTop) == 13, "a shut top trapdoor: a ceiling from 13/16");
        long openTrap = info(Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true));
        is(
                helper,
                !NavBlockInfo.isBodyPassable(openTrap) && NavBlockInfo.supportTop(openTrap) < 0,
                "an open trapdoor is a panel nobody walks into or stands on — over a ladder it is a hatch, which"
                        + " is the section builder's to see");
        is(
                helper,
                NavBlockInfo.has(shutBottom, NavBlockInfo.BY_HAND)
                        && !NavBlockInfo.has(info(Blocks.IRON_TRAPDOOR.defaultBlockState()), NavBlockInfo.BY_HAND),
                "an oak trapdoor opens by hand and an iron one does not");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void climbablesAreStoodInAndScaffoldingStoodOn(GameTestHelper helper) {
        table(helper);
        long ladder = info(Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        is(
                helper,
                NavBlockInfo.kind(ladder) == NavBlockInfo.CLIMBABLE && NavBlockInfo.isBodyPassable(ladder),
                "a ladder is climbed from inside");
        is(
                helper,
                NavBlockInfo.has(ladder, NavBlockInfo.LADDER)
                        && NavBlockInfo.facing(ladder) == Direction.WEST.get2DDataValue(),
                "a ladder is a ladder, with its facing — what makes the open trapdoor over it a hatch");
        long vine = info(Blocks.VINE.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(vine) == NavBlockInfo.CLIMBABLE && !NavBlockInfo.has(vine, NavBlockInfo.LADDER),
                "a vine is climbed too, but makes no hatch");
        long scaffolding = info(Blocks.SCAFFOLDING.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(scaffolding) == NavBlockInfo.SCAFFOLDING
                        && NavBlockInfo.supportTop(scaffolding) == 16
                        && NavBlockInfo.isBodyPassable(scaffolding),
                "scaffolding: climbed from inside, stood on from above");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void fluidsAndWhatHurts(GameTestHelper helper) {
        table(helper);
        long water = info(Blocks.WATER.defaultBlockState());
        is(
                helper,
                NavBlockInfo.fluid(water) == NavBlockInfo.FLUID_WATER
                        && NavBlockInfo.fluidHeight(water) == 14
                        && NavBlockInfo.danger(water) == NavBlockInfo.DANGER_WATER,
                "a water source: 14/16 of water");
        long lava = info(Blocks.LAVA.defaultBlockState());
        is(
                helper,
                NavBlockInfo.fluid(lava) == NavBlockInfo.FLUID_LAVA
                        && NavBlockInfo.danger(lava) == NavBlockInfo.DANGER_FIRE,
                "lava burns its neighbours");
        long waterlogged = info(Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true));
        is(
                helper,
                NavBlockInfo.fluid(waterlogged) == NavBlockInfo.FLUID_WATER && NavBlockInfo.top(waterlogged) == 8,
                "a waterlogged slab is both");
        is(
                helper,
                NavBlockInfo.kind(info(Blocks.MAGMA_BLOCK.defaultBlockState())) == NavBlockInfo.BURNING,
                "magma burns");
        long lit = info(Blocks.CAMPFIRE.defaultBlockState());
        long unlit = info(Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        is(
                helper,
                NavBlockInfo.kind(lit) == NavBlockInfo.BURNING
                        && NavBlockInfo.kind(unlit) == NavBlockInfo.SOLID
                        && NavBlockInfo.top(lit) == 7,
                "a campfire burns while lit, 7/16 high either way");
        long cactus = info(Blocks.CACTUS.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(cactus) == NavBlockInfo.DAMAGING
                        && NavBlockInfo.top(cactus) == 15
                        && NavBlockInfo.danger(cactus) == NavBlockInfo.DANGER_OTHER,
                "a cactus hurts and is 15/16");
        long berries = info(Blocks.SWEET_BERRY_BUSH.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(berries) == NavBlockInfo.DAMAGING && NavBlockInfo.slow(berries) == 13,
                "a berry bush hurts and holds a body back to 0.8");
        is(
                helper,
                NavBlockInfo.kind(info(Blocks.WITHER_ROSE.defaultBlockState())) == NavBlockInfo.CAUTIOUS,
                "a wither rose wants care");
        is(
                helper,
                NavBlockInfo.kind(info(Blocks.POINTED_DRIPSTONE.defaultBlockState())) == NavBlockInfo.CAUTIOUS,
                "pointed dripstone too");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatHoldsABodyBack(GameTestHelper helper) {
        table(helper);
        long snow = info(Blocks.POWDER_SNOW.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(snow) == NavBlockInfo.POWDER_SNOW && !NavBlockInfo.has(snow, NavBlockInfo.COLLIDES),
                "powder snow is sunk into");
        long web = info(Blocks.COBWEB.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(web) == NavBlockInfo.COBWEB && NavBlockInfo.slow(web) == 48,
                "a cobweb holds a body to a quarter — vanilla charges nothing for it");
        long honey = info(Blocks.HONEY_BLOCK.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(honey) == NavBlockInfo.HONEY
                        && NavBlockInfo.top(honey) == 15
                        && NavBlockInfo.slow(honey) == 38,
                "honey: 15/16, and 0.4 of the speed");
        is(helper, NavBlockInfo.slow(info(Blocks.SOUL_SAND.defaultBlockState())) == 38, "soul sand: 0.4 of the speed");
        helper.succeed();
    }

    /** A mod's block that tells vanilla's pathfinder something of its own. Never registered: only its class is asked. */
    private static final class PathTypeHook extends Block {
        private PathTypeHook(Properties properties) {
            super(properties);
        }

        @Override
        public PathType getBlockPathType(BlockState state, BlockGetter level, BlockPos pos, @Nullable Mob mob) {
            return PathType.BLOCKED;
        }
    }

    /** A mod's ladder that is a ladder only sometimes. */
    private static class LadderHook extends Block {
        private LadderHook(Properties properties) {
            super(properties);
        }

        @Override
        public boolean isLadder(BlockState state, LevelReader level, BlockPos pos, LivingEntity entity) {
            return level.getBlockState(pos.below()).isAir();
        }
    }

    /** One that inherits its parent's hook and adds nothing. */
    private static final class InheritedLadderHook extends LadderHook {
        private InheritedLadderHook(Properties properties) {
            super(properties);
        }
    }

    /** A trapdoor of a mod's that changes the ladder hook vanilla's trapdoor already has. */
    private static final class TrapdoorLadderHook extends TrapDoorBlock {
        private TrapdoorLadderHook(Properties properties) {
            super(BlockSetType.OAK, properties);
        }

        @Override
        public boolean isLadder(BlockState state, LevelReader level, BlockPos pos, LivingEntity entity) {
            return true;
        }
    }

    /**
     * <b>A mod's own path hooks are noticed</b> — the other half of "vanilla has none": a block class that
     * overrides one is worked out per position, inherited or not; the trapdoor's own ladder hook (the hatch
     * rule) is not, a mod trapdoor that changes it is.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aModsOwnHooksAreNoticed(GameTestHelper helper) {
        is(helper, NavBlockTable.answersHooksItself(PathTypeHook.class), "a path type hook");
        is(helper, NavBlockTable.answersHooksItself(LadderHook.class), "a ladder hook");
        is(helper, NavBlockTable.answersHooksItself(InheritedLadderHook.class), "a ladder hook, inherited");
        is(helper, NavBlockTable.answersHooksItself(TrapdoorLadderHook.class), "a trapdoor's ladder hook, changed");
        is(helper, !NavBlockTable.answersHooksItself(TrapDoorBlock.class), "vanilla's trapdoor: the hatch rule");
        is(
                helper,
                !NavBlockTable.answersHooksItself(Block.class) && !NavBlockTable.answersHooksItself(DoorBlock.class),
                "a block with the defaults");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theRestOfVanillaIsWhatItSaysItIs(GameTestHelper helper) {
        NavBlockTable table = table(helper);
        is(helper, NavBlockInfo.kind(info(Blocks.AIR.defaultBlockState())) == NavBlockInfo.AIR, "air");
        is(helper, NavBlockInfo.kind(info(Blocks.OAK_LEAVES.defaultBlockState())) == NavBlockInfo.LEAVES, "leaves");
        long rail = info(Blocks.RAIL.defaultBlockState());
        is(
                helper,
                NavBlockInfo.kind(rail) == NavBlockInfo.RAIL && !NavBlockInfo.has(rail, NavBlockInfo.COLLIDES),
                "a rail");
        long grass = info(Blocks.SHORT_GRASS.defaultBlockState());
        is(helper, NavBlockInfo.kind(grass) == NavBlockInfo.PLANT, "grass: something, but nothing to collide with");
        long power = info(Blocks.REDSTONE_WIRE.defaultBlockState().setValue(BlockStateProperties.POWER, 7));
        is(
                helper,
                power == info(Blocks.REDSTONE_WIRE.defaultBlockState()),
                "redstone power is no change to navigation — the reason a block change can be skipped");
        // every vanilla dynamic shape is handled by state, and no vanilla class overrides a path type hook
        // (the trapdoor's ladder hook is the hatch rule, which the builder knows)
        is(helper, table.dynamic() == 0, "no vanilla state needs working out per position, found " + table.dynamic());
        is(helper, table.failed() == 0, "every vanilla state classified, " + table.failed() + " not");
        helper.succeed();
    }
}
